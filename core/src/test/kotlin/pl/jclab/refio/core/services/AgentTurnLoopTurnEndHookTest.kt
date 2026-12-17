package pl.jclab.refio.core.services

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.config.ConfigKey
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.config.HookDefinition
import pl.jclab.refio.core.config.HooksConfig
import pl.jclab.refio.core.db.ChatMessage
import pl.jclab.refio.core.db.ExecutionMode
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.Task
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.TaskStatus
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.llm.LLMUsage
import pl.jclab.refio.core.llm.NativeToolsFallbackTracker
import pl.jclab.refio.core.prompts.ToolDescriptionBuilder
import pl.jclab.refio.core.services.hooks.HookExecutor
import pl.jclab.refio.core.services.hooks.HookService
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import pl.jclab.refio.core.services.turn.CancelSource
import pl.jclab.refio.core.services.turn.ToolCallParser
import pl.jclab.refio.core.services.turn.TurnCancelledException
import pl.jclab.refio.core.services.turn.TurnFinalizer
import pl.jclab.refio.core.services.turn.TurnLLMCaller
import pl.jclab.refio.core.services.turn.TurnPromptBuilder
import pl.jclab.refio.core.services.turn.TurnResponseProcessor
import pl.jclab.refio.core.services.turn.TurnSubagentValidator
import pl.jclab.refio.core.services.turn.TurnToolExecutor
import pl.jclab.refio.core.tools.base.ToolRegistry
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The `on_turn_end` hook fires once for every turn that started, whatever ended it, and says why
 * (and, for a cancel, who). Hooks here are `notify` hooks whose text is the data they received.
 */
class AgentTurnLoopTurnEndHookTest {

    private val taskId = "task-turn-end"

    private lateinit var llmClient: LLMClient
    private lateinit var chatMessageRepository: ChatMessageRepository
    private lateinit var taskRepository: TaskRepository
    private lateinit var configService: ConfigService
    private val notices = mutableListOf<String>()
    private var hooks = HooksConfig()

    private val isWindows = System.getProperty("os.name").lowercase().contains("win")

