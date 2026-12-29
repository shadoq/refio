package pl.jclab.refio.cli.tui.state

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import mu.KotlinLogging
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.services.SessionUndoService
import pl.jclab.refio.core.session.CoreSessionService

private val logger = KotlinLogging.logger {}

/** What a rewind puts back: the files written by tools, the conversation, or both. */
enum class RewindScope(val label: String, val restoresFiles: Boolean, val rewindsConversation: Boolean) {
    FILES_AND_CONVERSATION("Files and conversation", true, true),
    FILES_ONLY("Files only", true, false),
    CONVERSATION_ONLY("Conversation only", false, true),
}

/** A turn picked on the rewind screen, with what restoring its files would do, waiting for a scope. */
data class TuiRewindChoice(
    val turn: SessionUndoService.UndoTurn,
    val plan: SessionUndoService.TurnRestorePlan,
    val selectedScope: Int = 0,
)

/**
 * `/undo` and the `/rewind` screen: put the files written by tools back to their state before a
 * turn, remove the turn from the conversation, or both. Terminal commands are not undone.
 */
class TuiRewindViewModel(
    private val scope: CoroutineScope,
    private val getRouter: () -> CoreApiRouter?,
    private val getTaskId: () -> String?,
    private val getCoreSession: () -> CoreSessionService?,
    private val isStreaming: () -> Boolean,
) {
    val _turns = MutableStateFlow<List<SessionUndoService.UndoTurn>>(emptyList())
    val _selectedIndex = MutableStateFlow(0)
    val _choice = MutableStateFlow<TuiRewindChoice?>(null)

    /** The turn `/undo` showed the plan for; `/undo confirm` applies it. */
    @Volatile private var pendingUndo: Pair<String, String>? = null

    // Wired by the coordinator.
    internal var addSystemMessage: (String) -> Unit = {}
    internal var reloadConversation: (CoreApiRouter, String) -> Unit = { _, _ -> }
    internal var setInput: (String) -> Unit = {}
    internal var closeScreen: () -> Unit = {}

    internal fun stateSignals(): Flow<Unit> = merge(
        _turns.map { Unit },
        _selectedIndex.map { Unit },
        _choice.map { Unit },
    )

    // --- /undo ---

    /** Shows what undoing the last turn that changed files would do; `/undo confirm` applies it. */
    fun prepareUndo() {
        val r = getRouter()
        val tid = getTaskId()
        if (r == null || tid == null) {
            addSystemMessage("Nothing to undo: no session.")
            return
        }
        val turns = runCatching { r.snapshotRouter.timeline(tid) }
            .onFailure { logger.warn(it) { "Failed to read the timeline of task=$tid" } }
            .getOrDefault(emptyList())
        val turn = turns.lastOrNull { it.restorable }
        if (turn == null) {
            pendingUndo = null
            addSystemMessage(
                if (turns.any { it.incomplete }) {
                    "Nothing to undo: ${SessionUndoService.COPIES_DELETED_REASON}."
                } else {
                    "Nothing to undo: no turn in this session changed files with a tool."
                }
            )
            return
        }
        val plan = planFor(r, tid, turn.userMessageId)
        pendingUndo = tid to turn.userMessageId
        addSystemMessage(
            buildString {
                appendLine("Undo the turn \"${turn.preview}\":")
                append(describePlan(plan))
                appendLine("The turn and everything after it leave the conversation; its message goes back to the prompt.")
                appendLine("Changes made by terminal commands are not undone, and later edits of these files are overwritten.")
                append("Type /undo confirm to apply.")
            }
        )
    }

    /** Applies the undo [prepareUndo] showed. */
    fun confirmUndo() {
        val pending = pendingUndo
        val tid = getTaskId()
        if (pending == null || pending.first != tid) {
            pendingUndo = null
            addSystemMessage("Nothing to confirm: type /undo first.")
            return
        }
        pendingUndo = null
        apply(pending.second, RewindScope.FILES_AND_CONVERSATION, turnText = null)
    }

    // --- /rewind screen ---

    /** Loads the turns of the current session for the rewind screen. */
    fun load() {
        _choice.value = null
        val r = getRouter()
        val tid = getTaskId()
        val turns = if (r != null && tid != null) {
            runCatching { r.snapshotRouter.timeline(tid) }
                .onFailure { logger.warn(it) { "Failed to read the timeline of task=$tid" } }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        _turns.value = turns
        _selectedIndex.value = turns.lastIndex.coerceAtLeast(0)
    }

    /** Selects the turn of [userMessageId], when it is on the list. */
    fun select(userMessageId: String) {
        val i = _turns.value.indexOfFirst { it.userMessageId == userMessageId }
        if (i >= 0) _selectedIndex.value = i
    }

    fun selectUp() {
        val choice = _choice.value
        if (choice != null) {
            _choice.value = choice.copy(selectedScope = (choice.selectedScope - 1).coerceAtLeast(0))
            return
        }
        _selectedIndex.value = (_selectedIndex.value - 1).coerceAtLeast(0)
    }

    fun selectDown() {
        val choice = _choice.value
        if (choice != null) {
            _choice.value = choice.copy(selectedScope = (choice.selectedScope + 1).coerceAtMost(RewindScope.entries.lastIndex))
            return
        }
        _selectedIndex.value = (_selectedIndex.value + 1).coerceAtMost((_turns.value.size - 1).coerceAtLeast(0))
    }

    /** Enter: on the list, pick the turn and show the choice; on the choice, apply it. */
    fun enter() {
        val choice = _choice.value
        if (choice != null) {
            pickScope(choice.selectedScope)
            return
        }
        val turn = _turns.value.getOrNull(_selectedIndex.value) ?: return
        val r = getRouter() ?: return
        val tid = getTaskId() ?: return
        val plan = planFor(r, tid, turn.userMessageId)
        _choice.value = TuiRewindChoice(turn, plan)
    }

    private fun planFor(r: CoreApiRouter, taskId: String, userMessageId: String): SessionUndoService.TurnRestorePlan =
        runCatching { r.snapshotRouter.planRestoreToBefore(taskId, userMessageId) }
            .onFailure { logger.warn(it) { "Failed to read what a rewind of task=$taskId would restore" } }
            .getOrDefault(SessionUndoService.TurnRestorePlan(taskId, userMessageId, emptyList(), incomplete = false))

    /** Applies scope number [index] (0-based) to the picked turn. */
    fun pickScope(index: Int) {
        val choice = _choice.value ?: return
        val rewindScope = RewindScope.entries.getOrNull(index) ?: return
        _choice.value = null
        closeScreen()
        apply(choice.turn.userMessageId, rewindScope, turnText = choice.turn.preview)
    }

    /** Esc: leave the choice, or the screen. Returns true when the choice was closed. */
    fun back(): Boolean {
        if (_choice.value != null) {
            _choice.value = null
            return true
        }
        return false
    }

    private fun apply(userMessageId: String, rewindScope: RewindScope, turnText: String?) {
        if (isStreaming()) {
            addSystemMessage("Wait for the running turn to finish, or cancel it, before rewinding.")
            return
        }
        val r = getRouter() ?: return
        val tid = getTaskId() ?: return
        scope.launch {
            try {
                // The message text is read before the conversation loses it, so it can go back to the prompt.
                val messageText = if (rewindScope.rewindsConversation) {
                    runCatching { r.chatRouter.getMessages(tid).messages.firstOrNull { it.id == userMessageId }?.content }.getOrNull()
                } else {
                    null
                }
                val restored = when {
                    rewindScope.rewindsConversation -> {
                        val coreSession = getCoreSession()
                        if (coreSession != null) {
                            coreSession.rewindHistory(tid, userMessageId, restoreFiles = rewindScope.restoresFiles)
                        } else {
                            val result = if (rewindScope.restoresFiles) r.snapshotRouter.restoreToBefore(tid, userMessageId) else null
                            r.snapshotRouter.deleteTurnDataFrom(tid, userMessageId)
                            val truncated = r.chatRouter.truncateHistoryFromMessage(tid, userMessageId)
                            truncated.fromCreatedAt?.let { from -> r.apiLogsRouter.deleteApiLogsFrom(tid, from) }
                            result
                        }
                    }
                    else -> r.snapshotRouter.restoreToBefore(tid, userMessageId)
                }
                if (rewindScope.rewindsConversation) {
                    reloadConversation(r, tid)
                    messageText?.let { setInput(it) }
                }
                addSystemMessage(describeResult(rewindScope, restored, turnText))
            } catch (e: Exception) {
                logger.warn(e) { "Rewind failed for task=$tid" }
                addSystemMessage("Rewind failed: ${e.message}")
            }
        }
    }

    companion object {
        /**
         * A warning when not everything can be restored, then one line per file: what restoring it does.
         * Files after the first [maxFiles] are only counted.
         */
        fun describePlan(plan: SessionUndoService.TurnRestorePlan, maxFiles: Int = Int.MAX_VALUE): String = buildString {
            if (plan.incomplete) {
                SessionUndoService.INCOMPLETE_RESTORE_WARNING.lineSequence().forEach { appendLine("  $it") }
            }
            if (plan.files.isEmpty()) {
                appendLine("  no files to restore")
            }
            plan.files.take(maxFiles).forEach { step ->
                val verb = when (step.action) {
                    SessionUndoService.FileRestoreAction.RESTORE -> "restore"
                    SessionUndoService.FileRestoreAction.DELETE -> "delete "
                }
                appendLine("  $verb ${step.path}")
            }
            if (plan.files.size > maxFiles) {
                appendLine("  ... and ${plan.files.size - maxFiles} more")
            }
        }

        internal fun describeResult(
            rewindScope: RewindScope,
            restored: SessionUndoService.TurnRestoreResult?,
            turnText: String?,
        ): String = buildString {
            append(if (rewindScope.rewindsConversation) "Rewound" else "Restored files")
            turnText?.let { append(" to before \"$it\"") }
            append(".")
            if (restored != null) {
                append(" Restored ${restored.restoredFiles.size}, deleted ${restored.deletedFiles.size} file(s).")
                restored.errors.forEach { append("\n  not restored ${it.file}: ${it.error}") }
            }
        }
    }
}
