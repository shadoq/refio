package pl.jclab.refio.core.db.migrations

import java.sql.Connection

/**
 * Indexes `api_logs` on `created_at` (recent calls, global statistics, retention) and on
 * `subtask_id` (the cascade from deleted subtasks), which otherwise scan the whole table with its
 * payloads. A fresh database gets both from the table definition.
 */
class V12ApiLogsIndexes : SqliteMigration() {
    override val version: Int = 12

    override fun migrateOnConnection(jdbc: Connection) {
        if (!tableExists(jdbc, "api_logs")) return
        jdbc.createStatement().use { st ->
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_api_logs_created ON api_logs (created_at)")
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_api_logs_subtask ON api_logs (subtask_id)")
        }
    }
}
