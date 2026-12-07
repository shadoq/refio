package pl.jclab.refio.core.db.repositories

import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.SqlExpressionBuilder.notInSubQuery
import org.jetbrains.exposed.sql.transactions.transaction
import pl.jclab.refio.core.db.SnapshotGroup
import pl.jclab.refio.core.db.SnapshotGroupsTable
import pl.jclab.refio.core.db.SnapshotsTable
import pl.jclab.refio.core.logging.dualLogger

private val logger = dualLogger("SnapshotGroupRepository")

/**
 * Repository for [SnapshotGroupsTable]. A group aggregates the file snapshots
 * captured before a single tool execution.
 */
class SnapshotGroupRepository {

    /**
     * @param userMessageId User chat message whose turn takes this snapshot, or null when unknown
     *        (and for the backups a restore takes).
     */
    fun create(taskId: String, subtaskId: String?, userMessageId: String? = null): SnapshotGroup {
        return transaction {
            val id = SnapshotGroupsTable.insert {
                it[SnapshotGroupsTable.taskId] = taskId
                it[SnapshotGroupsTable.subtaskId] = subtaskId
                it[SnapshotGroupsTable.userMessageId] = userMessageId
            } get SnapshotGroupsTable.id

            logger.info {
                "Created snapshot group: id=$id, taskId=$taskId, subtaskId=$subtaskId, userMessageId=$userMessageId"
            }
            findById(id) ?: error("Failed to retrieve created snapshot group $id")
        }
    }

    fun findById(id: String): SnapshotGroup? = transaction {
        SnapshotGroupsTable.selectAll()
            .where { SnapshotGroupsTable.id eq id }
            .map(::toGroup)
            .singleOrNull()
    }

    fun findBySubtaskId(subtaskId: String): SnapshotGroup? = transaction {
        SnapshotGroupsTable.selectAll()
            .where { SnapshotGroupsTable.subtaskId eq subtaskId }
            .orderBy(SnapshotGroupsTable.createdAt to SortOrder.DESC)
            .limit(1)
            .map(::toGroup)
            .singleOrNull()
    }

    /** All groups of a task, oldest first. */
    fun findByTaskId(taskId: String): List<SnapshotGroup> = transaction {
        SnapshotGroupsTable.selectAll()
            .where { SnapshotGroupsTable.taskId eq taskId }
            .orderBy(SnapshotGroupsTable.createdAt to SortOrder.ASC)
            .map(::toGroup)
    }

    /** Deletes the given groups together with their snapshots. */
    fun deleteByIds(ids: Collection<String>): Int {
        if (ids.isEmpty()) return 0
        return transaction {
            SnapshotsTable.deleteWhere { SnapshotsTable.groupId inList ids }
            SnapshotGroupsTable.deleteWhere { SnapshotGroupsTable.id inList ids }
        }
    }

    /** Deletes the task's groups that no longer hold any snapshot (left over after pruning). */
    fun deleteEmptyByTaskId(taskId: String): Int = transaction {
        val withSnapshots = SnapshotsTable.select(SnapshotsTable.groupId)
            .where { SnapshotsTable.taskId eq taskId }
            .withDistinct()
        val deleted = SnapshotGroupsTable.deleteWhere {
            (SnapshotGroupsTable.taskId eq taskId) and (SnapshotGroupsTable.id notInSubQuery withSnapshots)
        }
        if (deleted > 0) {
            logger.info { "Deleted $deleted empty snapshot groups for task: taskId=$taskId" }
        }
        deleted
    }

    private fun toGroup(row: ResultRow) = SnapshotGroup(
        id = row[SnapshotGroupsTable.id],
        taskId = row[SnapshotGroupsTable.taskId],
        subtaskId = row[SnapshotGroupsTable.subtaskId],
        createdAt = row[SnapshotGroupsTable.createdAt],
        userMessageId = row[SnapshotGroupsTable.userMessageId]
    )
}
