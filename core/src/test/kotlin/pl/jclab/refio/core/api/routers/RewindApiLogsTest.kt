package pl.jclab.refio.core.api.routers

import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.repositories.ApiLogRepository
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.services.ChatService
import pl.jclab.refio.testutil.TestDatabase
import java.nio.file.Path
import kotlin.test.assertEquals

/**
 * Rewinding a conversation removes the API calls of the rewound turns only: the calls of the turns
 * that stay are still there to inspect in the API log.
 */
class RewindApiLogsTest {

    @TempDir
    lateinit var tmp: Path

    @Test
    fun `rewinding to a turn keeps the API logs of the earlier turns`() {
        TestDatabase.createTemporary(tmp)
        val tasks = TaskRepository()
        val messages = ChatMessageRepository()
        val logs = ApiLogRepository()
        tasks.create(name = "Fix", mode = TaskMode.AGENT, projectId = "p", projectPath = tmp.toString(), id = "t1")

        messages.create(taskId = "t1", role = MessageRole.USER, content = "First question")
        log(logs, "first turn")
        Thread.sleep(5)
        val second = messages.create(taskId = "t1", role = MessageRole.USER, content = "Second question")
        log(logs, "second turn")

        val truncated = ChatRouter(mockk<ChatService>(), messages, tasks).truncateHistoryFromMessage("t1", second.id)
        ApiLogsRouter(logs).deleteApiLogsFrom("t1", truncated.fromCreatedAt!!)

        assertEquals(listOf("first turn"), logs.getRecentLogs(10).filter { it.taskId == "t1" }.map { it.requestSource })
    }

    private fun log(logs: ApiLogRepository, source: String) {
        logs.create(taskId = "t1", provider = "ollama", model = "m", endpoint = "/api/chat", source = source, requestPayload = "{}")
    }
}
