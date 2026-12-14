package pl.jclab.refio.core.api.modules

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.api.TurnRequest
import pl.jclab.refio.core.api.routers.LongTaskRouter
import pl.jclab.refio.core.config.ConfigKey
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.debug.TurnStopReason
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.testutil.TestDatabase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * A message run as attempts continues the conversation the user had with the task, and what the
 * attempts spent is the task's cost, not lost in tasks the user never opens.
 */
class AttemptsCoordinatorTest {

    @TempDir
    lateinit var tmp: Path

    // Real SQLite and file work plus heavy class mocks: on a cold JVM this nears runTest's 10 s default.
    @Test
    fun `each attempt starts with the conversation so far and its cost is added to the task`() = runTest(timeout = 60.seconds) {
        TestDatabase.createTemporary(tmp)
        val persistence = PersistenceModule()
        val project = Files.createDirectories(tmp.resolve("project"))
        Files.writeString(project.resolve("A.kt"), "a")
        persistence.taskRepository.create(name = "Fix", mode = TaskMode.AGENT, projectId = "p", projectPath = project.toString(), id = "t1")
        persistence.chatMessageRepository.create(taskId = "t1", role = MessageRole.USER, content = "Why does FooTest fail?")
        persistence.chatMessageRepository.create(taskId = "t1", role = MessageRole.ASSISTANT, content = "Foo divides by zero when the list is empty.")

        val config = mockk<ConfigService>(relaxed = true)
        every { config.getTyped(any<ConfigKey<Any>>(), any()) } answers { firstArg<ConfigKey<Any>>().default }
        every { config.getTyped(ConfigKeys.ATTEMPTS_COUNT, "t1") } returns 2
        every { config.getTyped(ConfigKeys.ATTEMPTS_ISOLATION, "t1") } returns "sequential"
        every { config.getModel(any(), any()) } returns ("model" to "ollama")
        val llm = mockk<LLMClient>(relaxed = true)

        val seen = mutableListOf<List<String>>()
        val router = mockk<LongTaskRouter>(relaxed = true)
        every { router.spec(any()) } returns null
        coEvery { router.runSingle(any(), any(), any(), any()) } answers {
            val child = firstArg<TurnRequest>().taskId
            seen += persistence.chatMessageRepository.findByTaskId(child).map { it.content }
            persistence.taskRepository.incrementMetrics(child, tokensIn = 100, tokensOut = 10, costUsd = 0.25)
            TurnResult(success = true, response = "done", iterations = 1, tokensIn = 100, tokensOut = 10, cost = 0.25, stopReason = TurnStopReason.COMPLETED)
        }

        val coordinator = AttemptsCoordinator(persistence, config, llm, { project }, { router }, siblingRouter = null)
        coordinator.runIfEnabled(TurnRequest(taskId = "t1", userInput = "Now fix it", mode = TaskMode.AGENT), null, null, null)

        assertEquals(2, seen.size)
        seen.forEach { history ->
            assertEquals(listOf("Why does FooTest fail?", "Foo divides by zero when the list is empty."), history.take(2), "history: $history")
        }
        assertEquals(0.50, persistence.taskRepository.findById("t1")!!.costUsd, 1e-9, "both attempts are booked on the task")
        assertTrue(Files.readString(project.resolve("A.kt")) == "a")
    }
}
