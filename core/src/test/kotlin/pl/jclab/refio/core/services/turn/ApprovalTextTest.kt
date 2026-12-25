package pl.jclab.refio.core.services.turn

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** What the user reads before approving a call has to be what will run, whole and without tricks. */
class ApprovalTextTest {

    @Test
    fun `every argument is shown in full`() {
        val command = "echo " + "a".repeat(5_000) + "; Remove-Item notes.txt"

        assertEquals(
            "command: $command\ntimeout_seconds: 5",
            ApprovalText.arguments(linkedMapOf("command" to command, "timeout_seconds" to 5)),
        )
    }

    @Test
    fun `characters that hide or reorder text are shown as codes`() {
        assertEquals("ls \\u001b]0;x; rm a", ApprovalText.visible("ls \u001b]0;x; rm a"))
        assertEquals("safe\\u000drm a\\u0008", ApprovalText.visible("safe\rrm a\b"))
        assertEquals("a\\u202eb\\u2066c\\u200bd\\u2028e", ApprovalText.visible("a\u202Eb\u2066c\u200Bd\u2028e"))
        assertEquals("tag \\u{e0041}", ApprovalText.visible("tag " + String(Character.toChars(0xE0041))))
    }

    @Test
    fun `ordinary text, line breaks and tabs stay as they are`() {
        val text = "zażółć\n\tgęślą \uD83D\uDE80 'x'"
        assertEquals(text, ApprovalText.visible(text))
        assertEquals("a\nb", ApprovalText.visible("a\r\nb"))
    }
}
