package pl.jclab.refio.cli.tui.screens

import com.github.ajalt.mordant.rendering.TextStyles.bold
import pl.jclab.refio.cli.tui.rendering.TextFit
import pl.jclab.refio.cli.tui.rendering.TuiColors
import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.cli.tui.state.ChangesRow
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.core.services.SessionUndoService
import java.text.SimpleDateFormat
import java.util.Date

/**
 * `/changes`: on the left the whole session and each turn with the files its tools changed, on the right
 * the diff of the selected file. On a narrow screen only the list shows; Enter opens the diff.
 */
object TuiChangesScreen {

    private val timeFormat = SimpleDateFormat("HH:mm")
    private const val SPLIT_MIN_WIDTH = 100

    private fun cut(text: String, width: Int): String = TextFit.truncateEnd(text, width, "…")

    fun renderToLines(state: TuiState, width: Int, contentHeight: Int): List<String> {
        val rows = state.changesRows
        val bodyHeight = (contentHeight - 3).coerceAtLeast(1)
        val head = bold("Changes") + TuiColors.muted("  files written by tools, per turn and for the whole session")
        val rule = TuiColors.border("─".repeat((width - 2).coerceAtLeast(10)))
        val footer = TuiColors.muted("  [↑↓] File  [PgUp/PgDn] Scroll the diff  [Enter] Whole diff  [r] Rewind to before the turn  [Esc] Back")

        val split = width >= SPLIT_MIN_WIDTH
        val listWidth = if (split) (width * 2 / 5).coerceIn(36, 70) else width
        val list = listLines(rows, state.changesSelected, listWidth, bodyHeight)
        val body = if (!split) {
            list
        } else {
            val diffWidth = width - listWidth - 3
            val selected = rows.getOrNull(state.changesSelected)?.file
            val diff = diffLines(selected, diffWidth, bodyHeight, state.changesDiffScroll)
            (0 until bodyHeight).map { i ->
                TuiRenderBuffer.fitToWidth(list.getOrElse(i) { "" }, listWidth) + TuiColors.border(" │ ") + diff.getOrElse(i) { "" }
            }
        }
        return listOf(head, rule) + body + footer
    }

    private fun listLines(rows: List<ChangesRow>, selected: Int, width: Int, height: Int): List<String> {
        if (rows.none { it.file != null }) {
            val reason = if (rows.any { it.incomplete }) {
                "Nothing to show: ${SessionUndoService.COPIES_DELETED_REASON}."
            } else {
                "No tool in this session changed a file."
            }
            return listOf("", TuiColors.muted("  $reason"))
        }
        val lines = rows.mapIndexed { i, row -> rowLine(row, i == selected, width) }
        val start = (selected - height + 3).coerceIn(0, (lines.size - height).coerceAtLeast(0))
        return lines.drop(start).take(height)
    }

    private fun rowLine(row: ChangesRow, selected: Boolean, width: Int): String {
        val file = row.file
        val turn = row.turn
        if (file == null) {
            val text = if (turn == null) "Whole session" else "${timeFormat.format(Date(turn.createdAt))}  ${turn.preview}"
            val suffix = when {
                row.incomplete -> "  ${SessionUndoService.COPIES_DELETED_NOTE}"
                turn != null && turn.files.isEmpty() -> "  no file changes"
                else -> ""
            }
            return TuiColors.highlight(cut(text, (width - suffix.length - 1).coerceAtLeast(8))) + TuiColors.muted(suffix)
        }
        val stats = stats(file)
        val name = cut("  ${if (selected) "> " else "  "}${file.path}", (width - stats.length - 2).coerceAtLeast(8))
        val pad = " ".repeat((width - TuiRenderBuffer.visibleLength(name) - stats.length - 1).coerceAtLeast(1))
        val text = name + pad
        return (if (selected) TuiColors.tabActive(text) else text) + statsColoured(file)
    }

    private fun stats(file: SessionUndoService.FileDiff): String = when {
        file.deleted -> "deleted"
        file.kind == SessionUndoService.FileChangeKind.CREATED -> "new +${file.added}"
        else -> "+${file.added} -${file.removed}"
    }

    private fun statsColoured(file: SessionUndoService.FileDiff): String = when {
        file.deleted -> TuiColors.statusFailed("deleted")
        file.kind == SessionUndoService.FileChangeKind.CREATED -> TuiColors.statusSuccess("new +${file.added}")
        else -> TuiColors.statusSuccess("+${file.added}") + " " + TuiColors.statusFailed("-${file.removed}")
    }

    /** The diff of [file] from line [scroll], coloured, at most [height] rows. */
    internal fun diffLines(file: SessionUndoService.FileDiff?, width: Int, height: Int, scroll: Int): List<String> {
        if (file == null) return listOf(TuiColors.muted("Select a file to see its diff."))
        val title = TuiColors.highlight(cut(file.path, (width - 12).coerceAtLeast(8))) + "  " + statsColoured(file)
        if (file.tooLargeToDiff) return listOf(title, "", TuiColors.muted("The change is too large to show line by line."))
        val body = TuiRenderBuffer.cleanText(file.diff).trimEnd('\n').lines()
            .filterNot { it.startsWith("---") || it.startsWith("+++") || it.startsWith("\\") }
            .map { line ->
                val text = cut(line.replace('\t', ' '), width)
                when {
                    line.startsWith("@@") -> TuiColors.accent(text)
                    line.startsWith("+") -> TuiColors.statusSuccess(text)
                    line.startsWith("-") -> TuiColors.statusFailed(text)
                    else -> TuiColors.muted(text)
                }
            }
        if (body.isEmpty()) return listOf(title, "", TuiColors.muted("No difference."))
        val room = (height - 1).coerceAtLeast(1)
        val from = scroll.coerceIn(0, (body.size - room).coerceAtLeast(0))
        return listOf(title) + body.drop(from).take(room)
    }
}
