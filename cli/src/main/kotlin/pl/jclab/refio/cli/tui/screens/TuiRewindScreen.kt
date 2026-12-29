package pl.jclab.refio.cli.tui.screens

import com.github.ajalt.mordant.rendering.TextStyles.*
import pl.jclab.refio.cli.tui.rendering.TuiColors
import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.cli.tui.state.RewindScope
import pl.jclab.refio.cli.tui.state.TuiRewindViewModel
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.core.services.SessionUndoService
import java.text.SimpleDateFormat
import java.util.Date

/**
 * Rewind screen: the session's turns, oldest first, each with the files its tools changed. Enter on a
 * turn shows what restoring its files does and asks what to rewind: files and conversation, files
 * only, or conversation only.
 */
object TuiRewindScreen {

    private val timeFormat = SimpleDateFormat("MM-dd HH:mm")

    /** Heading (4), warning (2), "... and N more" (1), scopes with blank lines (5), notes (3). */
    private const val CHOICE_LINES_BESIDES_FILES = 15

    fun renderToLines(state: TuiState, width: Int, contentHeight: Int): List<String> {
        val buf = TuiRenderBuffer(width, contentHeight)
        val rule = TuiColors.border("─".repeat((width - 2).coerceAtLeast(10)))
        val choice = state.rewindChoice

        if (choice != null) {
            buf.addLine(bold("Rewind to before \"${choice.turn.preview}\""))
            buf.addLine(rule)
            buf.addLine()
            buf.addLine("  Files written by tools from this turn on:")
            // The warning and the choices below must stay visible, so only the files that fit are listed.
            val maxFiles = (contentHeight - CHOICE_LINES_BESIDES_FILES).coerceAtLeast(1)
            TuiRewindViewModel.describePlan(choice.plan, maxFiles).lineSequence().filter { it.isNotBlank() }.forEach { buf.addLine("  $it") }
            buf.addLine()
            RewindScope.entries.forEachIndexed { i, rewindScope ->
                val line = "  ${i + 1}. ${rewindScope.label}"
                buf.addLine(if (i == choice.selectedScope) TuiColors.tabActive("> ${line.trimStart()}") else line)
            }
            buf.addLine()
            buf.addLine(TuiColors.muted("  Terminal commands are not undone. Later edits of these files are overwritten."))
            buf.addLine(TuiColors.muted("  Rewinding the conversation removes this turn and all after it; its message goes back to the prompt."))
            buf.addLine(TuiColors.muted("  [1-3] or [Enter] Apply  [Esc] Back"))
            return buf.getLines()
        }

        buf.addLine(bold("Rewind") + TuiColors.muted("  turns of this session"))
        buf.addLine(rule)
        val turns = state.rewindTurns
        if (turns.isEmpty()) {
            buf.addLine()
            buf.addLine(TuiColors.muted("  No turns in this session yet."))
        } else {
            buf.addLine()
            val maxRows = (contentHeight - 6).coerceAtLeast(1)
            val lines = turns.flatMapIndexed { i, turn -> turnLines(turn, i == state.rewindSelectedIndex, width) }
            val selectedLine = turns.take(state.rewindSelectedIndex).sumOf { turnLines(it, false, width).size }
            val start = (selectedLine - maxRows + 3).coerceIn(0, (lines.size - maxRows).coerceAtLeast(0))
            lines.drop(start).take(maxRows).forEach { buf.addLine(it) }
        }
        buf.addLine()
        buf.addLine(TuiColors.muted("  [↑↓] Turn  [Enter] Rewind to before it  [Esc] Back"))
        return buf.getLines()
    }

    private fun turnLines(turn: SessionUndoService.UndoTurn, selected: Boolean, width: Int): List<String> {
        val time = timeFormat.format(Date(turn.createdAt))
        val head = "${if (selected) "> " else "  "}$time  ${turn.preview}".take((width - 2).coerceAtLeast(10))
        val files = if (turn.files.isEmpty()) {
            listOf(TuiColors.muted(if (turn.incomplete) "      ${SessionUndoService.COPIES_DELETED_NOTE}" else "      no file changes"))
        } else {
            turn.files.map { change ->
                val kind = when (change.kind) {
                    SessionUndoService.FileChangeKind.CREATED -> "created"
                    SessionUndoService.FileChangeKind.EDITED -> "edited "
                }
                TuiColors.muted("      $kind ${change.path}".take((width - 2).coerceAtLeast(10)))
            }
        }
        return listOf(if (selected) TuiColors.tabActive(head) else head) + files
    }
}
