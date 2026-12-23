package pl.jclab.refio.core.services.context

import io.mockk.mockk
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.models.context.ExecutedStepDTO
import pl.jclab.refio.core.services.turn.TurnToolExecutor
import pl.jclab.refio.testutil.MockFactory

class ToolOutputFormattingTest {
    @Test
    fun namedJvmExceptionSurvivesLongLogs() {
        val text = "ok\n".repeat(2000) + "IllegalStateException: missing value\n" + "done\n".repeat(2000)
        assertTrue(ToolOutputFormatting.preview(text).contains("IllegalStateException: missing value"))
    }

    private val raw = "test start\n" + "ok\n".repeat(900) +
        "AssertionError: expected: 30, actual: 31\n" + "cleanup\n".repeat(700) +
        "Caused by: wrong weekday\n" + "cleanup\n".repeat(700) + "FAILED (failures=1)"

    @Test
    fun `command persistence history and recent work show the same diagnostic excerpts`() {
        val step = ExecutedStepDTO(
            "id", null, "RUN_TERMINAL_COMMAND", emptyMap(), raw, summary = null, timestamp = Instant.EPOCH
        )
        val msg = MockFactory.createChatMessage(role = MessageRole.TOOL, content = raw)
        val formatter = ContextFormatter(mockk())
        for (limit in listOf(2048, 4096, 8192, 16384)) {
            val stored = TurnToolExecutor.resolveEffectiveContent(raw, raw, false, false, "run_terminal_command", limit).first
            val history = ToolOutputFormatting.conversationContent(msg, limit)
            val recent = formatter.formatToolOutput(
                step, CompressionLevel.FULL, RecentWorkConfig(previewChars = limit), ToolResultCompressionConfig(800, 300)
            )
            assertEquals(stored, history)
            assertTrue(recent.contains(history))
            assertTrue(history.length <= limit)
            assertTrue(history.startsWith("test start"))
            assertTrue(history.contains("AssertionError: expected: 30, actual: 31"))
            assertTrue(history.contains("Caused by: wrong weekday"))
            assertTrue(history.endsWith("FAILED (failures=1)"))
            assertEquals(raw.length > limit, recent.contains("get_subtask_output"))
        }
    }

    @Test
    fun `the threshold includes the last character and long unstructured output keeps both ends`() {
        for (limit in listOf(2048, 4096)) {
            val fits = "start" + "x".repeat(limit - 8) + "end"
            assertEquals(fits, ToolOutputFormatting.preview(fits, limit))
            val view = ToolOutputFormatting.preview(fits + "!", limit)
            assertTrue(view.length <= limit && view.startsWith("start") && view.endsWith("end!"))
            assertTrue(view.contains("omitted"))
        }
    }

    @Test
    fun `code checks and command outputs use the configured limit when a tool also produces data`() {
        for (name in listOf("check_code", "run_code", "http_request", "run_terminal_command")) {
            val stored = TurnToolExecutor.resolveEffectiveContent(raw, raw, false, true, name, 4096)
            assertEquals(ToolOutputFormatting.preview(raw, 4096), stored.first)
            assertTrue(stored.first.length > 2048)
            val summarized = TurnToolExecutor.resolveEffectiveContent(raw, stored.first, true, true, name, 4096)
            assertEquals(stored.first, summarized.first)
        }
    }

    @Test
    fun `long diagnostic output stays bounded even at a cut through an emoji`() {
        val text = "a".repeat(511) + "😀" + raw
        val view = ToolOutputFormatting.preview(text, 2048)
        assertEquals(view, view.toByteArray().decodeToString())
        assertFalse(view.contains('\uFFFD'))
        val plain = ToolOutputFormatting.preview("a".repeat(1003) + "😀" + "z".repeat(1900), 2048)
        assertEquals(plain, plain.toByteArray().decodeToString())
    }
}
