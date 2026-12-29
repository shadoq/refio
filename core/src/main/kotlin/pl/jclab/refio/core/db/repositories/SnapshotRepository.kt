package pl.jclab.refio.core.db.repositories

import pl.jclab.refio.core.db.*
import pl.jclab.refio.core.logging.dualLogger
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.statements.api.ExposedBlob
import org.jetbrains.exposed.sql.transactions.transaction
import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

private val logger = dualLogger("SnapshotRepository")

/**
 * Repository for Snapshot database operations
 * Manages file content snapshots with zlib compression for rollback capability
 */
class SnapshotRepository {

    /**
     * Create a new snapshot with compression
     */
    fun create(
        taskId: String,
        groupId: String,
        filePath: String,
        content: String,
        contentHash: String
    ): Snapshot {
        return transaction {
            val originalSize = content.toByteArray(Charsets.UTF_8).size.toLong()
            val compressed = compress(content)
            val compressionRatio = originalSize.toDouble() / compressed.size

            val inserted = SnapshotsTable.insert {
                it[SnapshotsTable.taskId] = taskId
                it[SnapshotsTable.groupId] = groupId
                it[SnapshotsTable.filePath] = filePath
                it[SnapshotsTable.contentHash] = contentHash
                it[contentCompressed] = ExposedBlob(compressed)
                it[SnapshotsTable.originalSize] = originalSize
                it[SnapshotsTable.compressionRatio] = compressionRatio
            }
            val snapshotId = inserted[SnapshotsTable.id]

            logger.info {
                "Created snapshot: id=$snapshotId, file=$filePath, " +
                "originalSize=$originalSize, compressedSize=${compressed.size}, ratio=$compressionRatio"
            }

            // Built from what was written: reading the row back would load the blob again.
            Snapshot(
                id = snapshotId,
                taskId = taskId,
                groupId = groupId,
                filePath = filePath,
                contentHash = contentHash,
                contentCompressed = compressed,
                originalSize = originalSize,
                compressionRatio = compressionRatio,
                createdAt = inserted[SnapshotsTable.createdAt],
                absent = false
            )
        }
    }

    /**
     * Record that [filePath] did not exist before the write: restoring this snapshot deletes the file.
     */
    fun createAbsent(taskId: String, groupId: String, filePath: String): Snapshot {
        return transaction {
            val snapshotId = SnapshotsTable.insert {
                it[SnapshotsTable.taskId] = taskId
                it[SnapshotsTable.groupId] = groupId
                it[SnapshotsTable.filePath] = filePath
                it[contentHash] = ""
                it[contentCompressed] = ExposedBlob(ByteArray(0))
                it[originalSize] = 0L
                it[absent] = true
            } get SnapshotsTable.id

            logger.info { "Created absent-file snapshot: id=$snapshotId, file=$filePath" }
            findById(snapshotId) ?: throw IllegalStateException("Failed to retrieve created snapshot")
        }
    }

    /**
     * Find snapshot by ID
     */
    fun findById(id: String): Snapshot? {
        return transaction {
            SnapshotsTable.selectAll()
                .where { SnapshotsTable.id eq id }
                .map { rowToSnapshot(it) }
                .singleOrNull()
        }
    }

    /**
     * Find all snapshots for a task
     */
    fun findByTaskId(taskId: String): List<Snapshot> {
        return transaction {
            SnapshotsTable.selectAll()
                .where { SnapshotsTable.taskId eq taskId }
                .orderBy(SnapshotsTable.createdAt to SortOrder.DESC)
                .map { rowToSnapshot(it) }
        }
    }

    /** A task's snapshots, newest first, without their content. */
    fun listByTaskId(taskId: String): List<SnapshotSummary> {
        return transaction {
            SnapshotsTable
                .select(
                    SnapshotsTable.id,
                    SnapshotsTable.groupId,
                    SnapshotsTable.filePath,
                    SnapshotsTable.contentHash,
                    SnapshotsTable.createdAt
                )
                .where { SnapshotsTable.taskId eq taskId }
                .orderBy(SnapshotsTable.createdAt to SortOrder.DESC)
                .map {
                    SnapshotSummary(
                        id = it[SnapshotsTable.id],
                        groupId = it[SnapshotsTable.groupId],
                        filePath = it[SnapshotsTable.filePath],
                        contentHash = it[SnapshotsTable.contentHash],
                        createdAt = it[SnapshotsTable.createdAt]
                    )
                }
        }
    }

    /**
     * Find snapshots belonging to a snapshot group (one group per tool execution).
     */
    fun findByGroupId(groupId: String): List<Snapshot> {
        return transaction {
            SnapshotsTable.selectAll()
                .where { SnapshotsTable.groupId eq groupId }
                .orderBy(SnapshotsTable.createdAt to SortOrder.DESC)
                .map { rowToSnapshot(it) }
        }
    }

