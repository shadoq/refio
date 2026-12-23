package pl.jclab.refio.cli.tui.screens

import pl.jclab.refio.cli.tui.input.SlashActions
import pl.jclab.refio.cli.tui.rendering.Frame
import pl.jclab.refio.cli.tui.rendering.FrameState
import pl.jclab.refio.cli.tui.rendering.LayoutMode
import pl.jclab.refio.cli.tui.rendering.TextFit
import pl.jclab.refio.cli.tui.rendering.TuiColors
import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.cli.tui.theme.Glyphs
import pl.jclab.refio.cli.tui.theme.Theme
import pl.jclab.refio.cli.tui.theme.ThemeColor

/**
 * Help: every key and command as frames in three columns on a wide screen, two at medium width and one on a
 * narrow screen, where it scrolls. `/` filters the rows.
 */
object TuiHelpScreen {

    data class Row(val key: String, val text: String)
    data class Section(val title: String, val rows: List<Row>)

    private const val KEY_WIDTH_MAX = 20

    val SECTIONS: List<Section> = listOf(
        Section("Navigation", listOf(
            Row("F1", "Help (this screen)"),
            Row("F2 F3 F5-F8 F10", "Panels: steps, context, logs, debug, API, files, RAG; again closes"),
            Row("F4", "Changes: diffs per turn and for the session"),
            Row("F9 / Ctrl+S", "Settings"),
            Row("Alt+H", "History; macOS: Option as Meta, or /resume"),
            Row("Esc", "Close the panel or the selection, back to the chat"),
            Row("Tab", "Focus a panel (its letters act) or the prompt"),
        )),
        Section("Chat & input", listOf(
            Row("Enter", "Send"),
            Row("Alt+Enter", "New line in the prompt"),
            Row("Ctrl+V / Alt+V", "Attach the clipboard image"),
            Row("Shift+Tab", "Mode: CHAT (no tools) · PLAN (read) · AGENT"),
            Row("Ctrl+O", "Choose the model"),
            Row("Ctrl+W", "New session"),
            Row("Ctrl+L", "Continue; a stopped long task gets its next round"),
            Row("Ctrl+D", "Summarize the conversation"),
            Row("Ctrl+C", "Cancel the running turn"),
            Row("Ctrl+Q", "Quit"),
            Row("Ctrl+T", "Reasoning effort: off, low, medium, high, xhigh, max"),
            Row("Ctrl+E", "Execution: auto or interactive"),
            Row("Ctrl+N", "No-egress: block network calls"),
        )),
        Section("Messages", listOf(
            Row("↑/↓ PgUp/PgDn", "Scroll the chat"),
            Row("Ctrl+P / Ctrl+B", "Select the previous / next message or tool"),
            Row("Space / Enter", "Expand or fold the selected tool's output"),
            Row("Ctrl+R", "Expand or fold the last tools, or the selected one"),
            Row("o", "Open the selected tool's whole output"),
            Row("v", "Show the whole selected message"),
            Row("Ctrl+Y", "Copy the selection (or the last message)"),
            Row("Ctrl+F", "Filter by agent (multi-agent runs)"),
        )),
        Section("Approval", listOf(
            Row("y", "Yes, this once"),
            Row("a / t", "Yes for the session (folder / command start)"),
            Row("p", "Command: never ask again here for its start"),
            Row("d", "Open the full diff first"),
            Row("n", "No; say what to change in the prompt"),
            Row("↑/↓ Enter", "Pick a choice and run it"),
            Row("Plan: y / n", "Approve / reject the plan (Enter / Esc too)"),
            Row("Trust: ↑↓ Enter", "Not / this session only / trust project"),
        )),

        Section("Answer cut off", listOf(
            Row("c", "Continue"),
            Row("s", "Split the task into steps (PLAN)"),
            Row("l", "Raise the output limit and continue"),
            Row("m", "Switch the model"),
        )),
        Section("Screens and lists", listOf(
            Row("History", "↑↓ Enter open · p pin · d delete · r refresh"),
            Row("", "History: c / l / a / * show a mode, / searches the names"),
            Row("Changes", "↑↓ select · PgUp/PgDn scroll · Enter whole diff"),
            Row("Rewind", "↑↓ Enter pick a turn · 1-3 scope · Esc back"),
            Row("Viewer", "↑↓ PgUp/PgDn · a @context · c copy · Esc close"),
            Row("Suggestions", "↑↓ pick · Tab or Enter take · Esc close"),
        )),
        Section("Steps panel (F2)", listOf(
            Row("↑/↓", "Select a step"),
            Row("a / s / d", "Approve / skip / delete"),
            Row("u / j", "Move up / down"),
            Row("p / r", "Pause or resume / replan"),
            Row("C", "Cancel all pending steps"),
        )),
        Section("RAG panel (F10)", listOf(
            Row("↑/↓ Enter", "Select and open a file"),
            Row("v", "Chunks of the selected file"),
            Row("r / e / s / c", "Reindex / embeddings / stop / clear"),
        )),
        Section("Context, logs, API (F3, F5, F7)", listOf(
            Row("↑/↓ Enter / i", "Context: select a section, show its content"),
            Row("Enter", "Logs / API: whole entry, formatted detail"),
            Row("p", "Pause log updates"),
            Row("f", "Level filter (logs), provider filter (API)"),
        )),
        Section("Files panel (F8)", listOf(
            Row("Enter / Backspace", "Open / parent folder"),
            Row("a", "Add as @context"),
            Row("h / i / o / r", "Hidden files / info / open outside / refresh"),
        )),
        Section("Settings (F9)", listOf(
            Row("←/→ 1-0 -", "Section"),
            Row("↑/↓ Enter", "Field; toggle, cycle or edit"),
            Row("Tab", "Next group"),
            Row("a / k / x", "Tools: whole group ON / ASK / OFF"),
            Row("a / n / / / f", "Models: show/hide listed, filter, refresh"),
            Row("r r / e / p / l", "Reset all / export / export to project / reload"),
        )),
        Section("In the prompt", listOf(
            Row("@file: / @folder:", "Attach a file / a directory tree (<path>)"),
            Row("@diff", "Attach uncommitted changes"),
            Row("@codebase: / @docs:", "Search the index / indexed docs (<query>)"),
            Row("@<subagent> <task>", "Run a subagent (PLAN or AGENT mode)"),
            Row("!<cmd> · !!<cmd>", "Shell command; the model reads it next message, !! asks it at once"),
            Row("/<template>", "Prompt template, e.g. /explain /fix /test /init"),
            Row("/<skill>", "Insert a skill's instructions (SKILL.md)"),
        )),
        Section("Commands", SlashActions.helpRows().map { (names, text) -> Row(names, text) } + listOf(
            Row("/until <command>", "Rounds until the command exits with 0"),
            Row("/goal <condition>", "Goal the judge checks after a turn"),
            Row("/long on|off|rounds|hours", "Run the goal in rounds; limits of a long task"),
            Row("/attempts N|off|worktree|sequential", "Run each message as N attempts, keep the best"),
            Row("/memory", "Show the memory files and their paths"),
            Row("/undo [confirm]", "Undo last turn: preview; confirm applies"),
            Row("/rewind /changes", "Rewind to a turn; diffs per turn/session"),
        )),
    )

