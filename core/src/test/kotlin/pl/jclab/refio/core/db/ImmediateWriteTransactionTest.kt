package pl.jclab.refio.core.db

import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The IDE, the TUI and headless runs write to one SQLite file in WAL mode. A transaction that reads
 * and then writes must not fail when another process commits in between: it has to wait on the
 * busy timeout instead (SQLITE_BUSY_SNAPSHOT is not retried by SQLite itself).
 */
class ImmediateWriteTransactionTest {

    @TempDir
    lateinit var dir: Path

    private lateinit var url: String
    private val opened = mutableListOf<Database>()
    private val pools = mutableListOf<SqliteConnectionPool>()

    @BeforeEach
    fun setUp() {
        url = "jdbc:sqlite:${dir.resolve("shared.sqlite")}"
        raw().use { c ->
            c.createStatement().use {
                it.execute("PRAGMA journal_mode=WAL")
                it.execute("CREATE TABLE messages (id INTEGER PRIMARY KEY, body TEXT)")
                it.execute("INSERT INTO messages (body) VALUES ('first')")
            }
        }
    }

    @AfterEach
    fun tearDown() {
        opened.forEach { TransactionManager.closeAndUnregister(it) }
        pools.forEach { it.close() }
    }

    /** The factory's own pool, kept so that it can be closed: Windows does not delete an open database file. */
    private fun connect(immediateWrites: Boolean): Database {
        val pool = DatabaseFactory.connectionPool(url, immediateWrites).also { pools += it }
        return Database.connect(pool).also { opened += it }
    }

    private fun raw(): Connection = DriverManager.getConnection(url).apply {
        createStatement().use { it.execute("PRAGMA busy_timeout=10000") }
    }

    private fun count(c: Connection): Int =
        c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM messages").use { it.next(); it.getInt(1) } }

    /** Another process's write, started while the transaction under test is open. */
    private fun otherProcessWrites(started: CountDownLatch): Pair<Thread, () -> Throwable?> {
        var error: Throwable? = null
        val writer = thread {
            try {
                raw().use { c ->
                    started.countDown()
                    c.createStatement().use { it.execute("INSERT INTO messages (body) VALUES ('other process')") }
                }
            } catch (e: Throwable) {
                error = e
            }
        }
        return writer to { error }
    }

    @Test
    fun `a deferred transaction that read first fails when another process commits before its write`() {
        // The problem itself, so the next test shows what the change removes.
        raw().use { a ->
            a.autoCommit = false
            count(a)
            raw().use { b -> b.createStatement().use { it.execute("INSERT INTO messages (body) VALUES ('other process')") } }

            val error = try {
                a.createStatement().use { it.execute("INSERT INTO messages (body) VALUES ('mine')") }
                null
            } catch (e: SQLException) {
                e
            }
            a.rollback()

            assertTrue(error != null && DatabaseFactory.isSqliteBusyError(error), "expected SQLITE_BUSY_SNAPSHOT, got $error")
        }
    }

    @Test
    fun `an immediate write transaction that read first waits for the other writer instead of failing`() {
        val db = connect(immediateWrites = true)
        val started = CountDownLatch(1)
        lateinit var writer: Thread
        lateinit var writerError: () -> Throwable?

        DatabaseFactory.immediateTransaction(db) {
            repetitionAttempts = 1 // a retry would hide the failure this test is about
            val before = exec("SELECT count(*) FROM messages") { rs -> rs.next(); rs.getInt(1) }
            assertEquals(1, before)

            val (t, err) = otherProcessWrites(started)
            writer = t
            writerError = err
            assertTrue(started.await(5, TimeUnit.SECONDS))
            Thread.sleep(300) // the other writer is now blocked on our lock, not committed

            exec("INSERT INTO messages (body) VALUES ('mine')")
        }
        writer.join(15_000)

        assertNull(writerError(), "the other writer must wait on busy_timeout and then succeed")
        raw().use { assertEquals(3, count(it)) }
    }

    @Test
    fun `a plain connection still begins deferred so reads do not queue behind writers`() {
        val db = connect(immediateWrites = false)
        raw().use { holder ->
            holder.autoCommit = false
            holder.createStatement().use { it.execute("INSERT INTO messages (body) VALUES ('held')") }

            val read = try {
                transaction(db) {
                    repetitionAttempts = 1
                    exec("SELECT count(*) FROM messages") { rs -> rs.next(); rs.getInt(1) }
                }
            } catch (e: Exception) {
                fail("a read must not wait for the write lock: $e")
            }

            assertEquals(1, read)
            holder.rollback()
        }
    }
}
