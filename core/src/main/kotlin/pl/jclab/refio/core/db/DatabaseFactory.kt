package pl.jclab.refio.core.db

import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import org.jetbrains.exposed.sql.transactions.transaction
import pl.jclab.refio.core.db.migrations.MigrationRunner
import pl.jclab.refio.core.db.migrations.V8ConfigAndMcpUniqueness
import pl.jclab.refio.core.logging.dualLogger
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteConnection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private val logger = dualLogger("DatabaseFactory")

object DatabaseFactory {
    @Volatile
    private var initialized = false
    private val initLock = Object()
    private val writeLock = ReentrantLock()

    /** The database [init] opened, the one every `transaction {}` without a database uses. */
    @Volatile
    private var mainDatabase: Database? = null

    /** Same file as [mainDatabase], but each transaction starts with `BEGIN IMMEDIATE`; see [writeTransaction]. */
    @Volatile
    private var immediateDatabase: Database? = null

    fun isInitialized(): Boolean = initialized

    fun init(dbPath: String = "database.sqlite") {
        // Synchronized to prevent double initialization from concurrent callers
        synchronized(initLock) {
            if (initialized) {
                // Any later Database.connect (a test's own database) becomes Exposed's default;
                // a caller asking for the database again gets the one opened here back.
                mainDatabase?.let { main ->
                    if (TransactionManager.defaultDatabase !== main) TransactionManager.defaultDatabase = main
                }
                logger.info { "Database already initialized, skipping" }
                return
            }

            logger.info { "Initializing database at: $dbPath" }

            val jdbcUrl = "jdbc:sqlite:$dbPath"

            // Load and register SQLite JDBC driver explicitly for IntelliJ Plugin classloader
            try {
                val driver = org.sqlite.JDBC()
                DriverManager.registerDriver(driver)
                logger.info { "SQLite JDBC driver registered successfully" }
            } catch (e: Exception) {
                logger.error { "Failed to register SQLite driver: ${e.message}" }
                throw e
            }

            // Set WAL journal mode via direct JDBC (persistent, only needs to be set once per DB file).
            // Set busy_timeout first so startup waits instead of failing with SQLITE_BUSY when
            // another process (IDE + CLI) holds a write lock on the shared database.
            DriverManager.getConnection(jdbcUrl).use { connection ->
                connection.createStatement().use { statement ->
                    statement.execute("PRAGMA busy_timeout=10000")
                    statement.execute("PRAGMA journal_mode=WAL")
                    logger.info { "Database WAL mode enabled (persistent)" }
                }
            }

            val immediate = if (isFileDatabase(dbPath)) connect(jdbcUrl, immediateWrites = true) else null

            // synchronous, busy_timeout, foreign_keys are per-connection settings, so every
            // connection the pool opens gets them.
            val database = connect(jdbcUrl, immediateWrites = false)
            // Set by hand: Exposed makes the most recently connected database the default only until
            // someone has set one, and every `transaction {}` without a database must use this one.
            TransactionManager.defaultDatabase = database

            // Configure transaction retry behavior
            listOfNotNull(database, immediate).forEach { db ->
                TransactionManager.managerFor(db)?.apply {
                    defaultRepetitionAttempts = 5
                    defaultMinRepetitionDelay = 100
                    defaultMaxRepetitionDelay = 1000
                }
            }
            mainDatabase = database
            immediateDatabase = immediate

            // Migrations run BEFORE createMissingTablesAndColumns so they can rebuild
            // tables whose schema drifted from the current Exposed definitions
            // (e.g. V4 rewires snapshots/subtasks to use snapshot_groups).
            // Each migration is idempotent and guards against missing tables for fresh DBs.
            MigrationRunner.run(database)

            // A database in a file keeps each project's RAG index in its own file next to it.
            val ragDir = ragDirectoryFor(dbPath)
            RagDatabases.configure(ragDir, database)

            transaction(database) {
                // Create tables in dependency order.
                // Snapshot groups have no FK back to subtasks (subtaskId is a plain column),
                // so there's no cycle: Tasks -> SnapshotGroups -> Subtasks -> Snapshots.
                val ragTables = if (ragDir == null) RagDatabases.TABLES.toList() else emptyList()
                SchemaUtils.createMissingTablesAndColumns(
                    *(listOf(
                        TasksTable,
                        SnapshotGroupsTable,
                        SubtasksTable,
                        SnapshotsTable,
                        ChatMessagesTable,
                        ApiLogsTable,
                        MCPServersTable,
                        ConfigTable,
                        PromptsTable,
                    ) + ragTables + listOf(
                        ProjectAnalysisReportsTable,
                        // Multi-agent tables
                        AgentSessionsTable,
                        AgentInstancesTable,
                        AgentEventsTable,
                        TaskStateTable,
                    )).toTypedArray()
                )

                // Ensure partial unique indexes exist on fresh databases too (V8 runs before table creation).
                V8ConfigAndMcpUniqueness.ensureUniqueIndexes(connection.connection as java.sql.Connection)
                // The session search index too: on a fresh database V11 ran before chat_messages existed.
                pl.jclab.refio.core.db.migrations.V11SessionSearchIndex.ensureIndex(connection.connection as java.sql.Connection)

                logger.info { "All tables created successfully" }
            }

            if (ragDir != null) {
                RagStoreMigration.run(java.nio.file.Path.of(dbPath).toAbsolutePath().toString())
            }
            // Last, so the space of anything moved or deleted above is given back too.
            SqliteCompaction.compactIfMostlyFree(jdbcUrl) { jdbc ->
                pl.jclab.refio.core.db.migrations.V11SessionSearchIndex.rebuildIndex(jdbc)
            }

            // Set initialized AFTER everything is complete (tables + migrations)
            initialized = true

            logger.info { "Database initialization complete" }
        }
    }

