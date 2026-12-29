package pl.jclab.refio.ui.components.chat

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.JBUI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.SessionUndoService
import pl.jclab.refio.core.services.SessionUndoService.FileChangeKind
import pl.jclab.refio.core.services.SessionUndoService.FileRestoreAction
import pl.jclab.refio.services.session.SessionManager
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.event.ActionEvent
import java.nio.file.Paths
import java.text.SimpleDateFormat
import java.util.Date
import javax.swing.AbstractAction
import javax.swing.Action
import javax.swing.DefaultListCellRenderer
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import kotlin.coroutines.resume

private val logger = dualLogger("SessionTimelineDialog")

/**
 * Asked when an earlier prompt is edited and sent again: should the files written by tools from that
 * turn on go back to how they were too? Keeping them is the default; nothing is asked when no tool
 * changed a file from that turn on.
 */
internal suspend fun askRestoreFilesOnResend(project: Project, sessionManager: SessionManager, messageId: String): Boolean {
    val taskId = sessionManager.activeSession.value?.id ?: return false
    val restorePlan = runCatching { sessionManager.apiRouter.snapshotRouter.planRestoreToBefore(taskId, messageId) }
        .onFailure { logger.warn(it) { "Failed to read which files a resend of task=$taskId could restore" } }
        .getOrNull()
    val plan = restorePlan?.files.orEmpty()
    if (plan.isEmpty()) {
        return false
    }
    val warning = if (restorePlan?.incomplete == true) "\n\n${SessionUndoService.INCOMPLETE_RESTORE_WARNING}" else ""
    val listing = plan.take(MAX_LISTED_FILES).joinToString("\n") { step ->
        (if (step.action == FileRestoreAction.DELETE) "delete   " else "restore  ") + step.path
    } + if (plan.size > MAX_LISTED_FILES) "\n... and ${plan.size - MAX_LISTED_FILES} more" else ""
    return suspendCancellableCoroutine { cont ->
        ApplicationManager.getApplication().invokeLater {
            val answer = Messages.showDialog(
                project,
                "Tools changed these files from this message on:\n\n$listing\n\n" +
                    "Restore them to how they were before the message? Changes made by terminal commands are not undone.$warning",
                "Resend Edited Message",
                arrayOf("Keep Files", "Restore Files"),
                0,
                Messages.getQuestionIcon()
            )
            if (cont.isActive) cont.resume(answer == 1)
        }
    }
}

private const val MAX_LISTED_FILES = 20

/** What a rewind puts back: the files written by tools, the conversation, or both. */
internal enum class RewindChoice(val label: String, val restoresFiles: Boolean, val rewindsConversation: Boolean) {
    FILES_AND_CONVERSATION("Files and conversation", true, true),
    FILES_ONLY("Files only", true, false),
    CONVERSATION_ONLY("Conversation only", false, true),
}

/**
 * The session's turns, oldest first, each with the files its tools changed. The user picks a turn
 * and what to rewind to before it: files and conversation, files only, or conversation only.
 */
internal class SessionTimelineDialog(
    project: Project,
    private val turns: List<SessionUndoService.UndoTurn>,
) : DialogWrapper(project) {

    private val list = JBList(turns).apply {
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        cellRenderer = TurnRenderer()
        if (turns.isNotEmpty()) selectedIndex = turns.lastIndex
    }

    var selectedTurn: SessionUndoService.UndoTurn? = null
        private set
    var choice: RewindChoice? = null
        private set

    init {
        title = "Session Timeline"
        setCancelButtonText("Cancel")
        init()
    }

    override fun createCenterPanel(): JComponent {
        val panel = JPanel(BorderLayout(0, JBUI.scale(8)))
        panel.add(
            JBLabel("Pick a turn to rewind to before it. Changes made by terminal commands are not undone."),
            BorderLayout.NORTH
        )
        panel.add(JBScrollPane(list), BorderLayout.CENTER)
        panel.preferredSize = Dimension(JBUI.scale(700), JBUI.scale(450))
        return panel
    }

    override fun createActions(): Array<Action> =
        RewindChoice.entries.map { rewindChoice ->
            object : AbstractAction(rewindChoice.label) {
                override fun actionPerformed(e: ActionEvent?) {
                    val turn = list.selectedValue ?: return
                    selectedTurn = turn
                    choice = rewindChoice
                    close(OK_EXIT_CODE)
                }
            }
        }.toTypedArray<Action>() + cancelAction

    override fun getPreferredFocusedComponent(): JComponent = list

    private class TurnRenderer : DefaultListCellRenderer() {
        private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm")

        override fun getListCellRendererComponent(
            list: JList<*>?, value: Any?, index: Int, isSelected: Boolean, cellHasFocus: Boolean
        ): java.awt.Component {
            val turn = value as? SessionUndoService.UndoTurn
            val text = if (turn == null) "" else buildString {
                append("<html><b>").append(escape(timeFormat.format(Date(turn.createdAt)))).append("</b> ")
                append(escape(turn.preview))
                if (turn.files.isEmpty()) {
                    val note = if (turn.incomplete) SessionUndoService.COPIES_DELETED_NOTE else "no file changes"
                    append("<br>&nbsp;&nbsp;<i>").append(note).append("</i>")
                }
                turn.files.forEach { change ->
                    val kind = if (change.kind == FileChangeKind.CREATED) "created" else "edited"
                    append("<br>&nbsp;&nbsp;").append(kind).append(" ").append(escape(change.path))
                }
                append("</html>")
            }
            return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus).also {
                border = JBUI.Borders.empty(4, 6)
            }
        }

        private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }
}

