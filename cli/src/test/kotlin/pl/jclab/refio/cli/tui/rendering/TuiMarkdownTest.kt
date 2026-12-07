package pl.jclab.refio.cli.tui.rendering

import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.TerminalRecorder
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

class TuiMarkdownTest {

    private val recorder = TerminalRecorder()
    private val terminal = Terminal(terminalInterface = recorder)

    @Test
    fun `should render GFM table`() {
        val markdown = """
            | Header 1 | Header 2 |
            |----------|----------|
            | Cell A   | Cell B   |
            | Cell C   | Cell D   |
        """.trimIndent()

        val result = TuiMarkdown.renderToString(terminal, markdown)
        // Mordant renders tables with box-drawing characters
        assertTrue(result.contains("Header 1"), "Should contain header text: $result")
        assertTrue(result.contains("Cell A"), "Should contain cell text: $result")
    }

    @Test
    fun `a table is laid out for the chat column, not for the whole terminal`() {
        // The chat column is narrower than the terminal; a table drawn for the terminal was then cut into
        // pieces by line wrapping and its borders fell apart.
        val wide = Terminal(terminalInterface = TerminalRecorder(width = 200))
        val md = """
            | Element | Wartość | Ocena |
            |---|---|---|
            | Backend | PHP/8.1.34 (nagłówek X-Powered-By) | ⚠️ PHP 8.1 jest już EOL (wsparcie kończy się 31.12.2025) - warto zaktualizować do 8.3/8.4 |
            | CMS | WordPress 7.1.5 (meta generator) | ✅ Wersję warto trzymać na bieżąco; sam meta generator lepiej wyłączyć |
        """.trimIndent()

        val lines = TuiMarkdown.renderToString(wide, md, width = 60).lines()

        val tooWide = lines.filter { TuiRenderBuffer.visibleLength(it) > 60 }
        assertTrue(tooWide.isEmpty(), "Rows wider than 60 columns:\n${tooWide.joinToString("\n")}")
        val widths = lines.filter { it.isNotBlank() }.map { TuiRenderBuffer.visibleLength(it) }.toSet()
        assertTrue(widths.size == 1, "Every table row should be equally wide, got $widths:\n${lines.joinToString("\n")}")
    }

    @Test
    fun `should render bold and italic`() {
        val result = TuiMarkdown.renderToString(terminal, "**bold** and *italic*")
        assertTrue(result.contains("bold"))
        assertTrue(result.contains("italic"))
    }

    @Test
    fun `should render code blocks`() {
        val md = "```kotlin\nfun hello() {}\n```"
        val result = TuiMarkdown.renderToString(terminal, md)
        assertTrue(result.contains("fun hello()"))
    }

    @Test
    fun `should render lists`() {
        val md = "- item 1\n- item 2\n- item 3"
        val result = TuiMarkdown.renderToString(terminal, md)
        assertTrue(result.contains("item 1"))
        assertTrue(result.contains("item 3"))
    }

    @Test
    fun `should handle empty content`() {
        val result = TuiMarkdown.renderToString(terminal, "")
        assertTrue(result.isEmpty())
    }

    @Test
    fun `a list split by a code block goes on with its own numbers`() {
        // The text after a code block is drawn on its own; "2." must not turn into "1." there.
        val result = TuiMarkdown.renderToString(Terminal(terminalInterface = TerminalRecorder(width = 60)), "2. second\n3. third")
            .replace(Regex("\u001b\\[[0-9;]*m"), "")
        assertTrue(Regex("(?m)^\\s*2\\. second").containsMatchIn(result), result)
        assertTrue(Regex("(?m)^\\s*3\\. third").containsMatchIn(result), result)
    }
}
