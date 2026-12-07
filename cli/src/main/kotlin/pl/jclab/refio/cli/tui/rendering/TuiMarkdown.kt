package pl.jclab.refio.cli.tui.rendering

import com.github.ajalt.mordant.markdown.Markdown
import com.github.ajalt.mordant.terminal.Terminal

/**
 * Markdown rendering for TUI using Mordant's built-in Markdown widget.
 */
object TuiMarkdown {
    /**
     * Render markdown text to styled terminal output.
     */
    fun render(terminal: Terminal, text: String) {
        if (text.isBlank()) return
        terminal.println(Markdown(text))
    }

    /**
     * Render markdown text to a string (for widget composition).
     */
    fun renderToString(terminal: Terminal, text: String): String {
        if (text.isBlank()) return ""
        return renumberList(terminal.render(Markdown(text)), firstListNumber(text))
    }

    private val LIST_ITEM = Regex("""^ {0,3}(\d{1,9})[.)][ \t]""")
    private val ANSI = Regex("\u001b\\[[0-9;]*m")

    /** The number of the list item the text opens with, when it opens with one. */
    private fun firstListNumber(text: String): Int? =
        text.lineSequence().firstOrNull { it.isNotBlank() }?.let { LIST_ITEM.find(it) }?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Mordant numbers every list from 1. Text after a code block is drawn on its own, so a list the model
     * numbered 1, 2, 3 around code blocks would show 1, 1, 1: shift the top-level numbers back to the
     * model's. Only lines whose marker sits where the first item's does are touched, not nested lists.
     */
    private fun renumberList(rendered: String, first: Int?): String {
        if (first == null || first <= 1) return rendered
        val lines = rendered.lines()
        val markerAt = lines.firstNotNullOfOrNull { line -> Regex("""^( *)1\. """).find(line.replace(ANSI, ""))?.groupValues?.get(1)?.length }
            ?: return rendered
        val marker = Regex("""^( {$markerAt})(\d+)\. """)
        return lines.joinToString("\n") { line ->
            marker.find(line)?.let { m -> m.groupValues[1] + (m.groupValues[2].toInt() + first - 1) + ". " + line.substring(m.range.last + 1) } ?: line
        }
    }
}
