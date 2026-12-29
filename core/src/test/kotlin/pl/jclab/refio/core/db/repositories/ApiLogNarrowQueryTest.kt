package pl.jclab.refio.core.db.repositories

import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.ApiLogSummary
import pl.jclab.refio.core.db.ApiLogsTable
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.testutil.TestDatabase
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Listings read every column of an API log except the request and response payloads. */
class ApiLogNarrowQueryTest {

    private lateinit var db: TestDatabase.SharedInMemoryDb
    private val logs = ApiLogRepository()

    @BeforeEach
    fun setup() {
        db = TestDatabase.createSharedInMemory()
        TaskRepository().create(name = "t", mode = TaskMode.AGENT, projectId = "p", projectPath = "/p", id = "task-1")
    }

    @AfterEach
    fun tearDown() {
        db.keepAlive.close()
    }

    private fun log(id: String, taskId: String?, model: String, at: Long) = transaction {
        ApiLogsTable.insert {
            it[ApiLogsTable.id] = id
            it[ApiLogsTable.taskId] = taskId
            it[provider] = "ollama"
            it[ApiLogsTable.model] = model
            it[endpoint] = "http://localhost"
            it[requestPayload] = "request"
            it[responsePayload] = "response"
            it[createdAt] = at
        }
    }

    private fun summary(id: String, taskId: String?, model: String, at: Long) = ApiLogSummary(
        id = id, taskId = taskId, subtaskId = null, provider = "ollama", model = model, endpoint = "http://localhost",
        requestSource = null, httpStatus = null, inputTokens = 0, outputTokens = 0, costUsd = 0.0, latencyMs = 0,
        errorMessage = null, errorType = null, createdAt = at
    )

    @Test
    fun `recent summaries are the newest first, up to the limit`() {
        log("a", "task-1", "first", at = 1)
        log("b", null, "second", at = 2)
        log("c", "task-1", "third", at = 3)

        assertEquals(
            listOf(summary("c", "task-1", "third", 3), summary("b", null, "second", 2)),
            logs.getRecentLogSummaries(2)
        )
    }

    @Test
    fun `task summaries and first model cover that task only`() {
        log("other", null, "other-model", at = 0)
        log("a", "task-1", "first", at = 1)
        log("c", "task-1", "third", at = 3)

        assertEquals(listOf("c", "a"), logs.findSummariesByTaskId("task-1").map { it.id })
        assertEquals("ollama" to "first", logs.findFirstModelUsed("task-1"))
        assertNull(logs.findFirstModelUsed("task-without-calls"))
    }
}