    /** Legend of the status bar, drawn with the glyphs the screen uses. */
    private fun statusSection(glyphs: Glyphs) = Section("Status bar", listOf(
        Row("CHAT PLAN AGENT", "Mode badge"),
        Row(listOf(glyphs.done, glyphs.failed, glyphs.running, glyphs.pending, glyphs.attention).joinToString(" "), "Done, failed, running, pending, needs you"),
        Row("ctx " + glyphs.gaugeFull.repeat(4) + glyphs.gaugeEmpty.repeat(2), "Context used; amber from 75%, red from 90%"),
        Row("${glyphs.arrowDown} ${glyphs.arrowUp}", "Tokens in and out this session"),
    ))

    /** Sections with the rows matching [query] (key or text); a matching title keeps all its rows. */
    fun filter(query: String?, glyphs: Glyphs = Glyphs.UNICODE): List<Section> {
        val all = SECTIONS + statusSection(glyphs)
        val q = query?.trim()?.lowercase().orEmpty()
        if (q.isEmpty()) return all
        return all.mapNotNull { section ->
            if (section.title.lowercase().contains(q)) return@mapNotNull section
            val rows = section.rows.filter { it.key.lowercase().contains(q) || it.text.lowercase().contains(q) }
            if (rows.isEmpty()) null else Section(section.title, rows)
        }
    }

