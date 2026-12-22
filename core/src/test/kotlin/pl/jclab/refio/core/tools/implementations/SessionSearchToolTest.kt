package pl.jclab.refio.core.tools.implementations

import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import pl.jclab.refio.core.db.ChatMessagesTable
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.TasksTable
import pl.jclab.refio.core.db.migrations.V11SessionSearchIndex
import pl.jclab.refio.core.services.PermissionLevel
import pl.jclab.refio.core.services.SessionSearchService
import pl.jclab.refio.core.services.ToolPermissionConfig
import pl.jclab.refio.core.services.ToolPermissionsService
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.testutil.TestDatabase
import java.sql.Connection
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `session_search` answers from the earlier sessions of the project of the session that calls it,
 * never from that session itself, and refuses arguments it cannot use.
 */
class SessionSearchToolTest {

    private val shared = TestDatabase.createSharedInMemory()
    private val tool = SessionSearchTool(SessionSearchService())

    @BeforeTest
    fun setUp() {
        transaction(shared.database) {
            V11SessionSearchIndex.ensureIndex(TransactionManager.current().connection.connection as Connection)
        }
        task("current", "project-a", "Today")
        task("earlier", "project-a", "Fix the importer")
        task("elsewhere", "project-b", "Other project")
        message("current", "how did we fix the importer encoding")
        message("earlier", "the importer encoding is now read from the file header")
        message("elsewhere", "importer encoding in another project")
    }

    @AfterTest
    fun tearDown() {
        shared.keepAlive.close()
    }

    private fun task(id: String, project: String, name: String) {
        transaction(shared.database) {
            TasksTable.insert {
                it[TasksTable.id] = id
                it[TasksTable.name] = name
                it[mode] = TaskMode.AGENT
                it[projectId] = project
            }
        }
    }

    private fun message(taskId: String, content: String) {
        transaction(shared.database) {
            ChatMessagesTable.insert {
                it[ChatMessagesTable.taskId] = taskId
                it[role] = MessageRole.ASSISTANT
                it[ChatMessagesTable.content] = content
            }
        }
    }

    private fun run(vararg params: Pair<String, Any>) = runBlocking {
        tool.execute(mapOf(ToolInternalParams.TASK_ID to "current", *params))
    }

    @Test
    fun `answers with the earlier sessions of the caller's project and their ids`() {
        val result = run("query" to "importer encoding")

        assertTrue(result.success, result.error)
        val output = result.output.orEmpty()
        assertTrue(output.contains("session earlier"), output)
        assertTrue(output.contains("Fix the importer"), output)
        assertFalse(output.contains("session current"), "the calling session must not find itself: $output")
        assertFalse(output.contains("session elsewhere"), "another project must not leak in: $output")
    }

    @Test
    fun `no match is a successful answer that says so`() {
        val result = run("query" to "kubernetes")

        assertTrue(result.success, result.error)
        assertTrue(result.output.orEmpty().startsWith("No earlier session"), result.output)
    }

    @Test
    fun `a missing or blank query is refused`() {
        assertFalse(run().success)
        assertFalse(run("query" to "   ").success)
    }

    @Test
    fun `a limit that is not a positive whole number is refused`() {
        assertFalse(run("query" to "importer", "limit" to "many").success)
        assertFalse(run("query" to "importer", "limit" to 0).success)
        assertFalse(run("query" to "importer", "limit" to 2.5).success)
        assertTrue(run("query" to "importer", "limit" to 1).success)
        assertTrue(run("query" to "importer", "limit" to 3.0).success, "JSON numbers arrive as doubles")
    }

    @Test
    fun `takes the session from the task id the turn loop passes to every tool`() {
        val result = runBlocking { tool.execute(mapOf("taskId" to "current", "query" to "importer encoding")) }

        assertTrue(result.success, result.error)
        assertTrue(result.output.orEmpty().contains("session earlier"), result.output)
        assertFalse(result.output.orEmpty().contains("session current"), result.output)
    }

    @Test
    fun `without a session to search from the call is refused`() {
        val result = runBlocking { tool.execute(mapOf("query" to "importer")) }

        assertFalse(result.success)
    }

    @Test
    fun `is read-only and therefore on in PLAN and AGENT by default`() {
        val permissions = ToolPermissionsService(mockk(relaxed = true)).getDefaultPermissionConfig(tool)

        assertEquals("session_search", tool.name)
        assertEquals(ToolPermissionConfig(PermissionLevel.ON, PermissionLevel.ON), permissions)
    }
}
