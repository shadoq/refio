package pl.jclab.refio.core.services.attempts

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import pl.jclab.refio.core.logging.dualLogger

private val logger = dualLogger("AttemptJudging")

/** One model call: a system prompt and a user message in, the reply text out. */
fun interface AttemptModel {
    suspend fun complete(systemPrompt: String, userMessage: String): String
}

/** One finished attempt as the comparator sees it. */
data class AttemptCandidate(
    val number: Int,
    val direction: String?,
    val passed: Boolean,
    val changes: AttemptChanges,
    val finalReply: String,
)

data class AttemptChoice(val number: Int, val reason: String, val sharedGaps: String?)

/**
 * Gives each attempt a different route to the same result, so parallel attempts do not all make
 * the same first move. Asks for routes, not solutions: how to do the work stays with the attempt.
 */
class AttemptDirections(private val model: AttemptModel) {

    /** [count] directions, or an empty list when the model gave nothing usable. */
    suspend fun plan(request: String, count: Int): List<String> {
        val reply = try {
            model.complete(SYSTEM_PROMPT, "Number of attempts: $count\n\nTask:\n${request.take(MAX_REQUEST_CHARS)}")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn { "[ATTEMPTS] directions call failed: ${e.message}" }
            return emptyList()
        }
        return parse(reply, count)
    }

    companion object {
        private const val MAX_REQUEST_CHARS = 4_000
        private const val MAX_DIRECTION_CHARS = 400

        /** The `directions` array of the reply, trimmed to [count]; empty when it is not there. */
        fun parse(reply: String, count: Int): List<String> {
            val obj = firstJsonObject(reply) ?: return emptyList()
            val array = obj.get("directions")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            return array.mapNotNull { element ->
                element.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_DIRECTION_CHARS)
            }.take(count)
        }

        private val SYSTEM_PROMPT = """
            You split one software task into several independent attempts that will run separately and
            never see each other's work. Each attempt needs a different starting route, so that if one
            route is a dead end, another attempt may still succeed.

            For every attempt write one or two sentences naming the route: which part of the system to
            approach the task from, which existing mechanism to build on, or which hypothesis about the
            cause to test first. Routes must differ in substance, not in wording. Do not write the
            solution, code or a list of steps; the attempt decides how to work.

            If the task leaves only one sensible route, vary what each attempt verifies first instead.

            Reply with JSON only: {"directions": ["...", "..."]} with exactly the requested number of entries.
        """.trimIndent()
    }
}

/**
 * Reads all attempts side by side and picks the one to keep. Seeing them together shows what one
 * attempt missed that another got right, and gaps all of them share.
 */
class AttemptComparator(private val model: AttemptModel?) {

    /**
     * The attempt to keep: the only one whose check passed without a model call; otherwise the
     * model's pick among the passing ones, or among all when none passed. Falls back to the first
     * passing attempt (or attempt 1) when the model is unavailable or its reply cannot be read.
     */
    suspend fun choose(request: String, candidates: List<AttemptCandidate>): AttemptChoice {
        require(candidates.isNotEmpty()) { "no attempts to choose from" }
        val passing = candidates.filter { it.passed }
        if (passing.size == 1) {
            return AttemptChoice(passing.single().number, "the only attempt whose check passed", null)
        }
        val pool = passing.ifEmpty { candidates }
        val fallback = AttemptChoice(
            pool.first().number,
            if (passing.isEmpty()) "no attempt passed its check; kept the first" else "kept the first passing attempt",
            null,
        )
        if (model == null || pool.size == 1) {
            return fallback
        }
        val reply = try {
            model.complete(SYSTEM_PROMPT, userMessage(request, pool, passing.isEmpty()))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn { "[ATTEMPTS] comparator call failed: ${e.message}" }
            return fallback
        }
        return parse(reply, pool.map { it.number }.toSet()) ?: fallback
    }

    companion object {
        private const val MAX_REQUEST_CHARS = 3_000
        private const val MAX_DIFF_CHARS = 8_000
        private const val MAX_REPLY_CHARS = 800

        fun parse(reply: String, allowed: Set<Int>): AttemptChoice? {
            val obj = firstJsonObject(reply) ?: return null
            val number = obj.get("best")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
                ?.let { runCatching { it.asInt }.getOrNull() }
                ?.takeIf { it in allowed } ?: return null
            val reason = obj.get("reason")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val gaps = obj.get("shared_gaps")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?.takeIf { it.isNotEmpty() && it.trimEnd('.').lowercase() != "none" }
            return AttemptChoice(number, reason.ifEmpty { "chosen by the comparator" }, gaps)
        }

        private fun userMessage(request: String, pool: List<AttemptCandidate>, nonePassed: Boolean): String = buildString {
            appendLine("Task:")
            appendLine(request.take(MAX_REQUEST_CHARS))
            appendLine()
            if (nonePassed) {
                appendLine("No attempt passed its check. Pick the one closest to done, the one a next attempt should continue from.")
            } else {
                appendLine("Every attempt below passed its check.")
            }
            pool.forEach { candidate ->
                appendLine()
                appendLine("=== Attempt ${candidate.number} (check ${if (candidate.passed) "passed" else "failed"}) ===")
                candidate.direction?.let { appendLine("Route it was given: $it") }
                appendLine("Files changed: ${candidate.changes.files.joinToString(", ").ifEmpty { "none" }}")
                appendLine("Its final reply: ${candidate.finalReply.take(MAX_REPLY_CHARS)}")
                appendLine("Diff:")
                val diff = candidate.changes.diff
                appendLine(if (diff.length > MAX_DIFF_CHARS) diff.take(MAX_DIFF_CHARS) + "\n[... diff cut ...]" else diff.ifBlank { "(no changes)" })
            }
        }

        private val SYSTEM_PROMPT = """
            You review several independent attempts at the same software task and pick the one to keep.

            Read the diffs, not the attempts' own descriptions of them: a claim in a final reply counts
            only if the diff shows it. Assume each change is wrong until the diff shows why it is right.
            Compare the attempts with each other: a problem one attempt handled and another ignored is
            a defect of the one that ignored it.

            Prefer, in this order: the change that fully does what the task asks; the one that breaks
            nothing outside the task's scope; the smaller and simpler change.

            Also note any gap all attempts share (something the task asks for that none of them did).

            Reply with JSON only:
            {"best": <attempt number>, "reason": "<one sentence>", "shared_gaps": "<one sentence, or none>"}
        """.trimIndent()
    }
}

/** The first `{...}` in [text] parsed as JSON, tolerating code fences and prose around it. */
internal fun firstJsonObject(text: String): JsonObject? {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) {
        return null
    }
    return runCatching { JsonParser.parseString(text.substring(start, end + 1)).asJsonObject }.getOrNull()
}