    /**
     * An Exposed database on [jdbcUrl] that reuses its connections (see [SqliteConnectionPool]) and
     * sets the per-connection PRAGMAs on each new one. With [immediateWrites] the first transaction
     * on a borrowed connection begins with `BEGIN IMMEDIATE` instead of a deferred `BEGIN`; run its
     * transactions through [immediateTransaction].
     */
    internal fun connect(jdbcUrl: String, immediateWrites: Boolean): Database =
        Database.connect(connectionPool(jdbcUrl, immediateWrites))

    /**
     * Every connection to an in-memory or URI database may be a database of its own, so those are
     * not kept between transactions.
     */
    internal fun connectionPool(jdbcUrl: String, immediateWrites: Boolean = false): SqliteConnectionPool =
        SqliteConnectionPool(
            jdbcUrl = jdbcUrl,
            immediateWrites = immediateWrites,
            maxIdle = if (isFileDatabase(jdbcUrl.removePrefix("jdbc:sqlite:"))) SqliteConnectionPool.DEFAULT_MAX_IDLE else 0,
            setup = { connection ->
                connection.createStatement().use { stmt ->
                    stmt.execute("PRAGMA synchronous=NORMAL")
                    stmt.execute("PRAGMA busy_timeout=10000")
                    stmt.execute("PRAGMA foreign_keys=ON")
                }
            }
        )

    private fun isFileDatabase(dbPath: String) =
        dbPath.isNotBlank() && !dbPath.startsWith(":memory:") && !dbPath.startsWith("file:")

    /**
     * A transaction that writes, started with `BEGIN IMMEDIATE` so it takes SQLite's write lock
     * before its first statement.
     *
     * Several processes share the database (IDE, TUI, headless runs). A deferred transaction that
     * reads before it writes (an insert that first checks a row, an update that loads the row) holds
     * a read snapshot; when another process commits in between, SQLite in WAL mode refuses the
     * upgrade to a write at once with SQLITE_BUSY_SNAPSHOT, and `busy_timeout` cannot help because
     * waiting would not make the snapshot current. Exposed then retries the whole transaction. Taking
     * the lock at BEGIN makes the transaction wait on `busy_timeout` instead, and its reads see the
     * latest data.
     *
     * Only writers use it: an IMMEDIATE read would queue behind every writer of every process.
     * Inside an open transaction it joins that transaction, and it falls back to a plain
     * `transaction {}` when the default database is not the one [init] opened (tests connect their
     * own), so it never writes elsewhere than `transaction {}` would.
     */
    fun <T> writeTransaction(statement: Transaction.() -> T): T {
        val immediate = immediateDatabase
        val useImmediate = immediate != null &&
            TransactionManager.currentOrNull() == null &&
            TransactionManager.defaultDatabase.let { it != null && it === mainDatabase }
        return if (useImmediate) immediateTransaction(immediate!!, statement) else transaction(statement = statement)
    }

