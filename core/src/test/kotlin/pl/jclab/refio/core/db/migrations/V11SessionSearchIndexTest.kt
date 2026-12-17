package pl.jclab.refio.core.db.migrations

import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import pl.jclab.refio.core.db.ChatMessagesTable
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.TasksTable
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A database that already holds conversations gets a word index over what the user and the model
 * said; tool output stays out of it, and the index follows every later change of the messages.
 */
class V11SessionSearchIndexTest {

    private val url = "jdbc:sqlite:file:v11-${System.nanoTime()}?mode=memory&cache=shared"
    private val keepAlive: Connection = DriverManager.getConnection(url)
    private val db = Database.connect(
        url = url,
        driver = "org.sqlite.JDBC",
        setupConnection = { it.createStatement().use { st -> st.execute("PRAGMA foreign_keys=ON") } },
    )

    @AfterTest
    fun tearDown() {
        keepAlive.close()
    }

    private fun createSchema() {
        transaction(db) { SchemaUtils.create(TasksTable, ChatMessagesTable) }
    }

    private fun task(id: String) {
        transaction(db) {
            TasksTable.insert {
                it[TasksTable.id] = id
                it[name] = "session $id"
                it[mode] = TaskMode.AGENT
                it[projectId] = "project-a"
            }
        }
    }

    private fun message(id: String, taskId: String, role: MessageRole, content: String) {
        transaction(db) {
            ChatMessagesTable.insert {
                it[ChatMessagesTable.id] = id
                it[ChatMessagesTable.taskId] = taskId
                it[ChatMessagesTable.role] = role
                it[ChatMessagesTable.content] = content
            }
        }
    }

    /** Ids of the messages whose indexed text contains [word]. */
    private fun matches(word: String): Set<String> {
        val ids = mutableSetOf<String>()
        keepAlive.prepareStatement(
            "SELECT m.id FROM chat_messages_fts f JOIN chat_messages m ON m.rowid = f.rowid WHERE chat_messages_fts MATCH ?"
        ).use { ps ->
            ps.setString(1, "\"$word\"")
            ps.executeQuery().use { rs -> while (rs.next()) ids += rs.getString(1) }
        }
        return ids
    }

    @Test
    fun `messages stored before the migration are found by their words, tool output is not`() {
        createSchema()
        task("t1")
        message("m-user", "t1", MessageRole.USER, "the gradle wrapper fails on startup")
        message("m-assistant", "t1", MessageRole.ASSISTANT, "regenerated the gradle wrapper jar")
        message("m-tool", "t1", MessageRole.TOOL, "gradle build output 300 lines")

        V11SessionSearchIndex().migrate(db)

        assertEquals(setOf("m-user", "m-assistant"), matches("gradle"))
        assertEquals(emptySet(), matches("output"), "tool results must stay out of the index")
    }

    @Test
    fun `messages written after the migration are indexed, changed and removed through the triggers`() {
        createSchema()
        task("t1")
        V11SessionSearchIndex().migrate(db)

        message("m1", "t1", MessageRole.USER, "flaky integration test in billing")
        message("m2", "t1", MessageRole.TOOL, "billing stack trace")
        assertEquals(setOf("m1"), matches("billing"))

        transaction(db) {
            ChatMessagesTable.update({ ChatMessagesTable.id eq "m1" }) { it[content] = "slow integration test in reports" }
        }
        assertEquals(emptySet(), matches("billing"), "the old words of a changed message are gone")
        assertEquals(setOf("m1"), matches("reports"))

        transaction(db) { ChatMessagesTable.deleteWhere { id eq "m1" } }
        assertEquals(emptySet(), matches("reports"))
    }

    @Test
    fun `after the messages get new row numbers, as VACUUM may give them, a rebuild points the index at the right messages`() {
        createSchema()
        task("t1")
        message("m-old", "t1", MessageRole.USER, "migrate the billing schema")
        message("m-tool", "t1", MessageRole.TOOL, "gradle build output")
        message("m-new", "t1", MessageRole.ASSISTANT, "the gradle wrapper is fixed")
        V11SessionSearchIndex().migrate(db)
        // VACUUM may renumber the implicit rowids of a table without an INTEGER PRIMARY KEY; the
        // update trigger watches only content and role, so the index keeps the old numbers.
        keepAlive.createStatement().use { it.executeUpdate("UPDATE chat_messages SET rowid = rowid + 1000") }
        keepAlive.createStatement().use { it.executeUpdate("UPDATE chat_messages SET rowid = rowid - 999 WHERE id = 'm-tool'") }

        V11SessionSearchIndex.rebuildIndex(keepAlive)

        assertEquals(setOf("m-new"), matches("gradle"))
        assertEquals(setOf("m-old"), matches("billing"))
        message("m-later", "t1", MessageRole.USER, "billing again")
        transaction(db) { ChatMessagesTable.deleteWhere { ChatMessagesTable.id eq "m-old" } }
        assertEquals(setOf("m-later"), matches("billing"), "the triggers work on the rebuilt index")
    }

    @Test
    fun `deleting a task removes its messages from the index through the cascade`() {
        createSchema()
        task("t1")
        task("t2")
        message("m1", "t1", MessageRole.USER, "migrate the invoices table")
        message("m2", "t2", MessageRole.ASSISTANT, "the invoices table now has an index")
        V11SessionSearchIndex().migrate(db)

        transaction(db) { TasksTable.deleteWhere { id eq "t1" } }

        assertEquals(setOf("m2"), matches("invoices"))
    }

    @Test
    fun `running the migration a second time neither fails nor indexes a message twice`() {
        createSchema()
        task("t1")
        message("m1", "t1", MessageRole.USER, "rotate the signing keys")

        V11SessionSearchIndex().migrate(db)
        V11SessionSearchIndex().migrate(db)

        val rows = keepAlive.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM chat_messages_fts WHERE chat_messages_fts MATCH '\"signing\"'").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
        assertEquals(1, rows)
        transaction(db) { ChatMessagesTable.deleteWhere { id eq "m1" } }
        keepAlive.createStatement().use { st ->
            st.execute("INSERT INTO chat_messages_fts(chat_messages_fts) VALUES('integrity-check')")
        }
        assertEquals(emptySet(), matches("signing"))
    }

    @Test
    fun `a database without chat_messages is left alone`() {
        V11SessionSearchIndex().migrate(db)

        assertFalse(tableExists(keepAlive, V11SessionSearchIndex.FTS_TABLE))
    }

    @Test
    fun `ensureIndex builds the index on a fresh database once its tables exist`() {
        V11SessionSearchIndex().migrate(db)
        createSchema()
        task("t1")

        val built = V11SessionSearchIndex.ensureIndex(keepAlive)
        message("m1", "t1", MessageRole.ASSISTANT, "added a retry to the payment client")

        assertTrue(built)
        assertEquals(setOf("m1"), matches("payment"))
    }
}
