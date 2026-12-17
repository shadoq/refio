package pl.jclab.refio.core.services

import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import pl.jclab.refio.core.db.ChatMessagesTable
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.TasksTable
import pl.jclab.refio.core.db.migrations.V11SessionSearchIndex
import pl.jclab.refio.testutil.TestDatabase
import java.sql.Connection
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Searching earlier sessions: only sessions of the same project, never the one asking, the words
 * of the query never read as search syntax, and the same answer without the word index.
 */
class SessionSearchServiceTest {

    private val shared = TestDatabase.createSharedInMemory()
    private val service = SessionSearchService()

    @AfterTest
    fun tearDown() {
        shared.keepAlive.close()
    }

    private fun buildIndex() {
        transaction(shared.database) {
            V11SessionSearchIndex.ensureIndex(TransactionManager.current().connection.connection as Connection)
        }
    }

    private fun task(id: String, project: String, name: String = "session $id") {
        transaction(shared.database) {
            TasksTable.insert {
                it[TasksTable.id] = id
                it[TasksTable.name] = name
                it[mode] = TaskMode.AGENT
                it[projectId] = project
            }
        }
    }

    private fun message(taskId: String, role: MessageRole, content: String, createdAt: Long = 1_000L) {
        transaction(shared.database) {
            ChatMessagesTable.insert {
                it[ChatMessagesTable.taskId] = taskId
                it[ChatMessagesTable.role] = role
                it[ChatMessagesTable.content] = content
                it[ChatMessagesTable.createdAt] = createdAt
            }
        }
    }

    @Test
    fun `finds messages of the same project only`() {
        buildIndex()
        task("a1", "project-a", name = "Fix the wrapper")
        task("b1", "project-b")
        message("a1", MessageRole.ASSISTANT, "regenerated the gradle wrapper jar")
        message("b1", MessageRole.USER, "the gradle wrapper of the other project")

        val hits = service.search("project-a", "gradle wrapper")

        assertEquals(listOf("a1"), hits.map { it.taskId })
        assertEquals("Fix the wrapper", hits.single().sessionName)
        assertEquals("ASSISTANT", hits.single().role)
        assertTrue(hits.single().snippet.contains("gradle wrapper"), hits.single().snippet)
    }

    @Test
    fun `the session that asks is left out of its own results`() {
        buildIndex()
        task("current", "project-a")
        task("earlier", "project-a")
        message("current", MessageRole.USER, "how did we fix the flaky billing test")
        message("earlier", MessageRole.ASSISTANT, "the flaky billing test waited on the clock")

        val hits = service.search("project-a", "flaky billing", excludeTaskId = "current")

        assertEquals(listOf("earlier"), hits.map { it.taskId })
    }

    @Test
    fun `quotes, stars, dashes and colons in the query are words, not search syntax`() {
        buildIndex()
        task("a1", "project-a")
        message("a1", MessageRole.USER, "fix gradle wrapper (x) today")

        val hits = service.search("project-a", "\"gradle* -wrapper: (x)")

        assertEquals(listOf("a1"), hits.map { it.taskId })
    }

    @Test
    fun `every word must occur in the message`() {
        buildIndex()
        task("a1", "project-a")
        message("a1", MessageRole.USER, "rotate the signing keys")

        assertEquals(emptyList(), service.search("project-a", "rotate certificates"))
    }

    @Test
    fun `tool output is not searched`() {
        buildIndex()
        task("a1", "project-a")
        message("a1", MessageRole.TOOL, "stack trace of the importer")

        assertEquals(emptyList(), service.search("project-a", "importer"))
    }

    @Test
    fun `equally good matches come newest first`() {
        buildIndex()
        task("old", "project-a")
        task("new", "project-a")
        message("old", MessageRole.USER, "upgrade the ktor client", createdAt = 1_000L)
        message("new", MessageRole.USER, "upgrade the ktor client", createdAt = 2_000L)

        assertEquals(listOf("new", "old"), service.search("project-a", "ktor").map { it.taskId })
    }

    @Test
    fun `at most ten matches are returned`() {
        buildIndex()
        task("a1", "project-a")
        repeat(12) { i -> message("a1", MessageRole.USER, "cache eviction note $i", createdAt = i.toLong()) }

        assertEquals(10, service.search("project-a", "eviction", limit = 50).size)
        assertEquals(3, service.search("project-a", "eviction", limit = 3).size)
    }

    @Test
    fun `a blank query finds nothing`() {
        buildIndex()
        task("a1", "project-a")
        message("a1", MessageRole.USER, "anything at all")

        assertEquals(emptyList(), service.search("project-a", "   "))
    }

    @Test
    fun `without the word index the messages are scanned and give the same result`() {
        task("a1", "project-a")
        task("a2", "project-a")
        task("b1", "project-b")
        message("a1", MessageRole.ASSISTANT, "regenerated the Gradle wrapper jar after 1000 builds", createdAt = 1_000L)
        message("a2", MessageRole.TOOL, "gradle wrapper output")
        message("b1", MessageRole.USER, "gradle wrapper elsewhere")
        message("a2", MessageRole.USER, "100% of the runs fail", createdAt = 500L)

        val hits = service.search("project-a", "gradle wrapper")
        val literal = service.search("project-a", "100%")

        assertEquals(listOf("a1"), hits.map { it.taskId })
        assertTrue(hits.single().snippet.contains("Gradle wrapper"), hits.single().snippet)
        assertEquals(listOf("a2"), literal.map { it.taskId }, "% is a character to find, not a wildcard")
    }

    @Test
    fun `projectIdOfTask names the project a task belongs to`() {
        task("a1", "project-a")

        assertEquals("project-a", service.projectIdOfTask("a1"))
        assertEquals(null, service.projectIdOfTask("missing"))
    }
}
