package pl.jclab.refio.core.db

import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.sqlite.SQLiteConnection
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A transaction must not pay for opening the database file again, and must get a clean connection. */
class SqliteConnectionPoolTest {

    @TempDir
    lateinit var dir: Path

    private lateinit var url: String
    private val pools = mutableListOf<SqliteConnectionPool>()
    private val databases = mutableListOf<Database>()
    private var setups = 0
    private var previousDefault: Database? = null

    @BeforeEach
    fun setUp() {
        previousDefault = TransactionManager.defaultDatabase
        url = "jdbc:sqlite:${dir.resolve("pool.sqlite")}"
        DriverManager.getConnection(url).use { c ->
            c.createStatement().use {
                it.execute("PRAGMA journal_mode=WAL")
                it.execute("CREATE TABLE messages (id INTEGER PRIMARY KEY, body TEXT)")
            }
        }
    }

    @AfterEach
    fun tearDown() {
        databases.forEach { TransactionManager.closeAndUnregister(it) }
        TransactionManager.defaultDatabase = previousDefault
        pools.forEach { it.close() }
    }

    private fun pool(maxIdle: Int = SqliteConnectionPool.DEFAULT_MAX_IDLE) =
        SqliteConnectionPool(url, maxIdle = maxIdle, setup = { setups++ }).also { pools += it }

    /** The factory's own pool, kept so that it can be closed: Windows does not delete an open database file. */
    private fun connect(immediateWrites: Boolean): Database {
        val pool = DatabaseFactory.connectionPool(url, immediateWrites).also { pools += it }
        return Database.connect(pool).also { databases += it }
    }

    private fun Connection.physical(): SQLiteConnection = unwrap(SQLiteConnection::class.java)

    private fun Connection.count(): Int =
        createStatement().use { s -> s.executeQuery("SELECT count(*) FROM messages").use { it.next(); it.getInt(1) } }

    private fun physicalOfTransaction(db: Database): SQLiteConnection = transaction(db) {
        exec("SELECT count(*) FROM messages") { it.next() }
        (connection.connection as Connection).physical()
    }

    @Test
    fun `transactions one after another share a connection that is set up once`() {
        val db = Database.connect(pool()).also { databases += it }

        val first = physicalOfTransaction(db)
        val second = physicalOfTransaction(db)

        assertSame(first, second)
        assertEquals(1, setups)
    }

    @Test
    fun `the databases the factory opens reuse their connections`() {
        listOf(false, true).forEach { immediateWrites ->
            val db = connect(immediateWrites)

            assertSame(physicalOfTransaction(db), physicalOfTransaction(db), "immediateWrites=$immediateWrites")
        }
    }

    @Test
    fun `connections borrowed at the same time are different ones`() {
        val pool = pool()

        val first = pool.getConnection()
        val second = pool.getConnection()

        assertNotSame(first.physical(), second.physical())
        first.close()
        second.close()
    }

    @Test
    fun `what a borrower left uncommitted is gone for the next one`() {
        val pool = pool()
        val first = pool.getConnection()
        val physical = first.physical()
        first.autoCommit = false
        first.createStatement().use { it.execute("INSERT INTO messages (body) VALUES ('uncommitted')") }
        first.close()

        val second = pool.getConnection()

        assertTrue(first.isClosed)
        assertSame(physical, second.physical())
        assertTrue(second.autoCommit)
        assertEquals(0, second.count())
        second.close()
    }

    @Test
    fun `a connection closed underneath the pool is replaced`() {
        val pool = pool()
        val first = pool.getConnection()
        val physical = first.physical()
        first.close()
        physical.close()

        val second = pool.getConnection()

        assertNotSame(physical, second.physical())
        assertEquals(2, setups)
        second.close()
    }

    @Test
    fun `only maxIdle connections are kept and closing the pool closes them`() {
        val pool = pool(maxIdle = 1)
        val first = pool.getConnection()
        val second = pool.getConnection()
        val kept = first.physical()
        val extra = second.physical()

        first.close()
        second.close()

        assertFalse(kept.isClosed)
        assertTrue(extra.isClosed)

        pool.close()

        assertTrue(kept.isClosed)
    }

    @Test
    fun `concurrent write transactions all commit`() {
        val db = connect(immediateWrites = true)
        val failures = ConcurrentLinkedQueue<Throwable>()

        val writers = (1..8).map { writer ->
            thread {
                runCatching {
                    repeat(10) { i ->
                        DatabaseFactory.immediateTransaction(db) {
                            exec("INSERT INTO messages (body) VALUES ('$writer-$i')")
                        }
                    }
                }.onFailure { failures.add(it) }
            }
        }
        writers.forEach { it.join(30_000) }

        assertEquals(emptyList(), failures.toList())
        DriverManager.getConnection(url).use { assertEquals(80, it.count()) }
    }
}
