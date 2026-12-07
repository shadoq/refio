package pl.jclab.refio.core.services.attempts

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.debug.TurnStopReason
import pl.jclab.refio.core.services.TurnResult
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Several attempts at one message: each gets its own route, the comparator is asked only when
 * there is a real choice, and the project gets exactly the chosen attempt.
 */
class AttemptsRunnerTest {

    private class FakeIsolation(override val parallel: Boolean = false, private val failSetup: Boolean = false) : AttemptIsolation {
        override val name = if (failSetup) "worktree" else "fake"
        val collected = mutableListOf<Int>()
        var applied: Int? = null
        var cleaned = false

        override fun prepare(count: Int): List<Path> {
            if (failSetup) {
                throw AttemptSetupException("not a git repository")
            }
            return List(count) { Path.of("/p") }
        }

        override fun collect(index: Int): AttemptChanges {
            collected += index
            return AttemptChanges("diff of ${index + 1}", listOf("F${index + 1}.kt"), null)
        }

        override fun apply(index: Int) {
            applied = index
        }

        override fun cleanup() {
            cleaned = true
        }
    }

    private class RecordingModel(private val replies: List<String>) : AttemptModel {
        val calls = mutableListOf<String>()
        override suspend fun complete(systemPrompt: String, userMessage: String): String {
            calls += userMessage
            return replies[minOf(calls.size - 1, replies.lastIndex)]
        }
    }

    private fun turn(success: Boolean) = TurnResult(
        success = success, response = if (success) "done" else "stuck", iterations = 3, tokensIn = 10, tokensOut = 5, cost = 0.01,
        incomplete = !success, stopReason = if (success) TurnStopReason.COMPLETED else TurnStopReason.MAX_ITERATIONS,
    )

    @Test
    fun `the only passing attempt is kept without asking the comparator`() = runTest {
        val isolation = FakeIsolation()
        val model = RecordingModel(listOf("""{"directions": ["route A", "route B", "route C"]}"""))
        val inputs = mutableListOf<String>()

        val outcome = AttemptsRunner(AttemptDirections(model), AttemptComparator(model)).run(
            request = "Fix the parser", count = 3, isolations = listOf({ isolation }), maxParallel = 2,
        ) { number, _, input ->
            inputs += input
            turn(success = number == 2)
        }

        assertEquals(1, model.calls.size, "only the directions call; one passing attempt needs no comparison")
        assertEquals(1, isolation.applied, "attempt 2 is applied")
        assertTrue(outcome.turn.success)
        assertEquals(listOf(0, 1, 2), isolation.collected, "a shared project is collected after each attempt")
        assertTrue(inputs[0].startsWith("Fix the parser") && inputs[0].contains("route A"), inputs[0])
        assertTrue(inputs[2].contains("route C"), inputs[2])
        assertTrue(isolation.cleaned)
        assertEquals(0.03, outcome.turn.cost, 1e-9)
    }

    @Test
    fun `several passing attempts are compared and the comparator's pick is applied`() = runTest {
        val isolation = FakeIsolation(parallel = true)
        val model = RecordingModel(
            listOf(
                """{"directions": ["a", "b"]}""",
                """```json
                {"best": 2, "reason": "smaller change", "shared_gaps": "no test for empty input"}
                ```""",
            )
        )

        val outcome = AttemptsRunner(AttemptDirections(model), AttemptComparator(model)).run(
            "Fix the parser", 2, listOf({ isolation }), 2,
        ) { _, _, _ -> turn(success = true) }

        assertEquals(1, isolation.applied)
        assertTrue(model.calls[1].contains("diff of 1") && model.calls[1].contains("diff of 2"), "both diffs side by side")
        assertTrue(outcome.turn.response.contains("Kept attempt 2: smaller change"), outcome.turn.response)
        assertTrue(outcome.turn.response.contains("no test for empty input"), outcome.turn.response)
    }

    @Test
    fun `without usable routes the attempts still run and the fallback isolation is used`() = runTest {
        val sequential = FakeIsolation()
        val model = RecordingModel(listOf("I cannot help with that."))

        val outcome = AttemptsRunner(AttemptDirections(model), AttemptComparator(model)).run(
            "Fix the parser", 2, listOf({ FakeIsolation(failSetup = true) }, { sequential }), 2,
        ) { _, _, input ->
            assertTrue(input.contains("Work it out your own way"), input)
            turn(success = false)
        }

        assertEquals("fake", outcome.isolation)
        assertTrue(outcome.notes.any { it.contains("worktree isolation was not available") }, outcome.notes.toString())
        assertFalse(outcome.turn.success, "no attempt passed")
        assertEquals(0, sequential.applied, "the comparator's unreadable answer falls back to the first attempt")
    }

    @Test
    fun `an attempt that throws is reported and the others still count`() = runTest {
        val isolation = FakeIsolation()

        val outcome = AttemptsRunner(null, AttemptComparator(null)).run("Fix", 2, listOf({ isolation }), 1) { number, _, _ ->
            if (number == 1) {
                throw IllegalStateException("model endpoint down")
            }
            turn(success = true)
        }

        assertEquals("model endpoint down", outcome.results[0].error)
        assertEquals(1, isolation.applied)
        assertEquals(listOf(0, 1), isolation.collected, "a failed attempt is still undone")
        assertNull(outcome.results[0].turn)
    }

    @Test
    fun `comparator and directions replies are read defensively`() {
        assertEquals(listOf("x", "y"), AttemptDirections.parse("""Sure: {"directions": ["x", " y ", ""]}""", 3))
        assertEquals(emptyList(), AttemptDirections.parse("""{"routes": ["x"]}""", 3))
        assertNull(AttemptComparator.parse("""{"best": 7, "reason": "r"}""", setOf(1, 2)), "a number outside the pool is ignored")
        assertNull(AttemptComparator.parse("""{"best": 2, "shared_gaps": "none"}""", setOf(1, 2))?.sharedGaps)
    }

    @Test
    fun `an attempt that cannot be undone stops the rest and brings nothing in`() = runTest {
        val isolation = object : AttemptIsolation {
            override val name = "sequential"
            override val parallel = false
            var applied: Int? = null
            override fun prepare(count: Int) = List(count) { Path.of("/p") }
            override fun collect(index: Int): AttemptChanges = throw AttemptRestoreException("disk full")
            override fun apply(index: Int) {
                applied = index
            }
            override fun cleanup() {}
        }
        val run = mutableListOf<Int>()

        val outcome = AttemptsRunner(null, AttemptComparator(RecordingModel(listOf("{}")))).run(
            request = "Fix it", count = 3, isolations = listOf({ isolation }), maxParallel = 1,
        ) { number, _, _ ->
            run += number
            turn(success = true)
        }

        assertEquals(listOf(1), run, "attempt 2 would start on top of attempt 1")
        assertNull(isolation.applied)
        assertFalse(outcome.turn.success)
        assertTrue(outcome.turn.response.contains("disk full"), outcome.turn.response)
    }
}
