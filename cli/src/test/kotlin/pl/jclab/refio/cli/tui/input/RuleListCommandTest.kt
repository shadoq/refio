package pl.jclab.refio.cli.tui.input

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.tools.security.RuleAction
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuleListCommandTest {

    @Test
    fun `a rule is added with its regex as typed, spaces included, and an optional description`() {
        assertEquals(
            RuleListCommand.Add(RuleAction.ALLOW, "^make\\s+lint$", "project lint"),
            RuleListCommand.parse("allow add ^make\\s+lint$ -- project lint"),
        )
        assertEquals(
            RuleListCommand.Add(RuleAction.ASK, "^npm publish", ""),
            RuleListCommand.parse("ask add ^npm publish"),
        )
    }

    @Test
    fun `lists are shown, rules removed by number, and only ALLOW and ASK go back to the built-in list`() {
        assertEquals(RuleListCommand.Show(RuleAction.BLOCK), RuleListCommand.parse("block"))
        assertEquals(RuleListCommand.Remove(RuleAction.ASK, 2), RuleListCommand.parse("ask remove 2"))
        assertEquals(RuleListCommand.Reset(RuleAction.ALLOW), RuleListCommand.parse("allow reset"))
        assertNull(RuleListCommand.parse("block reset"))
        assertNull(RuleListCommand.parse("allow remove x"))
        assertNull(RuleListCommand.parse("allow add"))
    }

    @Test
    fun `only the list names are taken from the older rules subcommands`() {
        assertTrue(RuleListCommand.isFor("allow add ^x"))
        assertFalse(RuleListCommand.isFor("remove 1"))
        assertFalse(RuleListCommand.isFor("suggest apply 1"))
    }
}
