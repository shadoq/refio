package pl.jclab.refio.cli.acp

import pl.jclab.refio.api.models.ContextReference
import pl.jclab.refio.cli.StandaloneCoreBootstrap
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.api.CreateTaskRequest
import pl.jclab.refio.core.context.mcp.MCPServerConfig
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.tools.CommandRunner
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.security.ProjectTrustState
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.session.MessageTurn
import pl.jclab.refio.core.session.MessageTurnHooks
import pl.jclab.refio.core.session.MessageTurnOutcome
import pl.jclab.refio.core.services.turn.ToolApprovalService
import pl.jclab.refio.core.services.turn.TurnEventListener
import java.nio.file.Path
import java.nio.file.Paths

/**
 * What the ACP layer needs from Refio's core. A seam so the protocol flow can be tested with a
 * scripted turn instead of a real model.
 */
interface AcpBackend {
    /**
     * Opens the project once per process. Returns false when one is already open at another path.
     * [commandRunner] runs `run_terminal_command` in the client's terminal when it takes a command.
     */
    suspend fun open(cwd: Path, mcpServers: List<MCPServerConfig>, commandRunner: CommandRunner?): Boolean

    val approvals: ToolApprovalService

    fun createTask(mode: TaskMode): String

    /** Mode of the task [taskId] when it exists and belongs to the open project; null otherwise. */
    fun findTask(taskId: String): TaskMode?

    /** The task's main conversation in order, without the rows of its subagents. */
    fun history(taskId: String): List<AcpHistoryEntry>

    suspend fun runTurn(
        taskId: String,
        mode: TaskMode,
        text: String,
        contextRefs: List<ContextReference>,
        listener: TurnEventListener,
    ): TurnResult

    /**
     * What the user should know about the project's own commands that did not run because the
     * project is not trusted, and how to trust it; null when nothing was held back.
     */
    fun trustNotice(): String? = null

    fun close()
}

/** One stored message of a task, as `session/load` replays it to the IDE. */
data class AcpHistoryEntry(
    val role: MessageRole,
    val content: String,
    val metadata: String? = null,
    val toolCalls: List<ToolCallData> = emptyList(),
    val toolCallId: String? = null,
    val rawOutput: String? = null,
)

/**
 * The real backend: the same core bootstrap the headless CLI uses. One project per process,
 * because the bootstrap installs process-wide state (context providers, MCP manager); an IDE runs
 * one agent process per project window anyway.
 */
class StandaloneAcpBackend(
    private val runConfigOverrides: Map<String, String>,
    private val model: String?,
    private val provider: String?,
    /** Servers from `--mcp-server`, connected next to the ones the IDE hands over. */
    private val extraMcpServers: List<MCPServerConfig> = emptyList(),
    /** `--trust` / `--no-trust` from the command the IDE starts the agent with. */
    private val trustOverride: Boolean? = null,
) : AcpBackend {
    private var bootstrap: StandaloneCoreBootstrap? = null
    private var openPath: Path? = null
    private val router: CoreApiRouter
        get() = bootstrap?.router ?: throw IllegalStateException("No session opened yet")

    override val approvals: ToolApprovalService get() = router.toolApprovalService

    @Synchronized
    private fun openSync(cwd: Path, mcpServers: List<MCPServerConfig>, commandRunner: CommandRunner?): Boolean {
        openPath?.let { return it == cwd }
        val boot = StandaloneCoreBootstrap(
            cwd,
            runConfigOverrides,
            extraMcpServers + mcpServers.filter { s -> extraMcpServers.none { it.id == s.id } },
            commandRunner,
            trustOverride,
        )
        boot.initialize()
        // The IDE has its own stop button and a person who may step away; an expiring request
        // would turn into a silent rejection.
        boot.router.toolApprovalService.approvalTimeoutMs = 0
        bootstrap = boot
        openPath = cwd
        return true
    }

    override suspend fun open(cwd: Path, mcpServers: List<MCPServerConfig>, commandRunner: CommandRunner?): Boolean {
        val firstOpen = bootstrap == null
        val ok = openSync(cwd, mcpServers, commandRunner)
        if (ok && firstOpen) bootstrap?.awaitMcpReady()
        return ok
    }

    override fun createTask(mode: TaskMode): String =
        router.taskRouter.createTask(CreateTaskRequest(name = "acp-${System.currentTimeMillis()}", mode = mode)).id

    override fun findTask(taskId: String): TaskMode? {
        val task = router.taskRepository.findById(taskId) ?: return null
        val root = openPath ?: return null
        val taskProject = task.projectPath.takeIf { it.isNotBlank() && it != "unknown" }?.let { canonical(Paths.get(it)) }
        if (taskProject != null && taskProject != canonical(root)) {
            return null
        }
        return task.mode
    }

    override fun history(taskId: String): List<AcpHistoryEntry> =
        router.chatRouter.getMessages(taskId).messages
            .filter { it.agentInstanceId == null && (it.agentDepth ?: 0) == 0 }
            .mapNotNull { message ->
                val role = runCatching { MessageRole.valueOf(message.role.uppercase()) }.getOrNull() ?: return@mapNotNull null
                AcpHistoryEntry(
                    role = role,
                    content = message.content,
                    metadata = message.metadata,
                    toolCalls = ToolCallData.fromJsonList(message.toolCallsJson).orEmpty(),
                    toolCallId = message.toolCallId,
                    rawOutput = message.rawOutput,
                )
            }

    private fun canonical(path: Path): Path =
        runCatching { path.toRealPath() }.getOrElse { path.toAbsolutePath().normalize() }

    override suspend fun runTurn(
        taskId: String,
        mode: TaskMode,
        text: String,
        contextRefs: List<ContextReference>,
        listener: TurnEventListener,
    ): TurnResult {
        // The same runner as the IDE, the TUI and headless runs: `@name` subagents, long tasks set
        // up with an end condition, and the task's status in history all behave the same here.
        val outcome = router.messageTurnRunner.run(
            MessageTurn(
                taskId = taskId,
                mode = mode,
                input = text,
                contextRefs = contextRefs,
                model = model,
                provider = provider,
            ),
            // Streaming keeps slow local models from tripping the socket idle timeout; the text
            // itself reaches the IDE once, cleaned, when the turn ends.
            MessageTurnHooks(streamCallback = {}, turnListener = listener),
        )
        return when (outcome) {
            is MessageTurnOutcome.Turn -> outcome.result
            is MessageTurnOutcome.Chat -> TurnResult(
                success = true,
                response = outcome.response.output,
                iterations = 1,
                tokensIn = outcome.tokensIn,
                tokensOut = outcome.tokensOut,
                cost = outcome.cost,
                cachedTokens = outcome.cachedTokens,
            )
            MessageTurnOutcome.NothingToResume -> throw IllegalStateException("A new message has nothing to resume")
        }
    }

    override fun trustNotice(): String? {
        val trust = bootstrap?.projectTrust ?: return null
        if (trust.isTrusted || trust.skipped.isEmpty()) return null
        val how = if (trust.state == ProjectTrustState.UNTRUSTED) {
            "You marked this project as not trusted; open it once in the Refio TUI and use /trust to change that."
        } else {
            "To let them run, add --trust to the agent command in the IDE's settings (this run only), " +
                "or open the project once in the Refio TUI and answer its trust question."
        }
        return "\u2691 This project's own commands did not run because the project is not trusted: " +
            trust.skipped.joinToString("; ") + ". " + how
    }

    override fun close() {
        bootstrap?.shutdown()
    }
}
