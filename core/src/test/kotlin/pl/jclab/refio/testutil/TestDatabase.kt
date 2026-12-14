package pl.jclab.refio.testutil

import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import pl.jclab.refio.core.db.*
import pl.jclab.refio.core.db.migrations.V8ConfigAndMcpUniqueness
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

/**
 * Helper for setting up test databases.
 * Provides isolated database instances for each test.
 */
object TestDatabase {
    data class SharedInMemoryDb(
        val database: Database,
        val keepAlive: java.sql.Connection
    )

    /**
     * Create a temporary file-based database for testing.
     * Returns the database connection and file path.
     *
     * @param tempDir JUnit TempDir for automatic cleanup
     * @return Pair of Database and dbPath
     */
    fun createTemporary(tempDir: Path): Pair<Database, String> {
        val dbPath = tempDir.resolve("test-${System.nanoTime()}.db").toString()
        val database = initializeDatabase(dbPath)
        return database to dbPath
    }

    /**
     * Create an in-memory SQLite database for fast tests.
     * Note: In-memory databases are isolated per connection.
     */
    fun createInMemory(): Database {
        val jdbcUrl = "jdbc:sqlite::memory:"

        // Register driver
        try {
            val driver = org.sqlite.JDBC()
            DriverManager.registerDriver(driver)
        } catch (_: Exception) {
            // Driver may already be registered
        }

        val database = Database.connect(
            url = jdbcUrl,
            driver = "org.sqlite.JDBC"
        )

        // Create all tables
        transaction(database) {
            createTables()
        }

        return makeDefault(database)
    }

    /**
     * Create a shared in-memory SQLite database.
     * Keeps one connection open to preserve schema across transactions.
     */
    fun createSharedInMemory(): SharedInMemoryDb {
        val dbName = "refio-test-${System.nanoTime()}"
        val jdbcUrl = "jdbc:sqlite:file:$dbName?mode=memory&cache=shared"

        // Register driver
        try {
            val driver = org.sqlite.JDBC()
            DriverManager.registerDriver(driver)
        } catch (_: Exception) {
            // Driver may already be registered
        }

        val keepAlive = DriverManager.getConnection(jdbcUrl)
        val database = Database.connect(
            url = jdbcUrl,
            driver = "org.sqlite.JDBC"
        )

        transaction(database) {
            createTables()
        }

        return SharedInMemoryDb(makeDefault(database), keepAlive)
    }

    /**
     * Makes [database] the one every `transaction {}` without an explicit database uses. Exposed
     * picks the most recently connected database only until someone sets the default by hand, and
     * opening a RAG index does that (it pins the main database), so without this a later test would
     * keep writing into an earlier test's database.
     */
    private fun makeDefault(database: Database): Database {
        TransactionManager.defaultDatabase = database
        return database
    }

    /**
     * Initialize a file-based database with all tables.
     */
    private fun initializeDatabase(dbPath: String): Database {
        val jdbcUrl = "jdbc:sqlite:$dbPath"

        // Register driver
        try {
            val driver = org.sqlite.JDBC()
            DriverManager.registerDriver(driver)
        } catch (_: Exception) {
            // Driver may already be registered
        }

        // Configure PRAGMA settings
        DriverManager.getConnection(jdbcUrl).use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA journal_mode=WAL")
                statement.execute("PRAGMA synchronous=NORMAL")
                statement.execute("PRAGMA busy_timeout=10000")
                statement.execute("PRAGMA foreign_keys=ON")
            }
        }

        val database = Database.connect(
            url = jdbcUrl,
            driver = "org.sqlite.JDBC"
        )

        // Create all tables
        transaction(database) {
            createTables()
        }

        return makeDefault(database)
    }

    /**
     * Create all required tables for testing.
     */
    private fun createTables() {
        SchemaUtils.createMissingTablesAndColumns(
            TasksTable,
            SnapshotGroupsTable,
            SubtasksTable,
            SnapshotsTable,
            ChatMessagesTable,
            ApiLogsTable,
            MCPServersTable,
            ConfigTable,
            PromptsTable,
            IndexFilesTable,
            IndexChunksTable,
            EmbeddingsTable,
            IndexingProgressTable,
            DocumentationSourcesTable,
            ProjectAnalysisReportsTable,
            AgentSessionsTable,
            AgentInstancesTable,
            AgentEventsTable,
            TaskStateTable
        )
        val jdbc = TransactionManager.current().connection.connection as java.sql.Connection
        V8ConfigAndMcpUniqueness.ensureUniqueIndexes(jdbc)
    }

    /**
     * Clean up a file-based database.
     */
    fun cleanup(dbPath: String) {
        if (dbPath != ":memory:") {
            try {
                Files.deleteIfExists(Path.of(dbPath))
                // Also delete WAL and SHM files
                Files.deleteIfExists(Path.of("$dbPath-wal"))
                Files.deleteIfExists(Path.of("$dbPath-shm"))
            } catch (_: Exception) {
                // Ignore cleanup errors
            }
        }
    }

    /**
     * Clear all data from all tables (useful for test isolation).
     */
    fun clearAllData(database: Database) {
        transaction(database) {
            // Delete in reverse dependency order
            EmbeddingsTable.deleteAll()
            IndexChunksTable.deleteAll()
            IndexFilesTable.deleteAll()
            IndexingProgressTable.deleteAll()
            DocumentationSourcesTable.deleteAll()
            ProjectAnalysisReportsTable.deleteAll()
            PromptsTable.deleteAll()
            ConfigTable.deleteAll()
            MCPServersTable.deleteAll()
            ApiLogsTable.deleteAll()
            TaskStateTable.deleteAll()
            ChatMessagesTable.deleteAll()
            SnapshotsTable.deleteAll()
            SubtasksTable.deleteAll()
            SnapshotGroupsTable.deleteAll()
            TasksTable.deleteAll()
        }
    }
}
