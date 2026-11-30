package pl.jclab.refio.core.db.migrations

import pl.jclab.refio.core.logging.dualLogger
import java.sql.Connection

private val logger = dualLogger("V9SnapshotUndoColumns")

/**
 * Adds the columns that let a task be undone turn by turn:
 * - `snapshot_groups.user_message_id`: the user chat message whose turn took the snapshot.
 *   Older groups stay NULL and are assigned to a turn by their creation time.
 * - `snapshots.absent`: the file did not exist before the write, so undoing it deletes the file.
 *   Older rows default to false.
 * Each column is added only when missing, so a fresh database and a second run are unaffected.
 */
class V9SnapshotUndoColumns : SqliteMigration() {
    override val version: Int = 9

    override fun migrateOnConnection(jdbc: Connection) {
        jdbc.createStatement().use { st ->
            if (tableExists(jdbc, "snapshot_groups") && !columnExists(jdbc, "snapshot_groups", "user_message_id")) {
                st.executeUpdate("ALTER TABLE snapshot_groups ADD COLUMN user_message_id VARCHAR(36) NULL")
                logger.info { "Added snapshot_groups.user_message_id column" }
            }
            if (tableExists(jdbc, "snapshots") && !columnExists(jdbc, "snapshots", "absent")) {
                st.executeUpdate("ALTER TABLE snapshots ADD COLUMN absent BOOLEAN NOT NULL DEFAULT 0")
                logger.info { "Added snapshots.absent column" }
            }
        }
    }
}
