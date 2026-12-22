package pl.jclab.refio.core.services

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.api.StreamCallback
import pl.jclab.refio.core.api.TurnProfileOverrides
import pl.jclab.refio.core.api.TurnRunProfile
import pl.jclab.refio.core.db.ExecutionMode
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.prompts.ToolDescriptionBuilder
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import pl.jclab.refio.core.services.monitoring.OperationInfo
import pl.jclab.refio.core.services.turn.GuardianRegistry
import pl.jclab.refio.core.services.turn.HarnessMessageTypes
import pl.jclab.refio.core.services.turn.PromptSnapshot
import pl.jclab.refio.core.services.turn.ToolCallParser
import pl.jclab.refio.core.services.turn.TurnEndHook
import pl.jclab.refio.core.services.turn.TurnEventListener
import pl.jclab.refio.core.services.turn.TurnExecutor
import pl.jclab.refio.core.services.turn.TurnFinalizer
import pl.jclab.refio.core.services.turn.TurnLLMCaller
import pl.jclab.refio.core.services.turn.TurnPromptBuilder
import pl.jclab.refio.core.services.turn.TurnResponseProcessor
import pl.jclab.refio.core.services.turn.TurnStateSnapshot
import pl.jclab.refio.core.services.turn.TurnSubagentValidator
import pl.jclab.refio.core.services.turn.TurnToolExecutor
import pl.jclab.refio.core.services.turn.TurnUserMessage
import pl.jclab.refio.core.services.turn.storedAgentDepth
import pl.jclab.refio.core.services.turn.withResolvedInstanceId
import pl.jclab.refio.core.tools.base.ToolRegistry
import java.util.*
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

private val logger = dualLogger("AgentTurnLoop")


/**
 * AgentTurnLoop - Turn-based execution loop implementing Codex CLI-style pattern.
 *
 * This service implements the turn-loop pattern where:
 * 1. User sends message
 * 2. Model processes and may emit tool calls
 * 3. Tool calls are executed, results added to context
 * 4. Model continues until it responds with text (no more tool calls)
 * 5. Turn completes
 *
 * Tool results are summarized to reduce context size.
 * - Last tool result uses RAW output for precision
 * - Older tool results use summaries
 *
 * Key principles:
 * - One turn = one request from user
 * - Context grows within turn (tool calls and results)
 * - Model self-directs tool usage
 * - No separate "plan" entity - plan is just text response
 *
 * @see docs/features/0012-simple-agent-flow.md
 */
