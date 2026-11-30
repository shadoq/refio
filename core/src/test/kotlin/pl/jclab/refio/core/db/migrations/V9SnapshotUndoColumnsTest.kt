package pl.jclab.refio.core.db.migrations

import org.jetbrains.exposed.sql.Database
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A database from before undo turn by turn gets the two columns it needs; the snapshots it already
 * holds stay what they were: not tied to a turn, and of files that existed.
 */
class V9SnapshotUndoColumnsTest {

    private val url = "jdbc:sqlite:file:v9-${System.nanoTime()}?mode=memory&cache=shared"
    private val keepAlive: Connection = DriverManager.getConnection(url)
    private val db = Database.connect(url = url, driver = "org.sqlite.JDBC")

    @AfterTest
    fun tearDown() {
        keepAlive.close()
    }

    private fun exec(sql: String) {
        keepAlive.createStatement().use { it.executeUpdate(sql) }
    }

    private fun seedSchemaWithoutColumns() {
        exec("CREATE TABLE snapshot_groups (id VARCHAR(36) PRIMARY KEY, task_id VARCHAR(36) NOT NULL, subtask_id VARCHAR(36) NULL, created_at BIGINT NOT NULL)")
        exec(
            "CREATE TABLE snapshots (id VARCHAR(36) PRIMARY KEY, task_id VARCHAR(36) NOT NULL, group_id VARCHAR(36) NOT NULL, " +
                "file_path TEXT NOT NULL, content_hash VARCHAR(64) NOT NULL, created_at BIGINT NOT NULL)"
        )
        exec("INSERT INTO snapshot_groups VALUES ('g1', 't1', 's1', 1)")
        exec("INSERT INTO snapshots VALUES ('n1', 't1', 'g1', 'a.kt', 'hash', 1)")
    }

    private fun single(sql: String): Any? = keepAlive.createStatement().use { st ->
        st.executeQuery(sql).use { rs ->
            rs.next()
            rs.getObject(1)
        }
    }

    @Test
    fun `adds the columns to a database without them and keeps old rows as they were`() {
        seedSchemaWithoutColumns()

        V9SnapshotUndoColumns().migrate(db)

        assertTrue(columnExists(keepAlive, "snapshot_groups", "user_message_id"))
        assertTrue(columnExists(keepAlive, "snapshots", "absent"))
        assertNull(single("SELECT user_message_id FROM snapshot_groups WHERE id = 'g1'"))
        assertEquals(0, (single("SELECT absent FROM snapshots WHERE id = 'n1'") as Number).toInt())

        V9SnapshotUndoColumns().migrate(db)

        assertTrue(columnExists(keepAlive, "snapshots", "absent"), "a second run must leave the columns alone")
    }

    @Test
    fun `fresh database without tables is left alone`() {
        V9SnapshotUndoColumns().migrate(db)

        assertTrue(!tableExists(keepAlive, "snapshots"))
    }
}
