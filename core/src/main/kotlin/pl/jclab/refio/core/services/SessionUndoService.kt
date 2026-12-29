package pl.jclab.refio.core.services

import pl.jclab.refio.core.db.ChatMessage
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.Snapshot
import pl.jclab.refio.core.db.SnapshotGroup
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.db.repositories.SnapshotGroupRepository
import pl.jclab.refio.core.db.repositories.SnapshotRepository
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.session.isUserRequest

private val logger = dualLogger("SessionUndoService")

/**
 * Undo for a task, turn by turn. A turn is one message the user wrote to the main agent plus
 * everything the agent did in answer. Every file write by a tool leaves a snapshot group tagged with
 * that message (older groups without the tag are assigned to the turn whose user message precedes
 * them in time), so the files can be put back the way they were before any turn.
 *
 * Only writes by tools are covered: a change made by a terminal command leaves no snapshot.
 *
 * @param snapshotService Null without a project root; then nothing can be restored, but the turn
 *        data of a rewound conversation is still removed.
 */
class SessionUndoService(
    private val snapshotService: SnapshotService?,
    private val snapshotRepository: SnapshotRepository,
    private val snapshotGroupRepository: SnapshotGroupRepository,
    private val chatMessageRepository: ChatMessageRepository,
    private val subtaskRepository: SubtaskRepository,
) {

    /** The user's turns in order, each with the files its writes changed. */
    fun timeline(taskId: String): List<UndoTurn> {
        val history = loadHistory(taskId)
        val groups = ownedGroups(taskId, history)
        return history.userTurns.map { (position, message) ->
            val seen = LinkedHashMap<String, FileChangeKind>()
            groups.filter { it.ownerPosition == position }.forEach { owned ->
                owned.snapshots.forEach { snapshot ->
                    seen.putIfAbsent(
                        snapshot.filePath,
                        if (snapshot.absent) FileChangeKind.CREATED else FileChangeKind.EDITED
                    )
                }
            }
            UndoTurn(
                userMessageId = message.id,
                preview = preview(message.content),
                createdAt = message.createdAt,
                files = seen.map { (path, kind) -> TurnFileChange(path, kind) },
                incomplete = groups.any { it.ownerPosition == position && it.snapshots.isEmpty() },
            )
        }
    }

    /**
     * What each turn did to the files, and what the whole session did. Only the state before a write
     * is stored, so a turn's "after" is the state before the next turn that wrote the same file, or the
     * file on disk now when no later turn did. A change made in between by the user or a terminal
     * command therefore shows as part of the turn; so does a file deleted outside the tools.
     *
     * The session compares every file before its first write with the file now; a file that ended
     * the way it started is left out.
     */
    fun changes(taskId: String): SessionChanges {
        val service = snapshotService
            ?: throw IllegalStateException("Showing changes requires project context")
        val history = loadHistory(taskId)
        val groups = ownedGroups(taskId, history)
        // Per file: the earliest snapshot of each turn that wrote it, in turn order.
        val byFile = LinkedHashMap<String, MutableList<Pair<Int?, Snapshot>>>()
        groups.forEach { owned ->
            owned.snapshots.forEach { snapshot ->
                val list = byFile.getOrPut(snapshot.filePath) { mutableListOf() }
                if (list.none { it.first == owned.ownerPosition }) list += owned.ownerPosition to snapshot
            }
        }
        val text = HashMap<String, String?>()
        fun before(snapshot: Snapshot): String? =
            if (snapshot.absent) null else text.getOrPut(snapshot.id) { snapshotRepository.decompressContent(snapshot) }
        val now = HashMap<String, String?>()
        fun current(path: String): String? = now.getOrPut(path) { service.currentText(path) }

        val perTurn = HashMap<Int?, MutableList<FileDiff>>()
        byFile.forEach { (path, writes) ->
            writes.forEachIndexed { i, (position, snapshot) ->
                val after = writes.getOrNull(i + 1)?.let { before(it.second) } ?: if (i == writes.lastIndex) current(path) else null
                perTurn.getOrPut(position) { mutableListOf() } += fileDiff(path, before(snapshot), after)
            }
        }
        val emptied = groups.filter { it.snapshots.isEmpty() }.map { it.ownerPosition }.toSet()
        // The output of a `!command` is a USER row but no request: it is a turn only when writes fall in it.
        val turns = history.userTurns
            .filter { (position, message) -> message.isUserRequest() || perTurn[position] != null || position in emptied }
            .map { (position, message) ->
                TurnChanges(
                    message.id, preview(message.content), message.createdAt, perTurn[position].orEmpty(),
                    incomplete = position in emptied,
                )
            }
        val session = byFile.mapNotNull { (path, writes) ->
            val first = before(writes.first().second)
            val last = current(path)
            if (first == last) null else fileDiff(path, first, last)
        }
        return SessionChanges(turns, session, incomplete = emptied.isNotEmpty())
    }

    private fun fileDiff(path: String, before: String?, after: String?): FileDiff {
        val diff = pl.jclab.refio.core.tools.DiffUtils.computeDiff(before.orEmpty(), after.orEmpty(), path)
        return FileDiff(
            path = path,
            kind = if (before == null) FileChangeKind.CREATED else FileChangeKind.EDITED,
            before = before,
            after = after,
            added = diff.addedLines,
            removed = diff.removedLines,
            diff = diff.diff,
            tooLargeToDiff = diff.suppressed,
        )
    }

    /**
     * What putting the files back to their state before [fromMessageId] would do: for every file a
     * write touched at or after that message, the earliest snapshot from then on is restored, or the
     * file is deleted when it did not exist yet. Shown to the user before [restoreToBefore].
     */
    fun planRestoreToBefore(taskId: String, fromMessageId: String): TurnRestorePlan {
        val groups = groupsFrom(taskId, fromMessageId)
        val steps = earliestSnapshots(groups).map { snapshot ->
            FileRestoreStep(
                path = snapshot.filePath,
                action = if (snapshot.absent) FileRestoreAction.DELETE else FileRestoreAction.RESTORE
            )
        }
        return TurnRestorePlan(
            taskId = taskId,
            fromMessageId = fromMessageId,
            files = steps,
            incomplete = groups.any { it.snapshots.isEmpty() },
        )
    }

    /**
     * Put the files back to their state before [fromMessageId]. The current state of those files is
     * snapshotted first (a missing file is recorded as absent), so the undo can itself be undone;
     * when that backup cannot be taken nothing is changed.
     */
    fun restoreToBefore(taskId: String, fromMessageId: String): TurnRestoreResult {
        val service = snapshotService
            ?: throw IllegalStateException("Restoring files requires project context")
        val snapshots = earliestSnapshots(groupsFrom(taskId, fromMessageId))
        if (snapshots.isEmpty()) {
            return TurnRestoreResult(emptyList(), emptyList(), emptyList(), backupSnapshotId = null)
        }
        val paths = snapshots.map { it.filePath }
        val backupId = service.backupFiles(taskId, paths)
            ?: return TurnRestoreResult(
                restoredFiles = emptyList(),
                deletedFiles = emptyList(),
                errors = paths.map { SnapshotService.FileError(it, "Not restored: the current state could not be backed up") },
                backupSnapshotId = null
            )
        val applied = service.applySnapshots(snapshots)
        logger.info {
            "[UNDO] taskId=$taskId from=$fromMessageId restored=${applied.restoredFiles.size} " +
                "deleted=${applied.deletedFiles.size} errors=${applied.errors.size} backup=$backupId"
        }
        return TurnRestoreResult(
            restoredFiles = applied.restoredFiles,
            deletedFiles = applied.deletedFiles,
            errors = applied.errors,
            backupSnapshotId = backupId
        )
    }

    /**
     * Remove the restore points and the steps of the turns from [fromMessageId] on, keeping those of
     * earlier turns. Call before the messages themselves are deleted: the message is the anchor.
     * Backups taken by a restore are kept.
     */
    fun deleteTurnDataFrom(taskId: String, fromMessageId: String) {
        val history = loadHistory(taskId)
        val pivot = history.pivot(fromMessageId)
        val groupIds = ownedGroups(taskId, history)
            .filter { history.isAtOrAfter(it, pivot) }
            .map { it.group.id }
        val deletedGroups = snapshotGroupRepository.deleteByIds(groupIds)
        val deletedSteps = subtaskRepository.deleteByTaskIdFrom(taskId, pivot.message.createdAt)
        logger.info {
            "[REWIND] taskId=$taskId from=$fromMessageId deletedSnapshotGroups=$deletedGroups deletedSubtasks=$deletedSteps"
        }
    }

    private fun groupsFrom(taskId: String, fromMessageId: String): List<OwnedGroup> {
        val history = loadHistory(taskId)
        val pivot = history.pivot(fromMessageId)
        return ownedGroups(taskId, history).filter { history.isAtOrAfter(it, pivot) }
    }

    private fun earliestSnapshots(groups: List<OwnedGroup>): List<Snapshot> {
        val earliest = LinkedHashMap<String, Snapshot>()
        groups.forEach { owned -> owned.snapshots.forEach { earliest.putIfAbsent(it.filePath, it) } }
        return earliest.values.toList()
    }

    /**
     * The task's tool snapshot groups, oldest first, each with the history position of the user
     * message it belongs to. Backups a restore took (no subtask) are left out: they are not a turn.
     * A group without snapshots is a write whose file copies were deleted since.
     */
    private fun ownedGroups(taskId: String, history: TaskHistory): List<OwnedGroup> {
        val snapshotsByGroup = snapshotRepository.findByTaskId(taskId)
            .sortedBy { it.createdAt }
            .groupBy { it.groupId }
        return snapshotGroupRepository.findByTaskId(taskId)
            .filter { it.subtaskId != null }
            .sortedBy { it.createdAt }
            .map { group -> OwnedGroup(group, history.ownerPosition(group), snapshotsByGroup[group.id].orEmpty()) }
    }

    private fun loadHistory(taskId: String) = TaskHistory(chatMessageRepository.findByTaskId(taskId))

    private class OwnedGroup(val group: SnapshotGroup, val ownerPosition: Int?, val snapshots: List<Snapshot>)

    private class Pivot(val position: Int, val message: ChatMessage)

    private class TaskHistory(messages: List<ChatMessage>) {
        private val byId = messages.withIndex().associate { it.value.id to it }

        /** Messages the user wrote to the main agent, with their position in the history. */
        val userTurns: List<Pair<Int, ChatMessage>> = messages.withIndex()
            .filter { it.value.role == MessageRole.USER && it.value.agentInstanceId == null }
            .map { it.index to it.value }

        fun pivot(messageId: String): Pivot {
            val indexed = byId[messageId]
                ?: throw IllegalArgumentException("Message not found in task: $messageId")
            return Pivot(indexed.index, indexed.value)
        }

        fun ownerPosition(group: SnapshotGroup): Int? {
            group.userMessageId?.let { id -> byId[id]?.let { return it.index } }
            return userTurns.lastOrNull { it.second.createdAt <= group.createdAt }?.first
        }

        fun isAtOrAfter(owned: OwnedGroup, pivot: Pivot): Boolean =
            owned.ownerPosition?.let { it >= pivot.position } ?: (owned.group.createdAt >= pivot.message.createdAt)
    }

    private fun preview(content: String): String {
        val firstLine = content.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return if (firstLine.length > PREVIEW_CHARS) firstLine.take(PREVIEW_CHARS - 3) + "..." else firstLine
    }

    enum class FileChangeKind { EDITED, CREATED }

    data class TurnFileChange(val path: String, val kind: FileChangeKind)

    data class UndoTurn(
        val userMessageId: String,
        val preview: String,
        val createdAt: Long,
        val files: List<TurnFileChange>,
        /** Copies of files this turn changed were deleted since, so [files] may miss some. */
        val incomplete: Boolean,
    ) {
        /** Only a turn whose tools changed files has anything to restore. */
        val restorable: Boolean get() = files.isNotEmpty()
    }

    /** One file in a turn or in the session: its text before and after (null: the file did not exist), and the diff. */
    data class FileDiff(
        val path: String,
        val kind: FileChangeKind,
        val before: String?,
        val after: String?,
        val added: Int,
        val removed: Int,
        /** Unified diff, `--- a/` / `+++ b/` headers first. */
        val diff: String,
        /** The changed region was too large to diff line by line; [added] / [removed] are its size then. */
        val tooLargeToDiff: Boolean,
    ) {
        /** The file is gone now (or after the turn). */
        val deleted: Boolean get() = after == null && before != null
    }

    data class TurnChanges(
        val userMessageId: String,
        val preview: String,
        val createdAt: Long,
        val files: List<FileDiff>,
        /** Copies this turn's writes left were deleted since, so [files] does not show all it did. */
        val incomplete: Boolean = false,
    )

    data class SessionChanges(
        val turns: List<TurnChanges>,
        val session: List<FileDiff>,
        /** Some copies were deleted since: [session] starts from the oldest copy left. */
        val incomplete: Boolean = false,
    )

    enum class FileRestoreAction { RESTORE, DELETE }

    data class FileRestoreStep(val path: String, val action: FileRestoreAction)

    data class TurnRestorePlan(
        val taskId: String,
        val fromMessageId: String,
        val files: List<FileRestoreStep>,
        /** Copies taken from that message on were deleted since; show [INCOMPLETE_RESTORE_WARNING]. */
        val incomplete: Boolean,
    )

    data class TurnRestoreResult(
        val restoredFiles: List<String>,
        val deletedFiles: List<String>,
        val errors: List<SnapshotService.FileError>,
        /** Group holding the files as they were before this restore, or null when nothing was touched. */
        val backupSnapshotId: String?,
    ) {
        val success: Boolean get() = errors.isEmpty()
    }

    companion object {
        private const val PREVIEW_CHARS = 80

        /** Shown next to a turn whose file copies were deleted, in place of its files. */
        const val COPIES_DELETED_NOTE = "copies of the changed files already deleted"

        /** Why there is nothing to undo or to show although tools changed files in the session. */
        const val COPIES_DELETED_REASON =
            "the copies of the files this session changed were already deleted (logs.retention_days)"

        /** What the user has to know before confirming a [TurnRestorePlan.incomplete] restore. */
        const val INCOMPLETE_RESTORE_WARNING =
            "Warning: some copies of files changed from this message on were already deleted.\n" +
                "Those files will not go back to how they were before it."
    }
}