/**
 * The Undo and Timeline buttons of the conversation toolbar. The core work runs on [scope]; dialogs
 * run on the EDT.
 */
internal class SessionUndoActions(
    private val project: Project,
    private val sessionManager: SessionManager,
    private val scope: CoroutineScope,
    /** Gets the text of the rewound user message, to put back in the prompt for editing. */
    private val onMessageRewound: (String) -> Unit = {},
    private val notify: (title: String, content: String, error: Boolean) -> Unit,
) {

    /** Undo the last turn that changed files: its files and its place in the conversation. */
    fun undoLastTurn() {
        val taskId = sessionManager.activeSession.value?.id ?: return
        launchSafely {
            val turns = sessionManager.apiRouter.snapshotRouter.timeline(taskId)
            val turn = turns.lastOrNull { it.restorable }
            if (turn == null) {
                val reason = if (turns.any { it.incomplete }) {
                    "Nothing to undo: ${SessionUndoService.COPIES_DELETED_REASON}."
                } else {
                    "No turn in this session changed files with a tool."
                }
                notify("Undo", reason, false)
                return@launchSafely
            }
            confirmAndApply(taskId, turn, RewindChoice.FILES_AND_CONVERSATION)
        }
    }

    /** Show the timeline; the picked turn and choice are confirmed, then applied. */
    fun openTimeline() {
        val taskId = sessionManager.activeSession.value?.id ?: return
        launchSafely {
            val turns = sessionManager.apiRouter.snapshotRouter.timeline(taskId)
            if (turns.isEmpty()) {
                notify("Timeline", "No turns in this session yet.", false)
                return@launchSafely
            }
            ApplicationManager.getApplication().invokeLater {
                val dialog = SessionTimelineDialog(project, turns)
                dialog.show()
                val turn = dialog.selectedTurn ?: return@invokeLater
                val choice = dialog.choice ?: return@invokeLater
                launchSafely { confirmAndApply(taskId, turn, choice) }
            }
        }
    }

    private fun confirmAndApply(taskId: String, turn: SessionUndoService.UndoTurn, choice: RewindChoice) {
        val restorePlan = if (choice.restoresFiles) {
            sessionManager.apiRouter.snapshotRouter.planRestoreToBefore(taskId, turn.userMessageId)
        } else {
            null
        }
        val plan = restorePlan?.files.orEmpty()
        val message = buildString {
            append("Rewind to before \"").append(turn.preview).append("\" (").append(choice.label.lowercase()).append(")?\n\n")
            if (choice.restoresFiles) {
                if (plan.isEmpty()) {
                    append("No files to restore.\n")
                } else {
                    plan.forEach { step ->
                        append(if (step.action == FileRestoreAction.DELETE) "delete   " else "restore  ").append(step.path).append('\n')
                    }
                }
                if (restorePlan?.incomplete == true) {
                    append("\n").append(SessionUndoService.INCOMPLETE_RESTORE_WARNING).append('\n')
                }
                append("\nChanges made by terminal commands are not undone. Later edits of these files are overwritten; ")
                append("their current content is saved as a snapshot first.\n")
            }
            if (choice.rewindsConversation) {
                append("\nThis turn and everything after it are removed from the conversation.")
            }
        }
        ApplicationManager.getApplication().invokeLater {
            val confirmed = Messages.showYesNoDialog(
                project, message, TITLE, "Rewind", "Cancel", Messages.getWarningIcon()
            )
            if (confirmed != Messages.YES) {
                return@invokeLater
            }
            launchSafely { apply(turn, choice, plan.map { it.path }) }
        }
    }

    private suspend fun apply(turn: SessionUndoService.UndoTurn, choice: RewindChoice, paths: List<String>) {
        try {
            // Read before the rewind removes it: the full text, not the timeline's short preview.
            val rewoundText = sessionManager.messages.value.firstOrNull { it.id == turn.userMessageId }?.content
            val result = sessionManager.rewindToTurn(
                userMessageId = turn.userMessageId,
                restoreFiles = choice.restoresFiles,
                rewindConversation = choice.rewindsConversation,
            )
            refreshFiles(paths)
            if (result != null && !result.success) {
                notify(TITLE, result.errors.joinToString("\n") { "${it.file}: ${it.error}" }, true)
                return
            }
            if (choice.rewindsConversation && !rewoundText.isNullOrBlank()) {
                onMessageRewound(rewoundText)
            }
            val files = result?.let { " Restored ${it.restoredFiles.size}, deleted ${it.deletedFiles.size} file(s)." }.orEmpty()
            notify(TITLE, "Rewound to before \"${turn.preview}\".$files", false)
        } catch (e: Exception) {
            notify(TITLE, e.message ?: "Rewind failed", true)
        }
    }

    private fun launchSafely(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                notify(TITLE, e.message ?: "Rewind failed", true)
            }
        }
    }

    private fun refreshFiles(paths: List<String>) {
        val basePath = project.basePath ?: return
        if (paths.isEmpty()) return
        val files = paths.map { Paths.get(basePath, it) }
        LocalFileSystem.getInstance().refreshNioFiles(files + files.mapNotNull { it.parent }.distinct(), true, false, null)
    }

    private companion object {
        const val TITLE = "Rewind"
    }
}
