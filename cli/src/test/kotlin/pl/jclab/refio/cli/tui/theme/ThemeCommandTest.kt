package pl.jclab.refio.cli.tui.theme

import org.junit.jupiter.api.Test
import pl.jclab.refio.cli.tui.theme.ThemeCommand.Outcome
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ThemeCommandTest {

    @Test
    fun `without an argument it lists the themes and marks the current one`() {
        val text = assertIs<Outcome.Say>(ThemeCommand.resolve("", "nord")).text
        ThemePalette.NAMES.forEach { assertTrue(it in text, "lists $it") }
        assertTrue(text.lines().any { it.startsWith(" * nord") })
    }

    @Test
    fun `a name switches to that theme`() {
        assertEquals("dracula", assertIs<Outcome.Switch>(ThemeCommand.resolve("Dracula", null)).theme.name)
    }

    @Test
    fun `next and prev go round the list`() {
        val last = ThemePalette.NAMES.last()
        assertEquals("default", assertIs<Outcome.Switch>(ThemeCommand.resolve("next", last)).theme.name)
        assertEquals(last, assertIs<Outcome.Switch>(ThemeCommand.resolve("prev", null)).theme.name)
    }

    @Test
    fun `an unknown name changes nothing and says which names exist`() {
        val text = assertIs<Outcome.Say>(ThemeCommand.resolve("neon", "nord")).text
        assertTrue("neon" in text && "gruvbox" in text)
    }
}
