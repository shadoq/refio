package pl.jclab.refio.core.services.longtask

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.debug.TurnStopReason
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.turn.GoalVerdicts
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What a long task remembers between rounds: the agent's own note on what it tried and dropped,
 * and the failure that keeps coming back, so a later round changes approach instead of repeating it.
 */
class RoundLedgerTest {

    @AfterEach
    fun tearDown() {
        GoalVerdicts.clear("g1")
    }

    private fun round(n: Int, signature: String?, ruledOut: List<String>? = null) = RoundRecord(
        round = n, durationMs = 1, iterations = 1, turnStopReason = "COMPLETED", checkPassed = false, exitCode = 1,
        errorLines = 1, filesWritten = 1, planStepsDone = 0, progress = true, ruledOut = ruledOut, failureSignature = signature,
    )

    @Test
    fun `note lines are read even when the model formats them as a markdown list`() {
        val note = RoundLedger.parseNote(
            """
            I changed the parser.
            - **Tried:** a streaming tokenizer
            * Ruled out: regex split, it breaks on quoted commas
            Ruled out: none
            """.trimIndent()
        )

        assertEquals("a streaming tokenizer", note.tried)
        assertEquals(listOf("regex split, it breaks on quoted commas"), note.ruledOut, "`none` is not an approach")
    }

    @Test
    fun `a reply without a note leaves nothing behind`() {
        val note = RoundLedger.parseNote("All done, tests pass.")

        assertNull(note.tried)
        assertTrue(note.ruledOut.isEmpty())
    }

    @Test
    fun `the same error in another line or directory is the same failure`() {
        val a = RoundLedger.failureOf("e: /home/a/src/main/Foo.kt:12:5 Unresolved reference: bar")!!
        val b = RoundLedger.failureOf("e: /tmp/x/Foo.kt:40:9 Unresolved reference: bar")!!
        val other = RoundLedger.failureOf("e: /home/a/src/main/Foo.kt:12:5 Type mismatch")!!

        assertEquals(a.signature, b.signature)
        assertNotEquals(a.signature, other.signature)
        assertEquals("e: /home/a/src/main/Foo.kt:12:5 Unresolved reference: bar", a.line, "the shown line stays as printed")
    }

    @Test
    fun `streak counts only the latest rounds in a row`() {
        val rounds = listOf(round(1, "x"), round(2, "y"), round(3, "y"), round(4, "y"))

        assertEquals(3, RoundLedger.repeatStreak(rounds))
        assertEquals(0, RoundLedger.repeatStreak(rounds + round(5, null)), "a round without a failure breaks the streak")
    }

    @Test
    fun `dropped approaches are listed once, the newest kept`() {
        val rounds = listOf(
            round(1, null, listOf("A", "B")),
            // Rows saved before the field existed come back from Gson with null.
            round(2, null, null),
            round(3, null, listOf("b", "C")),
        )

        assertEquals(listOf("A", "B", "C"), RoundLedger.ruledOut(rounds))
    }

    @Test
    fun `next round is warned only from the configured streak`() {
        val spec = LongTaskSpec("npm test", null, 12, 240, 3, 600, repeatWarningRounds = 3)
        val failing = { n: Int -> round(n, "e: foo.kt:#").copy(failureLine = "e: Foo.kt:1") }
        val twice = LongTaskState("t1", spec, LongTaskStatus.RUNNING, roundsDone = 2, rounds = listOf(failing(1), failing(2)))
        val thrice = twice.copy(roundsDone = 3, rounds = twice.rounds + failing(3))

        assertTrue("same error" !in LongTaskPrompts.nextRound("Fix it", twice, emptyList()))
        assertTrue("the last 3 rounds failed on the same error" in LongTaskPrompts.nextRound("Fix it", thrice, emptyList()))
    }

    @Test
    fun `goal check passes the judge's reason to the next round`() = runTest {
        // With a goal instead of a command, the judge's reason is the only thing that says what is
        // still missing; without it the next round only learns "not met yet".
        val check = GoalJudgeCheck("g1", "report saved")
        check.beforeRound()
        GoalVerdicts.noteReason("g1", "report.md was never written")
        GoalVerdicts.record("g1", met = false)

        val result = check.check(TurnResult(true, "Done.", 1, 0, 0, 0.0, stopReason = TurnStopReason.COMPLETED))

        assertEquals(false, result.passed)
        assertEquals("report.md was never written", result.failure)
        assertTrue(result.tail.contains("report.md was never written"), result.tail)
    }
}
