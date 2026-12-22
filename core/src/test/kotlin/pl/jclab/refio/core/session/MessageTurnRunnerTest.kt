package pl.jclab.refio.core.session

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.TurnProfileOverrides
import pl.jclab.refio.core.api.TurnRequest
import pl.jclab.refio.core.api.TurnRunProfile
import pl.jclab.refio.core.api.routers.ChatRouter
import pl.jclab.refio.core.api.routers.LongTaskRouter
import pl.jclab.refio.core.config.ConfigKey
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.TaskStatus
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.db.repositories.TaskStateRepository
import pl.jclab.refio.core.debug.TurnStopReason
import pl.jclab.refio.core.models.api.ChatCosts
import pl.jclab.refio.core.models.api.ChatResponse
import pl.jclab.refio.core.services.AgentPlanStep
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.longtask.CheckResult
import pl.jclab.refio.core.services.longtask.LongTaskCommand
import pl.jclab.refio.core.services.longtask.LongTaskStatus
import pl.jclab.refio.core.services.longtask.RoundCheck
import pl.jclab.refio.core.services.longtask.RoundFacts
import pl.jclab.refio.core.subagents.SubagentRouter
import pl.jclab.refio.testutil.TestDatabase
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Every front end (IDE, TUI, headless, ACP) sends a message through one runner, so a message behaves
 * the same wherever it is typed: the long task's rounds, `@name` subagents, the task status in
 * history, and the cost of a chat reply.
 */
class MessageTurnRunnerTest {

    private lateinit var db: TestDatabase.SharedInMemoryDb
    private val tasks = TaskRepository()
    private val store = TaskStateRepository()
    private val configService = mockk<ConfigService>(relaxed = true)
    private val chatRouter = mockk<ChatRouter>()
    private val subagentRouter = mockk<SubagentRouter>()

    /** Every turn the agent was asked to run, in order. */
    private val turns = mutableListOf<TurnRequest>()

    /** The task's status as history showed it while each turn was running. */
    private val statusDuringTurn = mutableListOf<TaskStatus?>()

    /** What the next turn does instead of finishing normally. */
    private var turnFails: Throwable? = null

    private val failingCheck = object : RoundCheck {
        override val label = "until: npm test"
        override suspend fun check(turn: TurnResult): CheckResult =
            CheckResult(passed = false, exitCode = 1, errorLines = 3, tail = "FAILED", timedOut = false)
    }

    private val facts = object : RoundFacts {
        override fun filesWritten(taskId: String, sinceMs: Long) = 1
        override fun planSteps(taskId: String) = emptyList<AgentPlanStep>()
    }

    private lateinit var longTaskRouter: LongTaskRouter
    private lateinit var runner: MessageTurnRunner

    @BeforeEach
    fun setup() {
        db = TestDatabase.createSharedInMemory()
        transaction { tasks.create(name = "Stubs", mode = TaskMode.AGENT, projectId = "p", projectPath = "/tmp/p", id = "t1") }
        every { configService.getTyped(any<ConfigKey<Any>>(), any()) } answers { firstArg<ConfigKey<Any>>().default }
        every { subagentRouter.toSubagentTurnRequest(any()) } answers {
            val base = firstArg<TurnRequest>()
            if (base.userInput.startsWith("@reviewer")) {
                base.copy(
                    userInput = "Review the last change",
                    runProfile = TurnRunProfile.SUBAGENT,
                    profileOverrides = TurnProfileOverrides(subagentName = "reviewer"),
                )
            } else {
                null
            }
        }
        longTaskRouter = LongTaskRouter(
            store = store,
            taskRepository = tasks,
            configService = configService,
            runTurn = { request, _, _ ->
                turns += request
                statusDuringTurn += tasks.findById(request.taskId)?.status
                turnFails?.let { throw it }
                TurnResult(success = true, response = "Done.", iterations = 4, tokensIn = 0, tokensOut = 0, cost = 0.0, stopReason = TurnStopReason.COMPLETED)
            },
            facts = facts,
            checkFactory = { _, _ -> failingCheck },
            originalRequest = { "Implement the stubs" },
            isCancelled = { false },
        )
        runner = MessageTurnRunner(chatRouter, longTaskRouter, subagentRouter, tasks)
    }

    @AfterEach
    fun tearDown() {
        db.keepAlive.close()
    }

    private fun message(text: String, mode: TaskMode = TaskMode.AGENT, resume: Boolean = false) =
        MessageTurn(taskId = "t1", mode = mode, input = text, resume = resume)