    fun columnsFor(width: Int): Int = when {
        width >= LayoutMode.WIDE_MIN_WIDTH -> 3
        width >= LayoutMode.MEDIUM_MIN_WIDTH -> 2
        else -> 1
    }

    fun renderToLines(state: TuiState, width: Int, contentHeight: Int, theme: Theme = TuiColors.theme, glyphs: Glyphs = Glyphs.UNICODE): List<String> {
        val frame = Frame(theme, glyphs)
        val sections = filter(state.helpFilter, glyphs)
        val columns = columnsFor(width)
        val colWidths = List(columns) { i -> (width - (columns - 1)) / columns + if (i == columns - 1) (width - (columns - 1)) % columns else 0 }
        val framed = sections.map { section -> sectionFrame(section, colWidths.first(), frame, theme, glyphs) }

        // Fill the columns in order, moving on once the next section would pass the target height. The target
        // is the lowest one at which every section fits in the columns, so no column is left far taller.
        val sizes = framed.map { it.size }
        val target = ((sizes.maxOrNull() ?: 0)..sizes.sum()).first { columnsNeeded(sizes, it) <= columns }
        val stacks = List(columns) { mutableListOf<String>() }
        var col = 0
        for ((i, lines) in framed.withIndex()) {
            if (col < columns - 1 && stacks[col].isNotEmpty() && stacks[col].size + lines.size > target) col++
            val section = sections[i]
            stacks[col] += if (colWidths[col] == colWidths.first()) lines else sectionFrame(section, colWidths[col], frame, theme, glyphs)
        }
        val tall = stacks.maxOf { it.size }
        val all = (0 until tall).map { r -> stacks.indices.joinToString(" ") { c -> TuiRenderBuffer.fitToWidth(stacks[c].getOrElse(r) { "" }, colWidths[c]) } }

        val bodyHeight = (contentHeight - 1).coerceAtLeast(1)
        val maxOffset = (all.size - bodyHeight).coerceAtLeast(0)
        val offset = state.helpScrollOffset.coerceIn(0, maxOffset)
        val shown = all.drop(offset).take(bodyHeight)
        val footer = when {
            state.helpFilter != null -> theme.style("/ ", fg = ThemeColor.ACCENT) + state.helpFilter + "_" +
                theme.style(if (sections.isEmpty()) "   nothing matches" else "   Esc clear", fg = ThemeColor.DIM)
            maxOffset > 0 -> theme.style("/ filter · ↑↓ PgUp PgDn scroll (${offset + 1}-${offset + shown.size} of ${all.size}) · Esc close", fg = ThemeColor.DIM)
            else -> theme.style("/ filter · Esc or F1 close", fg = ThemeColor.DIM)
        }
        return (shown + List(bodyHeight - shown.size) { "" } + footer).map { TuiRenderBuffer.fitToWidth(it, width) }
    }

    /** Columns the sections take, in order, when a column may hold [height] lines. */
    private fun columnsNeeded(sizes: List<Int>, height: Int): Int {
        var columns = 1
        var used = 0
        for (size in sizes) {
            if (used > 0 && used + size > height) { columns++; used = 0 }
            used += size
        }
        return columns
    }

    private fun sectionFrame(section: Section, width: Int, frame: Frame, theme: Theme, glyphs: Glyphs): List<String> {
        val inner = frame.innerSize(width, 3).first
        val keyWidth = section.rows.maxOf { it.key.length }.coerceAtMost(KEY_WIDTH_MAX).coerceAtMost(inner / 2)
        val body = section.rows.map { row ->
            if (row.key.isEmpty()) {
                theme.style(TextFit.truncateEnd(row.text, inner, glyphs.ellipsis), fg = ThemeColor.DIM)
            } else {
                theme.style(TuiRenderBuffer.fitToWidth(TextFit.truncateEnd(row.key, keyWidth, glyphs.ellipsis), keyWidth), fg = ThemeColor.ACCENT) + "  " +
                    TextFit.truncateEnd(row.text, (inner - keyWidth - 2).coerceAtLeast(1), glyphs.ellipsis)
            }
        }
        return frame.render(width, body.size + 2, section.title, null, FrameState.INACTIVE, body)
    }
}