    /**
     * A transaction on [db] (opened by [connect] with `immediateWrites`) that holds the write lock
     * from its BEGIN. Exposed borrows a connection for each transaction and each retry, and
     * sqlite-jdbc issues the BEGIN when Exposed turns auto-commit off, so getting the connection is
     * what waits for the lock. The connection is then switched back to deferred: sqlite-jdbc begins
     * the next transaction right after COMMIT, and an IMMEDIATE one there could wait for another
     * process's writer, or fail, after our data was already committed.
     */
    internal fun <T> immediateTransaction(db: Database, statement: Transaction.() -> T): T =
        transaction(db) {
            (connection.connection as java.sql.Connection).unwrap(SQLiteConnection::class.java)
                .connectionConfig.transactionMode = SQLiteConfig.TransactionMode.DEFERRED
            statement()
        }

    /** `<folder of the database>/rag`, or null for an in-memory or URI database. */
    internal fun ragDirectoryFor(dbPath: String): java.nio.file.Path? {
        if (dbPath.isBlank() || dbPath.startsWith(":memory:") || dbPath.startsWith("file:")) return null
        return java.nio.file.Path.of(dbPath).toAbsolutePath().normalize().parent?.resolve("rag")
    }

    fun <T> dbQuery(block: () -> T): T = transaction {
        block()
    }

    /**
     * Serializes in-process SQLite writes and retries only transient SQLITE_BUSY/SQLITE_LOCKED
     * failures (never deterministic constraint errors).
     */
    fun <T> dbWriteQuery(db: Database? = null, maxAttempts: Int = 5, block: () -> T): T {
        return writeLock.withLock {
            var delayMs = 50L
            var lastError: Throwable? = null
            for (attempt in 1..maxAttempts.coerceAtLeast(1)) {
                try {
                    val attemptOnce: Transaction.() -> T = {
                        repetitionAttempts = 1
                        block()
                    }
                    return@withLock if (db == null) writeTransaction(attemptOnce) else transaction(db, attemptOnce)
                } catch (e: Throwable) {
                    lastError = e
                    if (attempt >= maxAttempts || !isSqliteBusyError(e)) {
                        throw e
                    }
                    logger.warn { "SQLite busy on write (attempt $attempt/$maxAttempts), retrying in ${delayMs}ms" }
                    Thread.sleep(delayMs)
                    delayMs = (delayMs * 2).coerceAtMost(1000L)
                }
            }
            throw lastError ?: IllegalStateException("dbWriteQuery failed without exception")
        }
    }

    internal fun isSqliteBusyError(error: Throwable): Boolean {
        return generateSequence(error) { it.cause }.any { cause ->
            val msg = cause.message.orEmpty()
            (cause is SQLException && (cause.errorCode == 5 || cause.errorCode == 6)) ||
                msg.contains("SQLITE_BUSY", ignoreCase = true) ||
                msg.contains("SQLITE_LOCKED", ignoreCase = true) ||
                msg.contains("database is locked", ignoreCase = true)
        }
    }

    internal fun isSqliteUniqueConstraintError(error: Throwable): Boolean {
        return generateSequence(error) { it.cause }.any { cause ->
            val msg = cause.message.orEmpty()
            msg.contains("SQLITE_CONSTRAINT_UNIQUE", ignoreCase = true) ||
                msg.contains("SQLITE_CONSTRAINT_PRIMARYKEY", ignoreCase = true) ||
                msg.contains("UNIQUE constraint failed", ignoreCase = true)
        }
    }

    /**
     * Coroutine-friendly variant for suspend callers (e.g. AgentEventBus.emit).
     * Runs the transaction on Dispatchers.IO so JDBC blocking never stalls the
     * caller's dispatcher (event emission happens on hot paths like StreamChunk).
     */
    suspend fun <T> suspendDbQuery(block: () -> T): T = suspendDbQuery(null, block)

    /**
     * Same as [suspendDbQuery] but pinned to [db].
     *
     * Without an explicit database Exposed resolves the *default* one at execution time, which is
     * wrong for work that is queued now and runs later on another dispatcher: by the time the
     * coroutine is scheduled, something else may have registered a different default. That is how a
     * queued agent event ended up inserting into a database with no `agent_events` table and was
     * silently lost. Callers that hand off work asynchronously should capture their database up
     * front and pass it here.
     */
    suspend fun <T> suspendDbQuery(db: Database?, block: () -> T): T =
        newSuspendedTransaction(Dispatchers.IO, db) {
            block()
        }
}
