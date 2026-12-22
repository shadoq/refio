package pl.jclab.refio.core.db

import pl.jclab.refio.core.logging.dualLogger
import java.sql.DriverManager

private val logger = dualLogger("SqliteCompaction")

/**
 * Gives a SQLite file's free pages back to the disk. SQLite keeps the pages of deleted rows inside
 * the file, so a database whose RAG index was cleared or rebuilt a few times stays at its largest
 * size for good. Run at start, before the app holds connections of its own.
 */
object SqliteCompaction {
    const val MIN_FREE_RATIO = 0.20
    const val MIN_FREE_BYTES = 32L * 1024 * 1024

    /** Short, so a database another process (IDE and CLI at once) is using is skipped, not waited on. */
    private const val BUSY_TIMEOUT_MS = 1000

    data class Result(val compacted: Boolean, val bytesBefore: Long, val bytesAfter: Long)

    /**
     * Runs VACUUM on [jdbcUrl] when at least [minFreeRatio] of the file and [minFreeBytes] are free
     * pages, then [afterVacuum] on the same connection (indexes keyed on rowids VACUUM may have
     * renumbered are rebuilt there). Never throws: a busy or unreadable database is left as it is.
     */
    fun compactIfMostlyFree(
        jdbcUrl: String,
        minFreeRatio: Double = MIN_FREE_RATIO,
        minFreeBytes: Long = MIN_FREE_BYTES,
        afterVacuum: (java.sql.Connection) -> Unit = {},
    ): Result = runCatching {
        DriverManager.getConnection(jdbcUrl).use { connection ->
            connection.createStatement().use { stmt ->
                stmt.execute("PRAGMA busy_timeout=$BUSY_TIMEOUT_MS")
                fun pragma(name: String): Long = stmt.executeQuery("PRAGMA $name").use { rs -> if (rs.next()) rs.getLong(1) else 0L }
                val pageSize = pragma("page_size")
                val pages = pragma("page_count")
                val free = pragma("freelist_count")
                val before = pages * pageSize
                val freeBytes = free * pageSize
                if (pages == 0L || freeBytes < minFreeBytes || free.toDouble() / pages < minFreeRatio) {
                    return@runCatching Result(false, before, before)
                }
                stmt.execute("VACUUM")
                afterVacuum(connection)
                // In WAL mode VACUUM writes the whole new file through the log; fold it back so the
                // -wal file does not keep the space VACUUM just freed.
                stmt.execute("PRAGMA wal_checkpoint(TRUNCATE)")
                val after = pragma("page_count") * pageSize
                logger.info { "[DB] Compacted $jdbcUrl: ${before / MB} MB -> ${after / MB} MB" }
                Result(true, before, after)
            }
        }
    }.getOrElse { e ->
        logger.warn { "[DB] Skipped compacting $jdbcUrl: ${e.message}" }
        Result(false, 0, 0)
    }

    private const val MB = 1024 * 1024
}