class AgentTurnLoop(
    // Core dependencies
    private val llmClient: LLMClient,
    private val chatMessageRepository: ChatMessageRepository,
    private val taskRepository: TaskRepository,
    private val subtaskRepository: SubtaskRepository,
    private val configService: ConfigService,
    private val toolRegistry: ToolRegistry,
    private val toolDescriptionBuilder: ToolDescriptionBuilder,
    private val taskVerifier: TaskVerifier = NoopTaskVerifier(),

    // turn/ package components
    private val turnPromptBuilder: TurnPromptBuilder,
    private val toolCallParser: ToolCallParser,
    private val turnToolExecutor: TurnToolExecutor,
    private val turnLLMCaller: TurnLLMCaller,
    private val turnResponseProcessor: TurnResponseProcessor,
    private val turnFinalizer: TurnFinalizer,
    private val turnSubagentValidator: TurnSubagentValidator,
    /**
     * beforeFinish guardian registry. When non-empty, runs after task verification at the
     * natural completion exit and may push the loop back into another iteration with a nudge.
     * See [GuardianRegistry] / [TurnCompletionGuardian]. Empty by default — no behavior change.
     */
    private val completionGuardians: GuardianRegistry = GuardianRegistry(),

    // Optional dependencies for enhanced turn loop
    private val tokenEstimator: PromptTokenEstimator = PromptTokenEstimator(),
    private val llmRetryHandler: LLMRetryHandler? = null,
    private val workingMemoryIntegration: WorkingMemoryIntegration? = null,
    private val pendingUserMessageQueue: PendingUserMessageQueue? = null,
    private val agentEventBus: pl.jclab.refio.core.agents.events.AgentEventBus? = null,
    private val hookService: pl.jclab.refio.core.services.hooks.HookService? = null,
    private val toolPermissionsService: ToolPermissionsService? = null,
    /**
     * Deterministic post-turn verification (project build/test) with a bounded repair loop.
     * Null disables the step. See [pl.jclab.refio.core.services.turn.TurnVerifier].
     */
    private val turnVerifier: pl.jclab.refio.core.services.turn.TurnVerifier? = null,
    /**
     * Marks a task as worked on by this process while its top-level turn runs, so the next process
     * can repair it if this one stops in the middle. Subagent turns run inside their parent's turn.
     */
    private val taskLease: pl.jclab.refio.core.services.maintenance.TaskLease? = null
) {
    /**
     * The turn loop itself. This class is a thin facade over it: it owns the same dependency set
     * (minus the validator and tool-description builder used only at the facade boundary) and the
     * turn-state / prompt-snapshot StateFlows the UI observes.
     */
    private val turnExecutor = TurnExecutor(
        llmClient = llmClient,
        chatMessageRepository = chatMessageRepository,
        taskRepository = taskRepository,
        subtaskRepository = subtaskRepository,
        configService = configService,
        toolRegistry = toolRegistry,
        taskVerifier = taskVerifier,
        turnPromptBuilder = turnPromptBuilder,
        toolCallParser = toolCallParser,
        turnToolExecutor = turnToolExecutor,
        turnLLMCaller = turnLLMCaller,
        turnResponseProcessor = turnResponseProcessor,
        turnFinalizer = turnFinalizer,
        completionGuardians = completionGuardians,
        tokenEstimator = tokenEstimator,
        llmRetryHandler = llmRetryHandler,
        workingMemoryIntegration = workingMemoryIntegration,
        pendingUserMessageQueue = pendingUserMessageQueue,
        agentEventBus = agentEventBus,
        hookService = hookService,
        toolPermissionsService = toolPermissionsService,
        turnVerifier = turnVerifier
    )

    /** Fires `on_turn_end` once for every turn that started. */
    private val turnEndHook = TurnEndHook(hookService)

    /** Live turn state for UI observation; owned by [TurnExecutor]. */
    val turnState: StateFlow<TurnStateSnapshot> get() = turnExecutor.turnState

    /** Last prompt snapshot for UI inspection; owned by [TurnExecutor]. */
    val lastPromptSnapshot: StateFlow<PromptSnapshot?> get() = turnExecutor.lastPromptSnapshot

    /**
     * Run a single turn with the user input.
     *
     * A "turn" consists of:
     * 1. Save user message to history
     * 2. Enter loop:
     *    a. Build prompt from history
     *    b. Call LLM
     *    c. If model invoked tools:
     *       - Save tool calls to history
     *       - Execute tools
     *       - Save results to history
     *       - Continue loop
     *    d. If model responded with text:
     *       - Save response to history
     *       - Exit loop
     * 3. Return turn result
     *
     * @param taskId Task ID
     * @param userInput User's input message
     * @param mode Task mode (PLAN or AGENT)
     * @param executionMode Execution mode (AUTO or INTERACTIVE)
     * @param listener Optional listener for turn events
     * @param streamCallback Optional callback for streaming response chunks
     * @param userContextRefs User-provided context references (@ mentions)
     * @return TurnResult with final response and metadata
     */
    suspend fun runTurn(
        taskId: String,
        userInput: String,
        mode: TaskMode,
        executionMode: ExecutionMode = ExecutionMode.AUTO,
        listener: TurnEventListener? = null,
        streamCallback: StreamCallback? = null,
        model: String? = null,
        provider: String? = null,
        userContextRefs: List<pl.jclab.refio.api.models.ContextReference> = emptyList(),
        runProfile: TurnRunProfile = TurnRunProfile.DEFAULT,
        profileOverrides: TurnProfileOverrides? = null,
        /** Override for AgentEvent.sessionId (see TurnRequest.emitSessionId). */
        emitSessionId: String? = null,
        /** Override for AgentEvent.sourceAgentId (see TurnRequest.emitSourceAgentId). */
        emitSourceAgentId: String? = null,
        /** Stable agent name for A2A routing (see TurnRequest.agentName). */
        agentName: String? = null,
        /** Harness message type of [userInput] when the harness wrote it (see TurnRequest.inputType). */
        inputType: String? = null
    ): TurnResult {
        @Suppress("NAME_SHADOWING")
        val profileOverrides = withResolvedInstanceId(profileOverrides)
        val runId = UUID.randomUUID().toString()
        val parentRunId = profileOverrides?.parentRunId
        val depth = profileOverrides?.depth ?: 0
        turnSubagentValidator.validateDepth(profileOverrides)
        turnSubagentValidator.validateRecursion(runProfile, profileOverrides)

        logger.info {
            "[TURN_START] taskId=$taskId, mode=$mode, executionMode=$executionMode, " +
            "model=${model ?: "auto"}, provider=${provider ?: "auto"}, " +
            "runProfile=$runProfile, runId=$runId, parentRunId=${parentRunId ?: "-"}, depth=$depth"
        }

        val maxIterationsHint = profileOverrides?.maxIterationsOverride?.takeIf { it > 0 } ?: 25
        GlobalMetrics.setCurrentOperation(
            OperationInfo.TurnLoop(1, maxIterationsHint, mode.name)
        )

        taskRepository.findById(taskId)
            ?: throw IllegalArgumentException("Task not found: $taskId")

        listener?.onTurnStarted(taskId, mode, runId, parentRunId, depth)

        val startDecision = hookService?.decide(
            "before_turn_loop",
            mapOf(
                "taskId" to taskId,
                "mode" to mode.name,
                "agentName" to (profileOverrides?.subagentName ?: "default")
            ),
            listener = listener,
            input = pl.jclab.refio.core.services.hooks.HookInput(userInput = userInput),
        )
        if (startDecision != null && startDecision.blocked) {
            return refuseTurnByHook(taskId, startDecision.reason, listener, runId, parentRunId, depth, profileOverrides)
        }

        // Step 1: Save the message to history: the user's own, or a harness message when the harness
        // started this turn (the next round of a long task), so the user's words stay apart from it.
        val savedMessage = chatMessageRepository.create(
            taskId = taskId,
            role = if (inputType != null) MessageRole.SYSTEM else MessageRole.USER,
            content = userInput,
            // Attached images stay on the user's message as paths, so later turns can send them again.
            metadata = inputType?.let { HarnessMessageTypes.metadataFor(it) }
                ?: pl.jclab.refio.core.services.context.ConversationImages.withImages(
                    null,
                    pl.jclab.refio.core.services.context.ConversationImages.fromRefs(userContextRefs)
                ),
            agentInstanceId = profileOverrides?.agentInstanceId,
            agentName = profileOverrides?.subagentName,
            agentDepth = storedAgentDepth(profileOverrides),
        )

        // Step 2: Execute turn loop.
        // Mark the turn active so background RAG indexing/embedding yields the SQLite
        // WAL writer-lock for its duration — concurrent RAG writes otherwise stalled
        // tool subtask-status writes ~122s. try/finally keeps the count balanced.
        val lease = taskLease?.takeIf { depth == 0 }
        lease?.acquire(taskId)
        GlobalMetrics.beginAgentTurn()
        val turnUserMessage = turnUserMessageFor(taskId, savedMessage.takeIf { it.role == MessageRole.USER }?.id, profileOverrides)
        return try {
            val result = turnEndHook.around(
                taskId, mode, profileOverrides?.subagentName ?: "default", depth, listener,
            ) { withContext(turnUserMessage) {
                turnExecutor.execute(
                    taskId = taskId,
                    mode = mode,
                    executionMode = executionMode,
                    listener = listener,
                    streamCallback = streamCallback,
                    model = model,
                    provider = provider,
                    userContextRefs = userContextRefs,
                    runProfile = runProfile,
                    profileOverrides = profileOverrides,
                    runId = runId,
                    parentRunId = parentRunId,
                    depth = depth,
                    source = TurnExecutor.TurnSource.RUN,
                    userMessageStrategy = TurnExecutor.UserMessageStrategy { userInput },
                    emitSessionId = emitSessionId,
                    emitSourceAgentId = emitSourceAgentId,
                    agentName = agentName
                )
            } }
            // Surface the task's cumulative cache-read tokens (incremented per LLM call) so the UI
            // can show how much context was served from cache.
            result.copy(cachedTokens = taskRepository.findById(taskId)?.cachedTokens ?: 0)
        } finally {
            GlobalMetrics.endAgentTurn()
            lease?.release(taskId)
        }
    }

    /**
     * Ends a turn a `before_turn_loop` hook refused before it started. The user's message is not
     * stored, so it never reaches the model in a later turn (a hook that refuses a message holding
     * a secret must keep it out of the history); only the explanation is stored, so the user sees
     * why nothing happened.
     */
    private fun refuseTurnByHook(
        taskId: String,
        reason: String?,
        listener: TurnEventListener?,
        runId: String,
        parentRunId: String?,
        depth: Int,
        profileOverrides: TurnProfileOverrides?,
    ): TurnResult {
        val response = "Blocked by a hook: ${reason ?: "no reason given"}"
        logger.info { "[TURN_BLOCKED_BY_HOOK] taskId=$taskId, reason=${reason ?: "-"}" }
        if (depth == 0) {
            pl.jclab.refio.core.debug.TurnStopReasonTracker.record(taskId, pl.jclab.refio.core.debug.TurnStopReason.HOOK_BLOCKED)
        }
        val result = TurnResult(
            success = false,
            response = response,
            iterations = 0,
            tokensIn = 0,
            tokensOut = 0,
            cost = 0.0,
            stopReason = pl.jclab.refio.core.debug.TurnStopReason.HOOK_BLOCKED,
        )
        return turnFinalizer.completeTurn(
            taskId, result, listener, runId, parentRunId, depth,
            persistAssistantMessage = true,
            agentInstanceId = profileOverrides?.agentInstanceId,
            agentName = profileOverrides?.subagentName,
            agentDepth = storedAgentDepth(profileOverrides),
        )
    }

    /**
     * Continue a turn after user provides additional input (for INTERACTIVE mode).
     *
     * This is called when the turn was paused for user confirmation of a tool call.
     *
     * @param taskId Task ID
     * @param mode Task mode
     * @param executionMode Execution mode
     * @param listener Optional listener for turn events
     * @param streamCallback Optional callback for streaming response chunks
     * @param userContextRefs User-provided context references (@ mentions)
     * @return TurnResult with final response and metadata
     */
    suspend fun continueTurn(
        taskId: String,
        mode: TaskMode,
        executionMode: ExecutionMode = ExecutionMode.AUTO,
        listener: TurnEventListener? = null,
        streamCallback: StreamCallback? = null,
        model: String? = null,
        provider: String? = null,
        userContextRefs: List<pl.jclab.refio.api.models.ContextReference> = emptyList(),
        runProfile: TurnRunProfile = TurnRunProfile.DEFAULT,
        profileOverrides: TurnProfileOverrides? = null,
        emitSessionId: String? = null,
        emitSourceAgentId: String? = null,
        /** Stable agent name for A2A routing (see TurnRequest.agentName). */
        agentName: String? = null
    ): TurnResult {
        @Suppress("NAME_SHADOWING")
        val profileOverrides = withResolvedInstanceId(profileOverrides)
        val runId = UUID.randomUUID().toString()
        val parentRunId = profileOverrides?.parentRunId
        val depth = profileOverrides?.depth ?: 0
        turnSubagentValidator.validateDepth(profileOverrides)
        turnSubagentValidator.validateRecursion(runProfile, profileOverrides)

        logger.info {
            "[TURN_CONTINUE] taskId=$taskId, mode=$mode, runProfile=$runProfile, " +
                "runId=$runId, parentRunId=${parentRunId ?: "-"}, depth=$depth"
        }
        listener?.onTurnStarted(taskId, mode, runId, parentRunId, depth)

        hookService?.trigger("before_turn_loop", mapOf(
            "taskId" to taskId,
            "mode" to mode.name,
            "agentName" to (profileOverrides?.subagentName ?: "default")
        ), listener)

        // Execute turn loop (continues from current history state).
        // Mark the turn active so background RAG indexing/embedding yields the SQLite WAL writer-lock
        // for its duration, exactly as runTurn does — an interactive resume-after-approval is still a
        // live agent turn, and skipping this let concurrent RAG writes stall tool subtask-status
        // writes. try/finally keeps the count balanced.
        val lease = taskLease?.takeIf { depth == 0 }
        lease?.acquire(taskId)
        GlobalMetrics.beginAgentTurn()
        val turnUserMessage = turnUserMessageFor(taskId, null, profileOverrides)
        return try {
            turnEndHook.around(
                taskId, mode, profileOverrides?.subagentName ?: "default", depth, listener,
            ) { withContext(turnUserMessage) {
                turnExecutor.execute(
                    taskId = taskId,
                    mode = mode,
                    executionMode = executionMode,
                    listener = listener,
                    streamCallback = streamCallback,
                    model = model,
                    provider = provider,
                    userContextRefs = userContextRefs,
                    runProfile = runProfile,
                    profileOverrides = profileOverrides,
                    runId = runId,
                    parentRunId = parentRunId,
                    depth = depth,
                    source = TurnExecutor.TurnSource.CONTINUE,
                    userMessageStrategy = TurnExecutor.UserMessageStrategy { turnExecutor.getLastUserMessage(taskId, profileOverrides?.agentInstanceId) },
                    emitSessionId = emitSessionId,
                    emitSourceAgentId = emitSourceAgentId,
                    agentName = agentName
                )
            } }
        } finally {
            GlobalMetrics.endAgentTurn()
            lease?.release(taskId)
        }
    }

    /**
     * The user message the file writes of this turn belong to, carried in the turn's coroutine
     * context. A nested run (a subagent) keeps the one its caller set, so its writes count toward the
     * user's turn. A main-agent run uses the user message it has just saved; a run started without
     * one (a continuation, a long-task round) uses the latest message the user wrote in the task.
     */
    private suspend fun turnUserMessageFor(
        taskId: String,
        savedUserMessageId: String?,
        profileOverrides: TurnProfileOverrides?,
    ): CoroutineContext {
        currentCoroutineContext()[TurnUserMessage]?.let { return it }
        if (profileOverrides?.agentInstanceId != null) {
            return EmptyCoroutineContext
        }
        val messageId = savedUserMessageId
            ?: runCatching {
                chatMessageRepository.findByRole(taskId, MessageRole.USER).lastOrNull { it.agentInstanceId == null }?.id
            }.getOrNull()
        return messageId?.let { TurnUserMessage(it) } ?: EmptyCoroutineContext
    }

    /**
     * Delegates to [TurnExecutor.isNativeToolTemplateParseError]. Kept on the facade because it is
     * unit-tested directly against this class.
     */
    internal fun isNativeToolTemplateParseError(error: Throwable): Boolean =
        turnExecutor.isNativeToolTemplateParseError(error)
}

