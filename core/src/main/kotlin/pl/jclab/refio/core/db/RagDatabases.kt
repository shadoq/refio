package pl.jclab.refio.core.db

import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import pl.jclab.refio.core.logging.dualLogger
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.sql.DriverManager
import java.util.concurrent.ConcurrentHashMap

private val logger = dualLogger("RagDatabases")

/**
 * The RAG index of each project lives in its own SQLite file, `<data dir>/rag/<name>-<hash>.sqlite`,
 * next to the main database rather than inside it. An index is rebuilt often and can be large, so
 * in the shared database it left hundreds of megabytes of free pages behind and mixed every
 * project's index into one file.
 *
 * Without a configured directory (an in-memory database, tests) [forProject] returns null, and a
 * `transaction(null)` runs against the default database as before.
 */
object RagDatabases {

    /** Tables kept in a project's RAG file, in dependency order. */
    val TABLES: Array<Table> = arrayOf(
        IndexFilesTable,
        IndexChunksTable,
        EmbeddingsTable,
        IndexingProgressTable,
        DocumentationSourcesTable,
    )

    @Volatile
    private var directory: Path? = null

    @Volatile
    private var mainDatabase: Database? = null

    private val open = ConcurrentHashMap<String, Database>()

    /** Called once the main database is open; [dir] null keeps the RAG tables in the main database. */
    fun configure(dir: Path?, main: Database?) {
        directory = dir?.toAbsolutePath()?.normalize()
        mainDatabase = main
        open.clear()
    }

    fun isEnabled(): Boolean = directory != null

    /** The database holding [projectRoot]'s index, opened on first use; null when not configured. */
    fun forProject(projectRoot: String): Database? {
        val dir = directory ?: return null
        val key = normalize(projectRoot)
        return open.computeIfAbsent(key) { openFile(dir.resolve(fileName(key))) }
    }

    /** Where [projectRoot]'s index is kept, or null when RAG data stays in the main database. */
    fun pathFor(projectRoot: String): Path? = directory?.resolve(fileName(normalize(projectRoot)))

    /**
     * File name for a project: its folder name, readable in a file listing, and a hash of the whole
     * path, so two projects with the same folder name never share an index.
     */
    fun fileName(projectRoot: String): String {
        val path = normalize(projectRoot)
        val name = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_").take(MAX_NAME).ifEmpty { "project" }
        val hash = MessageDigest.getInstance("SHA-256").digest(path.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(HASH_CHARS)
        return "$name-$hash.sqlite"
    }

    /**
     * One key per project however its path is written: the real path when the folder exists (on
     * Windows that also settles the letter case, so the IDE's `D:\Work` and the CLI's `d:\work`
     * share one index), the normalized absolute path otherwise.
     */
    internal fun normalize(projectRoot: String): String = keys.computeIfAbsent(projectRoot) {
        runCatching {
            val path = Path.of(projectRoot)
            runCatching { path.toRealPath() }.getOrElse { path.toAbsolutePath().normalize() }.toString()
        }.getOrDefault(projectRoot)
    }

    private val keys = ConcurrentHashMap<String, String>()

    private fun openFile(file: Path): Database {
        Files.createDirectories(file.parent)
        val jdbcUrl = "jdbc:sqlite:$file"
        SqliteCompaction.compactIfMostlyFree(jdbcUrl)
        DriverManager.getConnection(jdbcUrl).use { connection ->
            connection.createStatement().use { stmt ->
                stmt.execute("PRAGMA busy_timeout=10000")
                stmt.execute("PRAGMA journal_mode=WAL")
            }
        }
        val previousDefault = TransactionManager.defaultDatabase
        val database = Database.connect(
            url = jdbcUrl,
            driver = "org.sqlite.JDBC",
            setupConnection = { connection ->
                connection.createStatement().use { stmt ->
                    stmt.execute("PRAGMA synchronous=NORMAL")
                    stmt.execute("PRAGMA busy_timeout=10000")
                    stmt.execute("PRAGMA foreign_keys=ON")
                }
            },
        )
        // Exposed makes the most recently connected database the default one. Every `transaction {}`
        // that names no database (sessions, config, logs) would then write into this RAG file.
        TransactionManager.defaultDatabase = mainDatabase ?: previousDefault
        transaction(database) {
            SchemaUtils.createMissingTablesAndColumns(*TABLES)
        }
        logger.info { "[RAG] Opened index database $file" }
        return database
    }

    private const val MAX_NAME = 40
    private const val HASH_CHARS = 12
}
