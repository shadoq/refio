package pl.jclab.refio.cli.tui.state

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.services.SessionUndoService.FileChangeKind
import pl.jclab.refio.core.services.SessionUndoService.FileDiff
import pl.jclab.refio.core.services.SessionUndoService.SessionChanges
import pl.jclab.refio.core.services.SessionUndoService.TurnChanges
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The /changes list: the whole session first, then each turn with its files. Only file rows can be
 * selected, because a diff belongs to a file; a turn that changed nothing still shows, so the order of
 * the conversation stays readable.
 */
class TuiChangesViewModelTest {

    private fun diff(path: String, added: Int = 1) =
        FileDiff(path, FileChangeKind.EDITED, "a", "b", added, 0, "--- a/$path\n+++ b/$path\n", false)

    private val changes = SessionChanges(
        turns = listOf(
            TurnChanges("m1", "add sub", 1_000, listOf(diff("Calc.kt"))),
            TurnChanges("m2", "what does it do?", 2_000, emptyList()),
            TurnChanges("m3", "add a test", 3_000, listOf(diff("CalcTest.kt"), diff("Calc.kt"))),
        ),
        session = listOf(diff("Calc.kt", 2), diff("CalcTest.kt")),
    )

    @Test
    fun `the session comes first, then every turn in order, files under their header`() {
        val rows = TuiChangesViewModel.rows(changes)

        assertEquals(
            listOf("session", "Calc.kt", "CalcTest.kt", "m1", "Calc.kt", "m2", "m3", "CalcTest.kt", "Calc.kt"),
            rows.map { it.file?.path ?: it.turn?.userMessageId ?: "session" },
        )
        assertNull(rows[3].file)
        // A file row knows its turn, so r can rewind to before it; session rows have none.
        assertEquals("m3", rows[7].turn?.userMessageId)
        assertNull(rows[1].turn)
    }

    @Test
    fun `the selection skips headers and stops at the ends`() {
        val rows = TuiChangesViewModel.rows(changes)

        assertEquals(1, TuiChangesViewModel.nextFile(rows, -1, +1))
        assertEquals(4, TuiChangesViewModel.nextFile(rows, 2, +1))
        assertEquals(7, TuiChangesViewModel.nextFile(rows, 4, +1))
        assertEquals(8, TuiChangesViewModel.nextFile(rows, 8, +1))
        assertEquals(2, TuiChangesViewModel.nextFile(rows, 4, -1))
        assertEquals(1, TuiChangesViewModel.nextFile(rows, 1, -1))
    }

    @Test
    fun `the headers carry the mark of deleted copies`() {
        val turns = listOf(TurnChanges("m1", "old", 0, emptyList(), incomplete = true), TurnChanges("m2", "new", 1, emptyList()))

        val rows = TuiChangesViewModel.rows(SessionChanges(turns, emptyList(), incomplete = true))

        assertEquals(listOf(true, true, false), rows.map { it.incomplete })
    }

    @Test
    fun `a session without file changes has no file to select`() {
        val rows = TuiChangesViewModel.rows(SessionChanges(listOf(TurnChanges("m1", "hi", 0, emptyList())), emptyList()))

        assertEquals(-1, TuiChangesViewModel.nextFile(rows, -1, +1))
        assertTrue(rows.none { it.file != null })
    }
}
