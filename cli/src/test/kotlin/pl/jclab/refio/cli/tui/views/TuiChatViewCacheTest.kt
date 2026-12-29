package pl.jclab.refio.cli.tui.views

import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.TerminalRecorder
import org.junit.jupiter.api.Test
import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.cli.tui.state.TranscriptBuilder
import pl.jclab.refio.cli.tui.state.TranscriptItem
import pl.jclab.refio.cli.tui.state.TuiChatMessage
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.cli.tui.theme.ColorDepth
import pl.jclab.refio.cli.tui.theme.Glyphs
import pl.jclab.refio.cli.tui.theme.Theme
import pl.jclab.refio.cli.tui.theme.ThemePalette
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A frame renders only what changed since the last one, and never shows lines from before a change. */
class TuiChatViewCacheTest {

    private val terminal = Terminal(terminalInterface = TerminalRecorder())
    private val theme = Theme(ColorDepth.NONE)

    private fun raw(state: TuiState, width: Int = 90, height: Int = 40, theme: Theme = this.theme): List<String> =
        TuiChatView.renderMessages(terminal, state, width, height, theme, Glyphs.UNICODE).getLines()

    private fun lines(state: TuiState, width: Int = 90, height: Int = 40): List<String> =
        raw(state, width, height).map(TuiRenderBuffer::stripAnsi)

    /** Messages and tool groups rendered while [frame] ran. */
    private fun rendered(frame: () -> Unit): Int {
        val before = TuiChatView.renderCount
        frame()
        return TuiChatView.renderCount - before
    }

    private fun user(id: String, content: String) = TuiChatMessage(id = id, timestamp = 0, role = "user", content = content)

    private fun answer(content: String) = TuiChatMessage(id = "cache-a", timestamp = 0, role = "assistant", content = content, isStreaming = true)

    private fun tool(result: String): TuiChatMessage {
        val call = TranscriptBuilder.toolCallMessage("cache-t", "cache-c1", "read_file", """{"path":"a.kt"}""", 0, running = false)
        return call.copy(content = result, metadata = call.metadata + (TranscriptBuilder.META_SUCCESS to true))
    }

    private val question = user("cache-u", "look at the file")
    private val output = tool("first output line\nsecond output line")

    @Test
    fun `an unchanged transcript is not rendered again`() {
        val state = TuiState(messages = listOf(question, output, answer("done")))
        val first = raw(state)
        var second = emptyList<String>()

        assertEquals(0, rendered { second = raw(state) })
        assertEquals(first, second)
    }

    @Test
    fun `while an answer streams only that message is rendered`() {
        raw(TuiState(messages = listOf(question, output, answer("partial"))))
        var out = emptyList<String>()

        assertEquals(1, rendered { out = lines(TuiState(messages = listOf(question, output, answer("partial answer grows")))) })
        assertTrue(out.any { it.contains("partial answer grows") }, out.joinToString("\n"))
    }

    @Test
    fun `a transcript longer than 500 messages is rendered once`() {
        val state = TuiState(messages = (1..600).map { user("long-$it", "message $it") })
        raw(state)

        assertEquals(0, rendered { raw(state) })
    }

    @Test
    fun `scrolling a long transcript shows the same lines as its position in the whole`() {
        // Each message is a header and one line, with a blank line between messages: 3 * 600 - 1 lines.
        val messages = (1..600).map { user("scroll-$it", "message $it") }

        val top = lines(TuiState(messages = messages, scrollOffset = 1799), height = 5)
        val middle = lines(TuiState(messages = messages, scrollOffset = 4), height = 3)

        assertEquals("message 1", top[1].trim())
        assertTrue(top[3].startsWith("YOU"), top.joinToString("\n"))
        assertEquals("message 2", top[4].trim())
        assertEquals(listOf("message 598", "", "YOU"), middle.map { it.trim().substringBefore("  ") })
    }

    @Test
    fun `another width renders everything again, wrapped to it`() {
        val state = TuiState(messages = listOf(user("wrap-u", "alpha beta gamma delta")))
        raw(state, width = 40)
        var narrow = emptyList<String>()

        assertEquals(1, rendered { narrow = lines(state, width = 12) })
        assertEquals(listOf("alpha beta", "gamma delta"), narrow.subList(1, 3).map { it.trim() })
    }

    @Test
    fun `another colour theme repaints cached lines`() {
        val coloured = Theme(ColorDepth.TRUECOLOR)
        val state = TuiState(messages = listOf(question, output))
        val before = raw(state, theme = coloured)
        coloured.palette = ThemePalette.byName("nord")
        var after = emptyList<String>()

        assertEquals(2, rendered { after = raw(state, theme = coloured) })
        assertNotEquals(before, after)
    }

    @Test
    fun `expanding a tool row shows its output and folding it restores the frame`() {
        val folded = TuiState(messages = listOf(question, output))
        val before = lines(folded)

        val open = lines(folded.copy(expandedToolRows = setOf("cache-c1")))

        assertTrue(open.any { it.contains("second output line") }, open.joinToString("\n"))
        assertEquals(before, lines(folded))
    }

    @Test
    fun `an edited message and a changed tool result replace the old lines`() {
        raw(TuiState(messages = listOf(question, output)))

        val out = lines(TuiState(messages = listOf(user("cache-u", "look again"), tool("other result"))))

        assertTrue(out.any { it.contains("look again") }, out.joinToString("\n"))
        assertTrue(out.any { it.contains("other result") })
        assertTrue(out.none { it.contains("look at the file") || it.contains("first output line") })
    }

    @Test
    fun `a tool result is cleaned once however often the transcript is built`() {
        val messages = listOf(tool("red \u001b[31mtext"))
        fun result() = TranscriptBuilder.build(messages).filterIsInstance<TranscriptItem.Tools>().single().rows.single().result

        assertEquals("red text", result())
        assertSame(result(), result())
    }
}
