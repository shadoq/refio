package pl.jclab.refio.cli.tui.state

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import mu.KotlinLogging
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.services.SessionUndoService

private val logger = KotlinLogging.logger {}

/**
 * One row of the /changes list: a header (the whole session when [turn] is null, else a turn) or a file
 * under it. A file row carries its turn, so the screen can rewind to before it.
 */
data class ChangesRow(
    val turn: SessionUndoService.TurnChanges?,
    val file: SessionUndoService.FileDiff?,
    /** On a header: copies of the files changed there were deleted, so the files below are not all. */
    val incomplete: Boolean = false,
)

/**
 * `/changes`: what each turn did to the files and what the whole session did, with the diff of the
 * selected file. Only tool writes are known; see [SessionUndoService.changes] for what that leaves out.
 */
class TuiChangesViewModel(
    private val getRouter: () -> CoreApiRouter?,
    private val getTaskId: () -> String?,
) {
    val _rows = MutableStateFlow<List<ChangesRow>>(emptyList())
    val _selected = MutableStateFlow(-1)
    val _diffScroll = MutableStateFlow(0)

    internal fun stateSignals(): Flow<Unit> = merge(_rows.map { Unit }, _selected.map { Unit }, _diffScroll.map { Unit })

    /** Reads the changes of the current task; false when there is no session to read. */
    fun load(): Boolean {
        val r = getRouter()
        val tid = getTaskId()
        if (r == null || tid == null) return false
        val changes = runCatching { r.snapshotRouter.changes(tid) }
            .onFailure { logger.warn(it) { "Failed to read the changes of task=$tid" } }
            .getOrNull() ?: return false
        val rows = rows(changes)
        _rows.value = rows
        _selected.value = nextFile(rows, -1, +1)
        _diffScroll.value = 0
        return true
    }

    fun move(step: Int) {
        val next = nextFile(_rows.value, _selected.value, step)
        if (next != _selected.value) {
            _selected.value = next
            _diffScroll.value = 0
        }
    }

    fun scrollDiff(lines: Int) {
        _diffScroll.value = (_diffScroll.value + lines).coerceAtLeast(0)
    }

    fun selected(): ChangesRow? = _rows.value.getOrNull(_selected.value)

    companion object {
        fun rows(changes: SessionUndoService.SessionChanges): List<ChangesRow> = buildList {
            add(ChangesRow(null, null, changes.incomplete))
            changes.session.forEach { add(ChangesRow(null, it)) }
            changes.turns.forEach { turn ->
                add(ChangesRow(turn, null, turn.incomplete))
                turn.files.forEach { add(ChangesRow(turn, it)) }
            }
        }

        /** The next file row from [from] in the direction of [step], or [from] when there is none. */
        fun nextFile(rows: List<ChangesRow>, from: Int, step: Int): Int {
            var i = from + step
            while (i in rows.indices) {
                if (rows[i].file != null) return i
                i += step
            }
            return if (from in rows.indices) from else -1
        }
    }
}
