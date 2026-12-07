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