    /**
     * Find snapshots by file path
     */
    fun findByFilePath(taskId: String, filePath: String): List<Snapshot> {
        return transaction {
            SnapshotsTable.selectAll()
                .where { (SnapshotsTable.taskId eq taskId) and (SnapshotsTable.filePath eq filePath) }
                .orderBy(SnapshotsTable.createdAt to SortOrder.DESC)
                .map { rowToSnapshot(it) }
        }
    }

    /**
     * Find snapshot by file path and content hash
     */
    fun findByFilePathAndHash(taskId: String, filePath: String, contentHash: String): Snapshot? {
        return transaction {
            SnapshotsTable.selectAll()
                .where {
                    (SnapshotsTable.taskId eq taskId) and
                    (SnapshotsTable.filePath eq filePath) and
                    (SnapshotsTable.contentHash eq contentHash)
                }
                .orderBy(SnapshotsTable.createdAt to SortOrder.DESC)
                .limit(1)
                .map { rowToSnapshot(it) }
                .singleOrNull()
        }
    }

    /**
     * Decompress snapshot content. A file that did not exist before the write reads as empty.
     */
    fun decompressContent(snapshot: Snapshot): String {
        if (snapshot.absent) {
            return ""
        }
        return decompress(snapshot.contentCompressed)
    }

    /**
     * Delete snapshot by ID
     */
    fun delete(id: String): Boolean {
        return transaction {
            val deleted = SnapshotsTable.deleteWhere { SnapshotsTable.id eq id }
            deleted > 0
        }
    }

    /**
     * Delete all snapshots for a task
     */
    fun deleteByTaskId(taskId: String): Int {
        return transaction {
            val deleted = SnapshotsTable.deleteWhere { SnapshotsTable.taskId eq taskId }
            logger.info { "Deleted $deleted snapshots for task: taskId=$taskId" }
            deleted
        }
    }

    /**
     * Deletes every snapshot of the tasks whose newest one was taken before [cutoffMs]. Nothing is
     * deleted from a task still in use, however old. The groups stay: a group without snapshots is
     * what tells a later rewind that it cannot restore everything.
     *
     * @return Number of snapshots deleted
     */
    fun deleteOfTasksIdleSince(cutoffMs: Long): Int {
        val newest = SnapshotsTable.createdAt.max()
        val idle = transaction {
            SnapshotsTable.select(SnapshotsTable.taskId)
                .groupBy(SnapshotsTable.taskId)
                .having { newest less cutoffMs }
                .map { it[SnapshotsTable.taskId] }
        }
        // One short transaction per task: the IDE and the CLI share this database.
        return idle.sumOf { taskId ->
            transaction {
                SnapshotsTable.deleteWhere { (SnapshotsTable.taskId eq taskId) and (createdAt less cutoffMs) }
            }
        }
    }

    /**
     * Count snapshots for a task
     */
    fun countByTaskId(taskId: String): Long {
        return transaction {
            SnapshotsTable.selectAll()
                .where { SnapshotsTable.taskId eq taskId }
                .count()
        }
    }

    /**
     * Compress string content using zlib
     */
    private fun compress(content: String): ByteArray {
        val input = content.toByteArray(Charsets.UTF_8)
        val deflater = Deflater()
        try {
            deflater.setInput(input)
            deflater.finish()

            val outputStream = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                outputStream.write(buffer, 0, count)
            }
            return outputStream.toByteArray()
        } finally {
            deflater.end()
        }
    }

    /**
     * Decompress zlib content to string
     */
    private fun decompress(compressed: ByteArray): String {
        val inflater = Inflater()
        try {
            inflater.setInput(compressed)

            val outputStream = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) {
                    if (inflater.needsDictionary()) {
                        throw DataFormatException("Snapshot payload requires an unsupported zlib dictionary")
                    }
                    if (inflater.needsInput()) {
                        throw DataFormatException("Truncated or corrupted snapshot zlib payload (${compressed.size} bytes)")
                    }
                }
                outputStream.write(buffer, 0, count)
            }
            return outputStream.toByteArray().toString(Charsets.UTF_8)
        } finally {
            inflater.end()
        }
    }

    /**
     * Map database row to Snapshot data class
     */
    private fun rowToSnapshot(row: ResultRow): Snapshot {
        return Snapshot(
            id = row[SnapshotsTable.id],
            taskId = row[SnapshotsTable.taskId],
            groupId = row[SnapshotsTable.groupId],
            filePath = row[SnapshotsTable.filePath],
            contentHash = row[SnapshotsTable.contentHash],
            contentCompressed = row[SnapshotsTable.contentCompressed].bytes,
            originalSize = row[SnapshotsTable.originalSize],
            compressionRatio = row[SnapshotsTable.compressionRatio],
            createdAt = row[SnapshotsTable.createdAt],
            absent = row[SnapshotsTable.absent]
        )
    }
}
