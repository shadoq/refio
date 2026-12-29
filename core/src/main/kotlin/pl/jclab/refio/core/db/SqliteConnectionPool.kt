package pl.jclab.refio.core.db

import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteConnection
import java.io.PrintWriter
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.sql.SQLFeatureNotSupportedException
import java.util.logging.Logger
import javax.sql.DataSource

/**
 * Keeps up to [maxIdle] open connections to one SQLite database, so a transaction does not open the
 * file, run the PRAGMAs and parse the schema again. [setup] runs once per physical connection.
 *
 * It never blocks and never limits how many connections are open at a time: when none is idle a new
 * one is opened, so a nested or concurrent transaction cannot wait for itself. Closing a borrowed
 * connection returns it here; one that cannot be brought back to a clean state is closed for good.
 *
 * With [immediateWrites] the transaction a borrower starts takes SQLite's write lock at its BEGIN.
 */
internal class SqliteConnectionPool(
    private val jdbcUrl: String,
    private val immediateWrites: Boolean = false,
    private val maxIdle: Int = DEFAULT_MAX_IDLE,
    private val setup: (Connection) -> Unit = {}
) : DataSource, AutoCloseable {

    private val idle = ArrayDeque<Connection>()
    private var closed = false

    override fun getConnection(): Connection {
        val physical = takeIdle() ?: open()
        // Read by sqlite-jdbc when auto-commit is turned off, which is where it issues the BEGIN.
        if (immediateWrites) setTransactionMode(physical, SQLiteConfig.TransactionMode.IMMEDIATE)
        return Lease(physical)
    }

    override fun getConnection(username: String?, password: String?): Connection = getConnection()

    /** Closes the idle connections; a borrowed one is closed when it is returned. */
    override fun close() {
        val drained = synchronized(idle) {
            closed = true
            idle.toList().also { idle.clear() }
        }
        drained.forEach(::discard)
    }

    private fun takeIdle(): Connection? {
        while (true) {
            val candidate = synchronized(idle) { idle.removeLastOrNull() } ?: return null
            if (!candidate.isClosed) return candidate
        }
    }

    private fun open(): Connection {
        val connection = DriverManager.getConnection(jdbcUrl)
        try {
            setup(connection)
        } catch (e: Throwable) {
            discard(connection)
            throw e
        }
        return connection
    }

    private fun release(physical: Connection) {
        try {
            if (physical.isClosed) return
            // Deferred first: a rollback begins the next transaction, which must not wait for a lock.
            setTransactionMode(physical, SQLiteConfig.TransactionMode.DEFERRED)
            if (!physical.autoCommit) {
                physical.rollback()
                physical.autoCommit = true
            }
        } catch (e: SQLException) {
            discard(physical)
            return
        }
        val kept = synchronized(idle) {
            val keep = !closed && idle.size < maxIdle
            if (keep) idle.addLast(physical)
            keep
        }
        if (!kept) discard(physical)
    }

    private fun setTransactionMode(connection: Connection, mode: SQLiteConfig.TransactionMode) {
        connection.unwrap(SQLiteConnection::class.java).connectionConfig.transactionMode = mode
    }

    private fun discard(connection: Connection) {
        runCatching { connection.close() }
    }

    /** One borrowing of a physical connection. */
    private inner class Lease(private val physical: Connection) : Connection by physical {
        private var returned = false

        override fun close() {
            if (returned) return
            returned = true
            release(physical)
        }

        override fun isClosed(): Boolean = returned || physical.isClosed
    }

    override fun getLogWriter(): PrintWriter? = null

    override fun setLogWriter(out: PrintWriter?) = Unit

    override fun setLoginTimeout(seconds: Int) = Unit

    override fun getLoginTimeout(): Int = 0

    override fun getParentLogger(): Logger = throw SQLFeatureNotSupportedException()

    override fun <T> unwrap(iface: Class<T>): T = throw SQLException("Not a wrapper for ${iface.name}")

    override fun isWrapperFor(iface: Class<*>?): Boolean = false

    companion object {
        /** Enough for a writer, a reader and two parallel tool calls; more are opened on demand. */
        const val DEFAULT_MAX_IDLE = 4
    }
}
