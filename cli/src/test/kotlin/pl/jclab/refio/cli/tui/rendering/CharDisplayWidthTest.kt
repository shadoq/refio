package pl.jclab.refio.cli.tui.rendering

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * Frames are aligned by counting columns, so every glyph must be measured the way terminals draw it:
 * one column off and the right border of a frame lands in the wrong place.
 */
class CharDisplayWidthTest {

    private fun widthOf(glyph: String): Int = TuiRenderBuffer.visibleLength(glyph)

    @Test
    fun `frame and status glyphs take one column`() {
        val glyphs = listOf(
            "✓", "✕", "✗", "◐", "○", "●", "◆", "▸", "▾", "⎿", "█", "▌", "░",
            "╭", "╮", "╰", "╯", "│", "─", "╌", "╎", "›", "≡", "◔", "⌕", "≣", "◇", "⇄", "▤", "✱", "⋯", "⚙", "⟳"
        )
        val wrong = glyphs.filter { widthOf(it) != 1 }.map { "$it=${widthOf(it)}" }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun `emoji and CJK still take two columns`() {
        val glyphs = listOf("💬", "📝", "🤖", "😀", "⚡", "✅", "❌", "⭐", "⌛", "中")
        val wrong = glyphs.filter { widthOf(it) != 2 }.map { "$it=${widthOf(it)}" }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun `the emoji selector after a one-column symbol is not sent to the terminal`() {
        // Models write warnings as U+26A0 U+FE0F. Rows are measured with the sign as one column (Mordant tables
        // too), but terminals draw the pair in two, which pushed every border after it one column right.
        // Without the selector the terminal draws the sign in the one column it was given.
        assertEquals(1, widthOf("⚠️"))
        assertEquals("│ ⚠ PHP │", TuiRenderBuffer.textPresentation("│ ⚠️ PHP │"))
        // A sign that is two columns anyway keeps its selector: nothing moves.
        assertEquals("✅️ ok", TuiRenderBuffer.textPresentation("✅️ ok"))
        assertEquals("plain", TuiRenderBuffer.textPresentation("plain"))
    }

    @Test
    fun `combining marks and variation selectors take no column`() {
        assertEquals(1, widthOf("é"))
        assertEquals(1, widthOf("✓︎"))
    }
}
