package pl.jclab.refio.core.db

import pl.jclab.refio.core.logging.dualLogger
import java.sql.Connection
import java.sql.DriverManager

private val logger = dualLogger("RagStoreMigration")

/**
 * Moves RAG data a previous version kept in the main database into each project's own file (see
 * [RagDatabases]). Rows keep their ids, so the copy is the same index, not a new one to rebuild.
 *
 * Safe to stop at any point: rows are copied with INSERT OR IGNORE, a project counts as moved only
 * when every one of its rows is found in its file, and the old tables are dropped only after every
 * project has moved. A start that was cut short copies the rest the next time.
 */
object RagStoreMigration {

    data class Report(val projects: Int, val moved: Int, val oldTablesDropped: Boolean)

    /** Tables in copy order, each with the column that identifies a row and the project filter. */
    private data class Part(val table: String, val key: String, val filter: String)

    private val PARTS = listOf(
        Part("index_files", "id", "project_root = ?"),
        Part("index_chunks", "id", "file_id IN (SELECT id FROM old.index_files WHERE project_root = ?)"),
        Part(
            "embeddings", "id",
            "chunk_id IN (SELECT c.id FROM old.index_chunks c JOIN old.index_files f ON c.file_id = f.id WHERE f.project_root = ?)",
        ),
        Part("indexing_progress", "project_root", "project_root = ?"),
        Part("documentation_sources", "id", "project_root = ?"),
    )

    /** Children before parents, so the drop never trips a foreign key. */
    private val DROP_ORDER = listOf("embeddings", "index_chunks", "index_files", "indexing_progress", "documentation_sources")

    fun run(mainDbPath: String): Report {
        if (!RagDatabases.isEnabled()) return Report(0, 0, false)
        val mainUrl = "jdbc:sqlite:$mainDbPath"
        val oldTables = DriverManager.getConnection(mainUrl).use { tablesIn(it, "main") }
            .intersect(DROP_ORDER.toSet())
        if (oldTables.isEmpty()) return Report(0, 0, false)

        val roots = DriverManager.getConnection(mainUrl).use { connection ->
            listOf("index_files", "indexing_progress", "documentation_sources").filter { it in oldTables }.flatMap { table ->
                connection.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT DISTINCT project_root FROM $table").use { rs ->
                        buildList { while (rs.next()) add(rs.getString(1)) }
                    }
                }
            }.distinct()
        }

        var moved = 0
        for (root in roots) {
            val ok = runCatching { moveProject(root, mainDbPath, oldTables) }.getOrElse { e ->
                logger.warn(e) { "[RAG] Could not move the index of $root to its own file: ${e.message}" }
                false
            }
            if (ok) moved++
        }

        val dropped = moved == roots.size && runCatching {
            DriverManager.getConnection(mainUrl).use { connection ->
                connection.createStatement().use { stmt ->
                    stmt.execute("PRAGMA busy_timeout=10000")
                    connection.autoCommit = false
                    DROP_ORDER.forEach { stmt.execute("DROP TABLE IF EXISTS $it") }
                    connection.commit()
                }
            }
            true
        }.getOrElse { e ->
            logger.warn(e) { "[RAG] Moved the index but could not drop the old tables: ${e.message}" }
            false
        }
        logger.info { "[RAG] Moved the index of $moved/${roots.size} projects to their own files; old tables dropped: $dropped" }
        return Report(roots.size, moved, dropped)
    }

    private fun moveProject(projectRoot: String, mainDbPath: String, oldTables: Set<String>): Boolean {
        RagDatabases.forProject(projectRoot) // creates the file and its tables
        val file = RagDatabases.pathFor(projectRoot) ?: return false
        DriverManager.getConnection("jdbc:sqlite:$file").use { connection ->
            connection.createStatement().use { it.execute("PRAGMA busy_timeout=10000") }
            connection.prepareStatement("ATTACH DATABASE ? AS old").use { it.setString(1, mainDbPath); it.execute() }
            try {
                val parts = PARTS.filter { it.table in oldTables }
                connection.autoCommit = false
                for (part in parts) {
                    val columns = columnsOf(connection, "main", part.table).intersect(columnsOf(connection, "old", part.table).toSet())
                        .joinToString(", ")
                    connection.prepareStatement(
                        "INSERT OR IGNORE INTO main.${part.table} ($columns) SELECT $columns FROM old.${part.table} WHERE ${part.filter}",
                    ).use { it.setString(1, projectRoot); it.executeUpdate() }
                }
                connection.commit()
                connection.autoCommit = true
                val missing = parts.sumOf { part ->
                    connection.prepareStatement(
                        "SELECT COUNT(*) FROM old.${part.table} WHERE ${part.filter} " +
                            "AND ${part.key} NOT IN (SELECT ${part.key} FROM main.${part.table})",
                    ).use { stmt -> stmt.setString(1, projectRoot); stmt.executeQuery().use { rs -> rs.next(); rs.getLong(1) } }
                }
                if (missing > 0) {
                    logger.warn { "[RAG] $missing rows of $projectRoot are not in $file after the copy; keeping the old tables" }
                    return false
                }
                return true
            } finally {
                if (!connection.autoCommit) runCatching { connection.rollback() }
                connection.autoCommit = true
                connection.createStatement().use { it.execute("DETACH DATABASE old") }
            }
        }
    }

    private fun tablesIn(connection: Connection, schema: String): Set<String> =
        connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT name FROM $schema.sqlite_master WHERE type = 'table'").use { rs ->
                buildSet { while (rs.next()) add(rs.getString(1)) }
            }
        }

    private fun columnsOf(connection: Connection, schema: String, table: String): List<String> =
        connection.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA $schema.table_info($table)").use { rs ->
                buildList { while (rs.next()) add(rs.getString("name")) }
            }
        }
}