    @BeforeEach
    fun setup() {
        NativeToolsFallbackTracker.clear()
        GlobalMetrics.resetCancellation()
        notices.clear()
        llmClient = mockk(relaxed = true)
        chatMessageRepository = mockk(relaxed = true)
        taskRepository = mockk(relaxed = true)
        configService = mockk(relaxed = true)

        answerWith { LLMResponse(content = """{"response": "Done."}""", usage = usage(), model = "gpt-4", provider = "openai", cost = 0.001) }
        every { configService.getModel(any(), any()) } returns Pair("gpt-4", "openai")
        every { configService.getTyped(any<ConfigKey<Any>>(), any()) } answers { firstArg<ConfigKey<Any>>().default }
        every { configService.getTyped(ConfigKeys.AGENT_HANDOFF_NOTE, any()) } returns false
        every { configService.getTyped(ConfigKeys.LLM_RETRY_MAX_SECONDS, any()) } returns 0L
        every { configService.getTyped(ConfigKeys.JSON_THINKING_XML_TAGS, any()) } returns emptyList<String>()
        every { taskRepository.findById(taskId) } returns task(costUsd = 0.0)
        every { chatMessageRepository.create(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns message()
        every { chatMessageRepository.findByTaskId(any()) } returns emptyList()
    }

    @AfterEach
    fun tearDown() {
        GlobalMetrics.resetCancellation()
    }

    private fun usage() = LLMUsage(inputTokens = 100, outputTokens = 50, totalTokens = 150)

    private fun answerWith(answer: suspend () -> LLMResponse) {
        coEvery {
            llmClient.complete(
                provider = any(), model = any(), messages = any(), systemPrompt = any(), maxTokens = any(),
                temperature = any(), responseFormat = any(), thinking = any(), noEgressEnabled = any(),
                stream = any(), onChunk = any(), taskId = any(), subtaskId = any(), source = any(), kwargs = any()
            )
        } coAnswers { answer() }
    }

    private fun onTurnEnd(message: String) = HooksConfig(onTurnEnd = listOf(HookDefinition(action = "notify", message = message)))

    private fun loop(): AgentTurnLoop {
        val toolRegistry = mockk<ToolRegistry>(relaxed = true)
        every { toolRegistry.getTool(any()) } returns null
        every { toolRegistry.getAllTools() } returns emptyList()
        val subtaskRepository = mockk<SubtaskRepository>(relaxed = true)
        val toolDescriptionBuilder = mockk<ToolDescriptionBuilder>(relaxed = true)
        val promptsService = mockk<PromptsService>(relaxed = true)
        every { promptsService.getSystemPrompt(any(), any()) } returns "System prompt"
        val contextService = mockk<ContextService>(relaxed = true)
        every { contextService.collectAllUserContextRefs(any()) } returns emptyList()
        val toolPermissionsService = mockk<ToolPermissionsService>(relaxed = true)
        every { toolPermissionsService.getPermission(any(), any(), any()) } returns PermissionLevel.ON
        val tokenEstimator = PromptTokenEstimator()
        val hookService = HookService(
            configProvider = { hooks },
            hookExecutor = HookExecutor(),
            notifyCallback = { notices.add(it) },
        )
        return AgentTurnLoop(
            llmClient = llmClient,
            chatMessageRepository = chatMessageRepository,
            taskRepository = taskRepository,
            subtaskRepository = subtaskRepository,
            configService = configService,
            toolRegistry = toolRegistry,
            toolDescriptionBuilder = toolDescriptionBuilder,
            toolPermissionsService = toolPermissionsService,
            turnPromptBuilder = TurnPromptBuilder(
                promptsService = promptsService,
                chatMessageRepository = chatMessageRepository,
                toolDescriptionBuilder = toolDescriptionBuilder,
                contextService = contextService,
                workingMemoryService = null,
                projectRoot = null,
                tokenEstimator = tokenEstimator,
                promptCache = null
            ),
            toolCallParser = ToolCallParser(
                toolRegistry = toolRegistry,
                getJsonThinkingXmlTags = { emptyList() }
            ),
            turnToolExecutor = TurnToolExecutor(
                toolExecutor = mockk(relaxed = true),
                toolRegistry = toolRegistry,
                subtaskRepository = subtaskRepository,
                toolResultSummarizer = mockk(relaxed = true),
                snapshotService = null,
                workingMemoryIntegration = null
            ),
            turnLLMCaller = TurnLLMCaller(llmClient = llmClient, configService = configService),
            turnResponseProcessor = TurnResponseProcessor(
                subtaskRepository = subtaskRepository,
                toolRegistry = toolRegistry,
                toolDescriptionBuilder = toolDescriptionBuilder
            ),
            turnFinalizer = TurnFinalizer(chatMessageRepository = chatMessageRepository),
            turnSubagentValidator = TurnSubagentValidator(maxSubagentDepth = 3),
            tokenEstimator = tokenEstimator,
            hookService = hookService,
        )
    }

    @Test
    fun `on_turn_end runs once for a normal completion with stopReason COMPLETED`() = runTest {
        hooks = onTurnEnd("{stopReason} success={success} depth={depth} agent={agentName}")

        val result = loop().runTurn(taskId = taskId, userInput = "Say hello", mode = TaskMode.AGENT)

        assertTrue(result.success)
        assertEquals(listOf("COMPLETED success=true depth=0 agent=default"), notices)
    }

    @Test
    fun `on_turn_end runs once when the cost limit stops the turn`() = runTest {
        hooks = onTurnEnd("{stopReason}")
        // The session already spent 2.00 USD against a 1.00 USD ceiling: the first iteration stops the turn.
        every { configService.getTyped(ConfigKeys.AGENT_MAX_COST_USD, any()) } returns 1.0
        every { taskRepository.findById(taskId) } returns task(costUsd = 2.0)

        loop().runTurn(taskId = taskId, userInput = "Refactor everything", mode = TaskMode.AGENT)

        assertEquals(listOf("COST_LIMIT"), notices)
    }

    @Test
    fun `on_turn_end runs once when the turn throws`() = runTest {
        hooks = onTurnEnd("{stopReason}")
        answerWith { throw RuntimeException("LLM service unavailable") }

        val thrown = runCatching { loop().runTurn(taskId = taskId, userInput = "Test", mode = TaskMode.AGENT) }.exceptionOrNull()

        assertIs<RuntimeException>(thrown)
        assertEquals(listOf("EXCEPTION"), notices)
    }

    @Test
    fun `a turn refused by before_turn_loop does not fire on_turn_end`() = runTest {
        assumeFalse(isWindows, "POSIX exit code")
        hooks = HooksConfig(
            beforeTurnLoop = listOf(HookDefinition(action = "run_command", command = "echo 'No secrets here' 1>&2; exit 2")),
            onTurnEnd = listOf(HookDefinition(action = "notify", message = "{stopReason}")),
        )

        val result = loop().runTurn(taskId = taskId, userInput = "my password is hunter2", mode = TaskMode.AGENT)

        assertEquals(pl.jclab.refio.core.debug.TurnStopReason.HOOK_BLOCKED, result.stopReason)
        assertEquals(emptyList(), notices)
    }

    @Test
    fun `a cancel from the ACP client is reported as client, not as user`() = runTest {
        hooks = onTurnEnd("{stopReason} {interruptedBy}")
        val modelCalled = CompletableDeferred<Unit>()
        answerWith {
            modelCalled.complete(Unit)
            awaitCancellation()
        }
        val agentLoop = loop()

        val turn = async { agentLoop.runTurn(taskId = taskId, userInput = "Long work", mode = TaskMode.AGENT) }
        modelCalled.await()
        turn.cancel(TurnCancelledException(CancelSource.CLIENT))
        val thrown = runCatching { turn.await() }.exceptionOrNull()

        assertIs<CancellationException>(thrown)
        assertEquals(listOf("CANCELLED client"), notices)
    }

    @Test
    fun `on_agent_error still says cancelled by user for a user stop`() = runTest {
        hooks = HooksConfig(
            onAgentError = listOf(HookDefinition(action = "notify", message = "error: {error}")),
            onTurnEnd = listOf(HookDefinition(action = "notify", message = "end: {stopReason} {interruptedBy}")),
        )
        // Stop pressed in the IDE or Esc in the TUI: the global flag, checked before each iteration.
        GlobalMetrics.requestCancellation()

        val thrown = runCatching { loop().runTurn(taskId = taskId, userInput = "Test", mode = TaskMode.AGENT) }.exceptionOrNull()

        assertNotNull(thrown)
        assertIs<CancellationException>(thrown)
        assertEquals(listOf("error: Operation cancelled by user", "end: CANCELLED user"), notices)
    }

    private fun task(costUsd: Double) = Task(
        id = taskId,
        name = "Test Task",
        mode = TaskMode.AGENT,
        status = TaskStatus.RUNNING,
        readOnly = false,
        pinned = false,
        executionMode = ExecutionMode.INTERACTIVE,
        requiresPlanApproval = false,
        planApproved = false,
        uiState = null,
        coreApiVersion = "1.0",
        projectId = "project-1",
        projectPath = "/test/project",
        rate = null,
        tokensIn = 0,
        tokensOut = 0,
        costUsd = costUsd,
        createdAt = 0L,
        updatedAt = 0L
    )

    private fun message() = ChatMessage(
        id = "msg-1",
        taskId = taskId,
        role = MessageRole.USER,
        content = "Test message",
        thinking = null,
        metadata = null,
        toolCalls = null,
        toolCallId = null,
        isSummarized = false,
        rawOutput = null,
        tokensIn = null,
        tokensOut = null,
        cost = null,
        createdAt = 0L
    )
}
