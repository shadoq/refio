package pl.jclab.refio.core.db.migrations

import pl.jclab.refio.core.logging.dualLogger
import java.sql.Connection
import java.sql.SQLException

private val logger = dualLogger("V11SessionSearchIndex")

/**
 * Full-text index over what the user and the model said in every session (`chat_messages` rows of
 * role USER and ASSISTANT), so an earlier conversation of a project can be searched by its words.
 *
 * `chat_messages_fts` is an FTS5 table that reads its text from `chat_messages` (external content)
 * and is kept in step by three triggers, so no code that writes messages changes. Tool results are
 * left out: they are large and their words are noise for this search. When the SQLite build has no
 * FTS5 module, nothing is created and the search falls back to `LIKE`.
 */
class V11SessionSearchIndex : SqliteMigration() {
    override val version: Int = 11

    override fun migrateOnConnection(jdbc: Connection) {
        ensureIndex(jdbc)
    }

    companion object {
        const val FTS_TABLE = "chat_messages_fts"

        /** Roles whose messages are indexed, as stored in `chat_messages.role`. */
        const val INDEXED_ROLES = "('USER', 'ASSISTANT')"

        private const val TRIGGER_INSERT = "chat_messages_fts_ai"
        private const val TRIGGER_DELETE = "chat_messages_fts_ad"
        private const val TRIGGER_UPDATE = "chat_messages_fts_au"

        /**
         * Creates the index and its triggers when `chat_messages` exists and they do not, and fills a
         * newly created index with the messages already stored. Called by the migration (databases
         * that already have messages) and after the tables are created (fresh databases, where the
         * migration ran before `chat_messages` existed). Safe to call on every start.
         *
         * @return true when the index exists afterwards; false without `chat_messages` or without FTS5
         */
        fun ensureIndex(jdbc: Connection): Boolean {
            if (!tableExists(jdbc, "chat_messages")) return false
            val created = !tableExists(jdbc, FTS_TABLE)
            if (created && !createFtsTable(jdbc)) return false
            jdbc.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TRIGGER IF NOT EXISTS $TRIGGER_INSERT AFTER INSERT ON chat_messages
                    WHEN new.role IN $INDEXED_ROLES
                    BEGIN
                        INSERT INTO $FTS_TABLE(rowid, content) VALUES (new.rowid, new.content);
                    END
                    """.trimIndent()
                )
                st.execute(
                    """
                    CREATE TRIGGER IF NOT EXISTS $TRIGGER_DELETE AFTER DELETE ON chat_messages
                    WHEN old.role IN $INDEXED_ROLES
                    BEGIN
                        INSERT INTO $FTS_TABLE($FTS_TABLE, rowid, content) VALUES ('delete', old.rowid, old.content);
                    END
                    """.trimIndent()
                )
                st.execute(
                    """
                    CREATE TRIGGER IF NOT EXISTS $TRIGGER_UPDATE AFTER UPDATE OF content, role ON chat_messages
                    BEGIN
                        INSERT INTO $FTS_TABLE($FTS_TABLE, rowid, content)
                            SELECT 'delete', old.rowid, old.content WHERE old.role IN $INDEXED_ROLES;
                        INSERT INTO $FTS_TABLE(rowid, content)
                            SELECT new.rowid, new.content WHERE new.role IN $INDEXED_ROLES;
                    END
                    """.trimIndent()
                )
                if (created) {
                    // 'rebuild' would index every role, so the existing rows are copied with the filter.
                    st.executeUpdate(
                        "INSERT INTO $FTS_TABLE(rowid, content) " +
                            "SELECT rowid, content FROM chat_messages WHERE role IN $INDEXED_ROLES"
                    )
                    logger.info { "Session search index created over the stored messages" }
                }
            }
            return true
        }

        /**
         * Fills the index again from `chat_messages`. The index is keyed on the implicit rowid of
         * `chat_messages`, which VACUUM may renumber; after one, the old entries would point at
         * other messages and the delete triggers would remove the wrong words. Does nothing when
         * there is no index.
         */
        fun rebuildIndex(jdbc: Connection) {
            if (!tableExists(jdbc, FTS_TABLE)) return
            jdbc.createStatement().use { st ->
                // 'rebuild' would index every role, so the index is emptied and refilled with the filter.
                st.executeUpdate("INSERT INTO $FTS_TABLE($FTS_TABLE) VALUES ('delete-all')")
                st.executeUpdate(
                    "INSERT INTO $FTS_TABLE(rowid, content) " +
                        "SELECT rowid, content FROM chat_messages WHERE role IN $INDEXED_ROLES"
                )
            }
            logger.info { "Session search index rebuilt" }
        }

        /** False when this SQLite has no FTS5 module; any other failure propagates. */
        private fun createFtsTable(jdbc: Connection): Boolean {
            try {
                jdbc.createStatement().use { st ->
                    st.execute("CREATE VIRTUAL TABLE $FTS_TABLE USING fts5(content, content='chat_messages')")
                }
                return true
            } catch (e: SQLException) {
                if (e.message?.contains("no such module", ignoreCase = true) == true) {
                    logger.warn { "SQLite has no FTS5 module; session search will scan messages with LIKE" }
                    return false
                }
                throw e
            }
        }
    }
}
