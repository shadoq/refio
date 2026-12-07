package pl.jclab.refio.core.api.routers

import pl.jclab.refio.core.api.Router
import pl.jclab.refio.core.api.SnapshotResponse
import pl.jclab.refio.core.db.repositories.SnapshotRepository
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.SessionUndoService
import pl.jclab.refio.core.services.SnapshotService

private val logger = dualLogger("SnapshotRouter")

/**
 * Router for file snapshot operations.
 * Snapshots are taken before destructive file edits in AGENT mode for rollback.
 *
 * @property snapshotService Present only when CoreApiRouter has a projectRoot.
 *                           When null, snapshot operations throw IllegalStateException.
 */
class SnapshotRouter(
    private val snapshotService: SnapshotService?,
    private val snapshotRepository: SnapshotRepository,
    /** Turn-by-turn undo; null only in tests that do not need it. */
    private val sessionUndoService: SessionUndoService? = null
) : Router {

    override suspend fun initialize() {
        logger.info { "[SnapshotRouter] Initialized (snapshotService=${snapshotService != null})" }
    }

    override suspend fun shutdown() {
        logger.info { "[SnapshotRouter] Shutting down" }
    }

    suspend fun getSnapshot(snapshotId: String): SnapshotResponse {
        val service = snapshotService
            ?: throw IllegalStateException("Snapshot operations require project context")
        try {
            val files = service.getSnapshot(snapshotId)
            return SnapshotResponse(snapshotId = snapshotId, files = files)
        } catch (e: Exception) {
            logger.error(e) { "Failed to get snapshot: $snapshotId" }
            throw e
        }
    }

    suspend fun getSnapshotFileContent(snapshotId: String, filePath: String): String? {
        val service = snapshotService
            ?: throw IllegalStateException("Snapshot operations require project context")
        return try {
            service.getSnapshot(snapshotId)[filePath]
        } catch (e: Exception) {
            logger.error(e) { "Failed to get snapshot file content: $snapshotId/$filePath" }
            null
        }
    }

    /**
     * What restoring [snapshotId] would do to the working tree. Call this before [restoreSnapshot]
     * to confirm with the user - restoring overwrites the files as they are now.
     *
     * @param filePaths Optional subset of the group's files (null = all).
     */
    suspend fun planRestore(
        snapshotId: String,
        filePaths: List<String>? = null
    ): SnapshotService.RestorePlan {
        val service = snapshotService
            ?: throw IllegalStateException("Snapshot operations require project context")
        return service.planRestore(snapshotId, filePaths)
    }

    /**
     * Restore files from [snapshotId], overwriting their current content. The pre-restore state is
     * snapshotted first, so the result carries a `backupSnapshotId` the caller can restore in turn.
     *
     * @param filePaths Optional subset of the group's files (null = all).
     */
    suspend fun restoreSnapshot(
        snapshotId: String,
        filePaths: List<String>? = null
    ): SnapshotService.RestoreResult {
        val service = snapshotService
            ?: throw IllegalStateException("Snapshot operations require project context")
        val result = service.restoreSnapshot(snapshotId, filePaths)
        logger.info {
            "[SnapshotRouter] Restore $snapshotId: restored=${result.restoredFiles.size}, " +
                "errors=${result.errors.size}, backup=${result.backupSnapshotId}"
        }
        return result
    }

    fun deleteSnapshotsByTaskId(taskId: String): Int {
        return snapshotRepository.deleteByTaskId(taskId)
    }

    private fun undo(): SessionUndoService =
        sessionUndoService ?: throw IllegalStateException("Session undo is not available")

    /** The task's user turns in order, each with the files its tools changed. */
    fun timeline(taskId: String): List<SessionUndoService.UndoTurn> = undo().timeline(taskId)

    /** What each turn and the whole session did to the files, with diffs. */
    fun changes(taskId: String): SessionUndoService.SessionChanges = undo().changes(taskId)

    /** What [restoreToBefore] would do: which files are restored and which deleted. */
    fun planRestoreToBefore(taskId: String, fromMessageId: String): SessionUndoService.TurnRestorePlan =
        undo().planRestoreToBefore(taskId, fromMessageId)

    /**
     * Put the files back to their state before [fromMessageId]. The current state is backed up
     * first, so the result carries a `backupSnapshotId` that can be restored in turn.
     */
    fun restoreToBefore(taskId: String, fromMessageId: String): SessionUndoService.TurnRestoreResult =
        undo().restoreToBefore(taskId, fromMessageId)

    /** Remove the restore points and steps of the turns from [fromMessageId] on. */
    fun deleteTurnDataFrom(taskId: String, fromMessageId: String) =
        undo().deleteTurnDataFrom(taskId, fromMessageId)
}
