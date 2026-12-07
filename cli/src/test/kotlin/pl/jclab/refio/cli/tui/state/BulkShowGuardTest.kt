package pl.jclab.refio.cli.tui.state

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `a` on the Models tab once turned on all 469 models, flagships included, with a single key.
 * Changing many models at once needs the same key twice; a short filtered list does not.
 */
class BulkShowGuardTest {

    private var now = 0L
    private val guard = BulkShowGuard { now }

    @Test
    fun `showing hundreds of models takes a second press`() {
        assertFalse(guard.confirm(shown = true, count = 469))
        now += 1_000
        assertTrue(guard.confirm(shown = true, count = 469))
    }

    @Test
    fun `a filtered handful changes at once`() {
        assertTrue(guard.confirm(shown = true, count = 12))
    }

    @Test
    fun `a second press long after, or of the other key, does not confirm`() {
        assertFalse(guard.confirm(shown = true, count = 469))
        now += 10_000
        assertFalse(guard.confirm(shown = true, count = 469))
        assertFalse(guard.confirm(shown = false, count = 469))
    }
}
