package pl.jclab.refio.cli.tui.theme

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThemePaletteTest {

    @Test
    fun `ten themes besides the default, each with a distinct name`() {
        assertEquals(11, ThemePalette.ALL.size)
        assertEquals(ThemePalette.ALL.size, ThemePalette.NAMES.toSet().size)
        assertEquals("default", ThemePalette.ALL.first().name)
    }

    @Test
    fun `the default theme draws exactly as before themes existed`() {
        val theme = Theme(ColorDepth.ANSI256)
        ThemeColor.entries.forEach { assertEquals("\u001b[38;5;${it.xterm256}mx\u001b[0m", theme.style("x", fg = it)) }
    }

    @Test
    fun `a chosen theme changes the colours the terminal gets`() {
        val theme = Theme(ColorDepth.TRUECOLOR)
        val before = theme.style("x", fg = ThemeColor.TEXT)
        theme.palette = ThemePalette.byName("github-light")
        assertEquals("\u001b[38;2;31;35;40mx\u001b[0m", theme.style("x", fg = ThemeColor.TEXT))
        assertTrue(before != theme.style("x", fg = ThemeColor.TEXT))
    }

    @Test
    fun `an unknown or missing name falls back to the default, spelling is forgiving`() {
        assertEquals(ThemePalette.DEFAULT, ThemePalette.byName("no-such-theme"))
        assertEquals(ThemePalette.DEFAULT, ThemePalette.byName(null))
        assertEquals("tokyo-night", ThemePalette.byName("Tokyo_Night").name)
    }

    @Test
    fun `a 256 colour terminal gets the nearest palette colour`() {
        assertEquals(16, ThemePalette.nearestXterm256(0x000000))
        assertEquals(231, ThemePalette.nearestXterm256(0xFFFFFF))
        assertEquals(196, ThemePalette.nearestXterm256(0xFF0000))
        assertEquals(244, ThemePalette.nearestXterm256(0x808080))
    }
}