/**
 * Turn result data class.
 */
data class TurnResult(
    val success: Boolean,
    val response: String,
    val iterations: Int,
    val tokensIn: Int,
    val tokensOut: Int,
    val cost: Double,
    val toolsUsed: List<String> = emptyList(),
    val rejectedByUser: Boolean = false,
    val rejectedToolName: String? = null,
    val rejectionReason: String? = null,
    val unansweredQuestions: List<String>? = null,
    /**
     * True when the turn finalized WITHOUT delivering the user's request — a completion guardian
     * (e.g. NextSpeakerJudgeGuardian) determined the request was not delivered and no further
     * re-entry would help. Maps to [pl.jclab.refio.core.db.TaskStatus.INCOMPLETE], a distinct
     * state from FAILED (an error) and SUCCESS (delivered).
     */
    val incomplete: Boolean = false,
    /**
     * Which of the loop's ~25 terminal exits this turn took. [success] and [incomplete] say whether
     * the turn delivered; this says why it stopped, in a form that can be counted across runs
     * instead of read out of [response] as an English sentence.
     */
    val stopReason: pl.jclab.refio.core.debug.TurnStopReason = pl.jclab.refio.core.debug.TurnStopReason.UNKNOWN,
    /**
     * Outcome of the deterministic post-turn verification step (project build/test run by the
     * loop code after a file-writing AGENT turn). Null when verification was not applicable to
     * this exit path; [pl.jclab.refio.core.debug.VerificationSummary.NOT_RUN] when it was
     * considered but never executed. `result == "FAILED"` with `attributionUncertain == false`
     * means the repair rounds were exhausted and the turn ended as a verification failure - never
     * faked as success. With `attributionUncertain == true` the command was already failing before
     * the turn, so the failure is reported but the turn is not failed for it.
     */
    val verification: pl.jclab.refio.core.debug.VerificationSummary? = null,
    /**
     * Cumulative cache-read input tokens for the whole task at turn end (subset of the task's
     * total input). Surfaced so the UI can show how much of the context was served from cache.
     */
    val cachedTokens: Int = 0,
    /**
     * Files the turn's tools reported changing, in the order they were first changed, including
     * those a subagent the turn started changed. A subagent's caller lists them in its report.
     */
    val filesChanged: List<String> = emptyList(),
)
