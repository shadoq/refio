package pl.jclab.refio.core.db.migrations

import pl.jclab.refio.core.logging.dualLogger
import java.sql.Connection

private val logger = dualLogger("V10SharedToolOutput")

/**
 * Keeps a tool's full output once, in `subtasks.result`:
 * - adds `subtasks.summary_is_result`, and where the summary is the result itself, stores the
 *   summary as NULL with the flag set;
 * - sets `chat_messages.raw_output` to NULL where it is a copy of its subtask's result.
 *
 * The repositories read the result in both places, so what callers see does not change. The freed
 * pages go back to the disk when the database is compacted at start.
 */
class V10SharedToolOutput : SqliteMigration() {
    override val version: Int = 10

    override fun migrateOnConnection(jdbc: Connection) {
        if (!tableExists(jdbc, "subtasks")) return
        jdbc.createStatement().use { st ->
            if (!columnExists(jdbc, "subtasks", "summary_is_result")) {
                st.executeUpdate("ALTER TABLE subtasks ADD COLUMN summary_is_result BOOLEAN NOT NULL DEFAULT 0")
            }
            val summaries = st.executeUpdate(
                "UPDATE subtasks SET summary = NULL, summary_is_result = 1 WHERE summary IS NOT NULL AND summary = result",
            )
            val rawOutputs = if (tableExists(jdbc, "chat_messages")) {
                st.executeUpdate(
                    "UPDATE chat_messages SET raw_output = NULL " +
                        "WHERE raw_output IS NOT NULL AND subtask_id IS NOT NULL AND role = 'TOOL' " +
                        "AND raw_output = (SELECT result FROM subtasks WHERE subtasks.id = chat_messages.subtask_id)",
                )
            } else {
                0
            }
            logger.info { "Tool output kept once: $summaries summaries and $rawOutputs message copies now read the subtask result" }
        }
    }
}
