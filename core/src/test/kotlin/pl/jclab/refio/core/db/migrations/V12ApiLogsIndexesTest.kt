package pl.jclab.refio.core.db.migrations

import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A database from before these indexes gets them; a fresh one is left to the table definition. */
class V12ApiLogsIndexesTest {

    private val jdbc: Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    @AfterTest
    fun tearDown() {
        jdbc.close()
    }

    private fun exec(sql: String) {
        jdbc.createStatement().use { it.executeUpdate(sql) }
    }

    private fun indexes(): Set<String> = jdbc.createStatement().use { st ->
        st.executeQuery("SELECT name FROM sqlite_master WHERE type = 'index' AND name LIKE 'idx_%'").use { rs ->
            buildSet { while (rs.next()) add(rs.getString(1)) }
        }
    }

    @Test
    fun `adds both indexes, and a second run leaves them`() {
        exec("CREATE TABLE api_logs (id VARCHAR(36) PRIMARY KEY, subtask_id VARCHAR(36) NULL, created_at BIGINT NOT NULL)")

        V12ApiLogsIndexes().migrateOnConnection(jdbc)
        V12ApiLogsIndexes().migrateOnConnection(jdbc)

        assertEquals(setOf("idx_api_logs_created", "idx_api_logs_subtask"), indexes())
    }

    @Test
    fun `a database without the table is left alone`() {
        V12ApiLogsIndexes().migrateOnConnection(jdbc)

        assertTrue(indexes().isEmpty())
    }
}
