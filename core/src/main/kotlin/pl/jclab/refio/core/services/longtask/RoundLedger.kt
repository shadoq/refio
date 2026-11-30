package pl.jclab.refio.core.services.longtask

/** What the agent said at the end of a round about its own attempt. */
data class RoundNote(val tried: String?, val ruledOut: List<String>)

/** The first error of a failed check, raw and normalized so the same failure in another line matches. */
data class RoundFailure(val line: String, val signature: String)

/**
 * The record a long task keeps across rounds: what each round tried, which approaches were dropped
 * and which failure keeps coming back. Plain text processing; no model call.
 */
internal object RoundLedger {
    const val TRIED_PREFIX = "Tried:"
    const val RULED_OUT_PREFIX = "Ruled out:"

    private const val NOTE_CHARS = 300
    private const val MAX_NOTE_ENTRIES = 5
    private const val LINE_CHARS = 240
    private const val MAX_RULED_OUT = 12

    private val NUMBER = Regex("\\d+")
    private val PATH = Regex("(?:[A-Za-z]:)?(?:[\\w.\\-]+[/\\\\])+([\\w.\\-]+)")
    private val SPACE = Regex("\\s+")
    private val NOTE_LINE = Regex("^[-*>\\s]*(?:\\*\\*)?(tried|ruled out)(?:\\*\\*)?\\s*:(?:\\*\\*)?\\s*(.*)$", RegexOption.IGNORE_CASE)

    /** The `Tried:` and `Ruled out:` lines the round prompt asks the agent to end its turn with. */
    fun parseNote(response: String?): RoundNote {
        if (response.isNullOrBlank()) {
            return RoundNote(null, emptyList())
        }
        var tried: String? = null
        val ruledOut = mutableListOf<String>()
        response.lineSequence().forEach { raw ->
            val match = NOTE_LINE.find(raw.trim()) ?: return@forEach
            val text = match.groupValues[2].trim().take(NOTE_CHARS).takeIf { it.isNotEmpty() && !isNothing(it) } ?: return@forEach
            if (match.groupValues[1].equals("tried", ignoreCase = true)) {
                tried = text
            } else if (ruledOut.size < MAX_NOTE_ENTRIES) {
                ruledOut += text
            }
        }
        return RoundNote(tried, ruledOut)
    }

    /**
     * [response] without the `Tried:` / `Ruled out:` lines a long-task round ends with, so checks that
     * read the end of a reply (a closing question, a "task complete") see the reply itself.
     */
    fun withoutNote(response: String): String {
        val lines = response.trimEnd().lines()
        var end = lines.size
        while (end > 0 && (lines[end - 1].isBlank() || NOTE_LINE.containsMatchIn(lines[end - 1].trim()))) {
            end--
        }
        return if (end == lines.size) response else lines.subList(0, end).joinToString("\n")
    }

    /** The failure a check named, in one line, or null when it named none. */
    fun failureOf(failure: String?): RoundFailure? {
        val line = failure?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        val shown = line.take(LINE_CHARS)
        return RoundFailure(shown, signature(shown))
    }

    /** [line] with numbers and directories dropped, so `Foo.kt:12` and `src/Foo.kt:14` match. */
    fun signature(line: String): String =
        line.replace(PATH, "$1").replace(NUMBER, "#").replace(SPACE, " ").trim().lowercase()

    /** How many of the last rounds in a row failed their check on the same error. */
    fun repeatStreak(rounds: List<RoundRecord>): Int {
        val last = rounds.lastOrNull()?.failureSignature ?: return 0
        return rounds.asReversed().takeWhile { it.failureSignature == last }.size
    }

    /** Approaches the rounds dropped, oldest first, without repeats, at most the newest twelve. */
    fun ruledOut(rounds: List<RoundRecord>): List<String> =
        rounds.flatMap { it.ruledOut.orEmpty() }
            .distinctBy { it.lowercase() }
            .takeLast(MAX_RULED_OUT)

    private fun isNothing(text: String): Boolean = text.trimEnd('.').lowercase() in setOf("none", "nothing", "n/a", "-")
}
