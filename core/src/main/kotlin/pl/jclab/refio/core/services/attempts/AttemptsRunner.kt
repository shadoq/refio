package pl.jclab.refio.core.services.attempts

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.debug.TurnStopReason
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.turn.HarnessMessageTypes
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException

private val logger = dualLogger("AttemptsRunner")

/** How one attempt went. [turn] is null when the attempt failed before it returned. */
data class AttemptResult(
    val number: Int,
    val direction: String?,
    val turn: TurnResult?,
    val changes: AttemptChanges?,
    val error: String?,
) {
    /** The attempt's own end condition held: the turn, or the long task it ran, ended as delivered. */
    val passed: Boolean get() = turn != null && turn.success && !turn.incomplete
}

data class AttemptsOutcome(
    val isolation: String,
    val results: List<AttemptResult>,
    val choice: AttemptChoice?,
    val applied: Boolean,
    val notes: List<String>,
    /** The combined result to report for the user's message; its response is the summary. */
    val turn: TurnResult,
)

/**
 * Runs one message as several independent attempts and keeps the best: each attempt gets its own
 * route ([AttemptDirections]) and its own copy of the files ([AttemptIsolation]); afterwards
 * [AttemptComparator] reads them side by side and the chosen change is brought into the project.
 */
class AttemptsRunner(
    private val directions: AttemptDirections?,
    private val comparator: AttemptComparator,
) {
    /**
     * [isolations] are tried in order until one sets up; [runAttempt] runs attempt `number` (from 1)
     * in `dir` on `input`, the user's request with the attempt's note.
     */
    suspend fun run(
        request: String,
        count: Int,
        isolations: List<() -> AttemptIsolation>,
        maxParallel: Int,
        /** Where the run stands, for status lines: attempts finished so far and a short line. */
        onProgress: (done: Int, line: String) -> Unit = { _, _ -> },
        runAttempt: suspend (number: Int, dir: Path, input: String) -> TurnResult,
    ): AttemptsOutcome {
        val notes = mutableListOf<String>()
        val (isolation, dirs) = setUp(isolations, count, notes)
        val done = AtomicInteger(0)
        val report = { what: String -> onProgress(done.get(), "attempts ${done.get()}/$count done · ${isolation.name} · $what") }
        val tracked: suspend (Int, Path, String) -> TurnResult = { number, dir, input ->
            report("running attempt $number")
            try {
                runAttempt(number, dir, input)
            } finally {
                done.incrementAndGet()
                report(if (done.get() == count) "comparing" else "attempt $number finished")
            }
        }
        try {
            report("planning routes")
            val routes = directions?.plan(request, count).orEmpty()
            if (directions != null && routes.isEmpty()) {
                notes += "no separate routes were planned; the attempts started without one"
            }
            val results = if (isolation.parallel) {
                runParallel(request, count, routes, dirs, maxParallel, tracked).map { result ->
                    result.copy(changes = collectSafely(isolation, result.number))
                }
            } else {
                runSequential(isolation, request, count, routes, dirs, tracked, notes)
            }
            if (notes.any { it.startsWith(NOT_PUT_BACK) }) {
                // The project holds an attempt's half-undone change; bringing another one in on top would mix them.
                return AttemptsOutcome(isolation.name, results, null, false, notes, combined(results, null, false, isolation.name, notes))
            }
            val candidates = results.filter { it.changes != null }.map { result ->
                AttemptCandidate(result.number, result.direction, result.passed, result.changes!!, result.turn?.response.orEmpty())
            }
            val choice = if (candidates.isEmpty()) null else comparator.choose(request, candidates)
            var applied = false
            if (choice != null) {
                try {
                    isolation.apply(choice.number - 1)
                    applied = true
                } catch (e: Exception) {
                    logger.warn { "[ATTEMPTS] could not apply attempt ${choice.number}: ${e.message}" }
                    notes += "the change of attempt ${choice.number} could not be brought into the project: ${e.message}"
                }
            }
            return AttemptsOutcome(isolation.name, results, choice, applied, notes, combined(results, choice, applied, isolation.name, notes))
        } finally {
            withContext(NonCancellable) {
                runCatching { isolation.cleanup() }.onFailure { logger.warn { "[ATTEMPTS] cleanup failed: ${it.message}" } }
            }
        }
    }

    private fun setUp(isolations: List<() -> AttemptIsolation>, count: Int, notes: MutableList<String>): Pair<AttemptIsolation, List<Path>> {
        var last: Exception? = null
        isolations.forEach { create ->
            val isolation = create()
            try {
                return isolation to isolation.prepare(count)
            } catch (e: Exception) {
                runCatching { isolation.cleanup() }
                logger.warn { "[ATTEMPTS] ${isolation.name} isolation unavailable: ${e.message}" }
                notes += "${isolation.name} isolation was not available (${e.message})"
                last = e
            }
        }
        throw AttemptSetupException("no isolation for attempts could be set up: ${last?.message}", last)
    }

    private suspend fun runParallel(
        request: String,
        count: Int,
        routes: List<String>,
        dirs: List<Path>,
        maxParallel: Int,
        runAttempt: suspend (Int, Path, String) -> TurnResult,
    ): List<AttemptResult> = coroutineScope {
        val slots = Semaphore(maxParallel.coerceIn(1, count))
        (1..count).map { number ->
            async { slots.withPermit { runOne(request, count, number, routes, dirs, runAttempt) } }
        }.awaitAll()
    }

    /** Runs the attempts one after another; stops when one could not be undone, since the next would start on top of it. */
    private suspend fun runSequential(
        isolation: AttemptIsolation,
        request: String,
        count: Int,
        routes: List<String>,
        dirs: List<Path>,
        runAttempt: suspend (Int, Path, String) -> TurnResult,
        notes: MutableList<String>,
    ): List<AttemptResult> {
        val results = mutableListOf<AttemptResult>()
        for (number in 1..count) {
            try {
                results += runOneThenCollect(isolation, request, count, number, routes, dirs, runAttempt)
            } catch (e: AttemptRestoreException) {
                logger.warn { "[ATTEMPTS] ${e.message}" }
                notes += "$NOT_PUT_BACK: ${e.message}. The remaining attempts were not run and no change was brought in."
                break
            }
        }
        return results
    }

    /** Sharing the project, an attempt must be undone before the next starts, even when it is stopped. */
    private suspend fun runOneThenCollect(
        isolation: AttemptIsolation,
        request: String,
        count: Int,
        number: Int,
        routes: List<String>,
        dirs: List<Path>,
        runAttempt: suspend (Int, Path, String) -> TurnResult,
    ): AttemptResult {
        var result: AttemptResult? = null
        try {
            result = runOne(request, count, number, routes, dirs, runAttempt)
        } finally {
            val changes = withContext(NonCancellable) { collectSafely(isolation, number) }
            result = result?.copy(changes = changes)
        }
        return result!!
    }

    private suspend fun runOne(
        request: String,
        count: Int,
        number: Int,
        routes: List<String>,
        dirs: List<Path>,
        runAttempt: suspend (Int, Path, String) -> TurnResult,
    ): AttemptResult {
        val route = routes.getOrNull(number - 1)
        return try {
            val turn = runAttempt(number, dirs[number - 1], inputFor(request, count, number, route))
            AttemptResult(number, route, turn, null, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn { "[ATTEMPTS] attempt $number failed: ${e.message}" }
            AttemptResult(number, route, null, null, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun collectSafely(isolation: AttemptIsolation, number: Int): AttemptChanges? =
        try {
            isolation.collect(number - 1)
        } catch (e: AttemptRestoreException) {
            throw e
        } catch (e: Exception) {
            logger.warn { "[ATTEMPTS] could not collect attempt $number: ${e.message}" }
            null
        }

    private fun combined(
        results: List<AttemptResult>,
        choice: AttemptChoice?,
        applied: Boolean,
        isolation: String,
        notes: List<String>,
    ): TurnResult {
        val chosen = choice?.let { c -> results.firstOrNull { it.number == c.number } }
        val turns = results.mapNotNull { it.turn }
        val success = applied && chosen?.passed == true
        return TurnResult(
            success = success,
            response = summary(results, choice, applied, isolation, notes),
            iterations = turns.sumOf { it.iterations },
            tokensIn = turns.sumOf { it.tokensIn },
            tokensOut = turns.sumOf { it.tokensOut },
            cost = turns.sumOf { it.cost },
            toolsUsed = turns.flatMap { it.toolsUsed },
            incomplete = !success,
            stopReason = when {
                success -> TurnStopReason.COMPLETED
                else -> chosen?.turn?.stopReason ?: TurnStopReason.EXCEPTION
            },
        )
    }

    private fun summary(
        results: List<AttemptResult>,
        choice: AttemptChoice?,
        applied: Boolean,
        isolation: String,
        notes: List<String>,
    ): String = buildString {
        appendLine("Ran ${results.size} independent attempts ($isolation isolation).")
        appendLine()
        results.forEach { result ->
            val status = when {
                result.error != null -> "failed: ${result.error}"
                result.passed -> "passed"
                else -> "did not pass"
            }
            val files = result.changes?.files?.size?.let { ", $it files changed" }.orEmpty()
            appendLine("- Attempt ${result.number}: $status$files" + (result.direction?.let { " - route: $it" }.orEmpty()))
            result.changes?.savedAt?.let { appendLine("  Saved at: $it") }
        }
        appendLine()
        when {
            notes.any { it.startsWith(NOT_PUT_BACK) } -> appendLine("The attempts stopped early; check the project before going on.")
            choice == null -> appendLine("No attempt produced a change to keep; the project is unchanged.")
            applied -> appendLine("Kept attempt ${choice.number}: ${choice.reason}")
            else -> appendLine("Attempt ${choice.number} was chosen (${choice.reason}), but its change is not in the project.")
        }
        choice?.sharedGaps?.let { appendLine("Gap shared by all attempts: $it") }
        notes.forEach { appendLine("Note: $it") }
    }.trimEnd()

    companion object {
        private const val NOT_PUT_BACK = "the project was not put back"

        /** The user's request with a note saying this is one of several attempts and which route it takes. */
        fun inputFor(request: String, count: Int, number: Int, route: String?): String {
            val note = "This is attempt $number of $count at this task. The attempts run separately and do not see each other's work. " +
                (route?.let { "Take this route: $it" } ?: "Work it out your own way.")
            return request.trimEnd() + "\n\n" + HarnessMessageTypes.PREFIX + " " + note
        }
    }
}
