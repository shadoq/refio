package pl.jclab.refio.cli.tui.screens

import org.junit.jupiter.api.Test
import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.cli.tui.state.RewindScope
import pl.jclab.refio.cli.tui.state.TuiRewindChoice
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.core.services.SessionUndoService
import kotlin.test.assertTrue

/** The user confirms a rewind on this screen, so what it warns about and what it offers must be visible. */
class TuiRewindScreenTest {

    private fun screen(files: Int, incomplete: Boolean, height: Int): String {
        val steps = (1..files).map { SessionUndoService.FileRestoreStep("src/File$it.kt", SessionUndoService.FileRestoreAction.RESTORE) }
        val turn = SessionUndoService.UndoTurn("m1", "a long task", 0L, emptyList(), incomplete)
        val state = TuiState(rewindChoice = TuiRewindChoice(turn, SessionUndoService.TurnRestorePlan("t", "m1", steps, incomplete)))
        return TuiRewindScreen.renderToLines(state, 120, height).joinToString("\n", transform = TuiRenderBuffer::stripAnsi)
    }

    @Test
    fun `the warning and the choices are visible however many files the turn changed`() {
        val text = screen(files = 100, incomplete = true, height = 30)

        SessionUndoService.INCOMPLETE_RESTORE_WARNING.lines().forEach { assertTrue(it in text, text) }
        RewindScope.entries.forEach { assertTrue(it.label in text, text) }
        assertTrue("[Esc] Back" in text, text)
        assertTrue(Regex("\\.\\.\\. and \\d+ more").containsMatchIn(text), text)
    }

    @Test
    fun `a list that fits is shown whole`() {
        val text = screen(files = 5, incomplete = false, height = 30)

        (1..5).forEach { assertTrue("src/File$it.kt" in text, text) }
        assertTrue("more" !in text, text)
    }
}