    @Test
    fun `ACP-like request in AGENT mode with an until condition runs rounds, not a single turn`() = runTest {
        longTaskRouter.handle("t1", LongTaskCommand.Until("npm test"))
        longTaskRouter.handle("t1", LongTaskCommand.Rounds(2))

        val outcome = runner.run(message("Implement the stubs"))

        assertEquals(2, turns.size, "two rounds, each ending with a failing check")
        val turn = assertIs<MessageTurnOutcome.Turn>(outcome)
        assertEquals(LongTaskStatus.INCOMPLETE, assertNotNull(turn.loop).status)
        assertEquals(TaskStatus.INCOMPLETE, turn.status, "the tests still fail, so the task is not done")
        assertEquals(TaskStatus.INCOMPLETE, tasks.findById("t1")?.status)
    }

    @Test
    fun `an agent turn shows the task as running while it works and as succeeded after`() = runTest {
        val outcome = runner.run(message("Implement the stubs"))

        assertEquals(listOf<TaskStatus?>(TaskStatus.RUNNING), statusDuringTurn)
        assertEquals(TaskStatus.SUCCESS, assertIs<MessageTurnOutcome.Turn>(outcome).status)
        assertEquals(TaskStatus.SUCCESS, tasks.findById("t1")?.status)
    }

    @Test
    fun `resume with no stopped long task reports nothing to resume and does not post the text`() = runTest {
        val outcome = runner.run(message("continue", resume = true))

        assertSame(MessageTurnOutcome.NothingToResume, outcome)
        assertTrue(turns.isEmpty(), "the continue text must not be sent to the model as a new request")
        assertEquals(TaskStatus.NEW, tasks.findById("t1")?.status, "nothing ran, so history must not change")
    }

    @Test
    fun `resume of a stopped long task goes on with the original request`() = runTest {
        longTaskRouter.handle("t1", LongTaskCommand.Until("npm test"))
        longTaskRouter.handle("t1", LongTaskCommand.Rounds(1))
        runner.run(message("Implement the stubs"))
        longTaskRouter.handle("t1", LongTaskCommand.Rounds(2))

        val outcome = runner.run(message("continue", resume = true))

        assertIs<MessageTurnOutcome.Turn>(outcome)
        assertEquals(2, turns.size, "one round before the stop, one more after the resume")
        assertTrue(turns.last().userInput.contains("Implement the stubs"), "the round carries the task's original request, not the continue text")
    }

    @Test
    fun `cancellation marks the task CANCELED and rethrows`() = runTest {
        turnFails = CancellationException("Stop pressed")

        assertFailsWith<CancellationException> { runner.run(message("Implement the stubs")) }

        assertEquals(TaskStatus.CANCELED, tasks.findById("t1")?.status)
    }

    @Test
    fun `failure marks FAILED and rethrows`() = runTest {
        val failure = IllegalStateException("provider unreachable")
        turnFails = failure

        val thrown = assertFailsWith<IllegalStateException> { runner.run(message("Implement the stubs")) }

        assertSame(failure, thrown, "the caller must see the original error to show it")
        assertEquals(TaskStatus.FAILED, tasks.findById("t1")?.status)
    }

    @Test
    fun `at-mention of a subagent is resolved for a new message but not for a resume`() = runTest {
        runner.run(message("@reviewer look at the last change"))

        assertEquals(TurnRunProfile.SUBAGENT, turns.single().runProfile)
        assertEquals("Review the last change", turns.single().userInput)

        longTaskRouter.handle("t1", LongTaskCommand.Until("npm test"))
        longTaskRouter.handle("t1", LongTaskCommand.Rounds(1))
        runner.run(message("Implement the stubs"))
        verify(exactly = 2) { subagentRouter.toSubagentTurnRequest(any()) }
        longTaskRouter.handle("t1", LongTaskCommand.Rounds(2))

        runner.run(message("@reviewer look at the last change", resume = true))

        verify(exactly = 2) { subagentRouter.toSubagentTurnRequest(any()) }
        assertEquals(TurnRunProfile.DEFAULT, turns.last().runProfile, "a resumed loop keeps working on the task itself")
    }

    @Test
    fun `CHAT turn reports cost and tokens from the chat response`() = runTest {
        coEvery { chatRouter.chat(any(), any(), any()) } returns ChatResponse(
            requestId = "r1",
            taskId = "t1",
            messageId = "m1",
            output = "Hello.",
            costs = ChatCosts(tokensIn = 120, tokensOut = 30, usdEst = 0.0042, cachedTokens = 64),
        )

        val outcome = runner.run(message("Hi", mode = TaskMode.CHAT))

        val chat = assertIs<MessageTurnOutcome.Chat>(outcome)
        assertEquals(120, chat.tokensIn)
        assertEquals(30, chat.tokensOut)
        assertEquals(0.0042, chat.cost)
        assertEquals(64, chat.cachedTokens)
        assertTrue(turns.isEmpty(), "a chat message never runs the agent loop")
    }
}
