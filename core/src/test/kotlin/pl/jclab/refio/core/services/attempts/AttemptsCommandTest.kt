package pl.jclab.refio.core.services.attempts

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `/attempts` reads the same in the TUI and the IDE; anything else must reach the agent untouched. */
class AttemptsCommandTest {

    @Test
    fun `count, isolation and parallelism can be set in one command`() {
        assertEquals(AttemptsCommand.Set(3, "worktree", 2), AttemptsCommand.parse("/attempts 3 worktree parallel 2"))
        assertEquals(AttemptsCommand.Set(null, "sequential", null), AttemptsCommand.parse("/attempts SEQUENTIAL"))
        assertEquals(AttemptsCommand.Set(1, null, null), AttemptsCommand.parse("/attempts off"), "off is one attempt")
        assertEquals(AttemptsCommand.Status, AttemptsCommand.parse("/attempts"))
    }

    @Test
    fun `out of range or unknown values are explained, not applied`() {
        assertTrue(AttemptsCommand.parse("/attempts 12") is AttemptsCommand.Invalid)
        assertTrue(AttemptsCommand.parse("/attempts parallel") is AttemptsCommand.Invalid)
        assertTrue(AttemptsCommand.parse("/attempts docker") is AttemptsCommand.Invalid)
    }

    @Test
    fun `other text is not an attempts command`() {
        assertNull(AttemptsCommand.parse("/attemptsfoo 3"))
        assertNull(AttemptsCommand.parse("try 3 attempts at /attempts"))
    }
}
