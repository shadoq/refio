package pl.jclab.refio.core.tools

/**
 * The replacement `code_editing` makes, computed apart from the write, so the diff the user
 * approves comes from the same code as the change made after the approval.
 */
object ExactReplacement {

    data class Result(val content: String, val replacements: Int)

    /** The edit cannot be made as asked; the message tells the model what to change. */
    class Refused(
        message: String,
        val recovery: String? = null,
        val nextActionHints: List<String> = emptyList(),
    ) : Exception(message)

    /** The `start_line` argument, null when absent. */
    fun startLine(raw: Any?, oldString: String, replaceAll: Boolean): Int? {
        if (raw == null) return null
        val line = raw.toString().removeSuffix(".0").toIntOrNull()?.takeIf { it > 0 }
            ?: throw Refused("start_line must be a positive integer")
        if (replaceAll || oldString.isEmpty()) {
            throw Refused("start_line requires nonempty old_string and a single replacement")
        }
        return line
    }

    /** [content] of [path] with [oldString] replaced: every occurrence, the one starting on [startLine], or the only one. */
    fun apply(
        path: String,
        content: String,
        oldString: String,
        newString: String,
        replaceAll: Boolean = false,
        startLine: Int? = null,
    ): Result {
        // Reconcile line endings: read_file feeds the model LF, but this file may be CRLF
        // on disk (Windows checkout). Match/replace in the file's own EOL so the edit lands
        // and the file keeps its line endings (no whole-file churn).
        val oldMatch = LineEndings.toFileEol(oldString, content)
        val newMatch = LineEndings.toFileEol(newString, content)

        if (!content.contains(oldMatch)) {
            throw Refused(
                message = "String not found in file: '${oldString.take(80)}${if (oldString.length > 80) "…" else ""}' (${oldString.length} chars).",
                recovery = "Read the file first to see the actual content, then retry with the exact substring (including whitespace).",
                nextActionHints = listOf(
                    "read_file(path=\"$path\") to inspect actual content",
                    "Try grep_search to locate the intended substring",
                    "Use multi_line_editor if the exact bytes are uncertain"
                )
            )
        }

        if (startLine != null) {
            val start = if (startLine == 1) 0 else content.indices.asSequence()
                .filter { content[it] == '\n' }.drop(startLine - 2).firstOrNull()?.plus(1)
                ?: throw Refused("start_line exceeds the file length")
            val end = content.indexOf('\n', start).let { if (it < 0) content.length else it }
            val found = content.indexOf(oldMatch, start)
            if (found !in start..end || content.indexOf(oldMatch, found + 1) in start..end) {
                throw Refused("Expected one exact match starting on line $startLine. Read that range and retry.")
            }
            return Result(content.replaceRange(found, found + oldMatch.length, newMatch), 1)
        }

        val occurrences = countOccurrences(content, oldMatch)
        if (replaceAll) return Result(content.replace(oldMatch, newMatch), occurrences)
        if (occurrences > 1) {
            val candidates = Regex(Regex.escape(oldMatch)).findAll(content).take(6)
                .map { match -> 1 + content.subSequence(0, match.range.first).count { it == '\n' } }
                .distinct().joinToString()
            throw Refused(
                message = "String appears $occurrences times in file. Candidate lines: $candidates.",
                recovery = "Choose start_line for one exact match, extend old_string, or pass replace_all=true to change every occurrence.",
                nextActionHints = listOf(
                    "Add more surrounding context to old_string",
                    "Pass replace_all=true if every occurrence should change"
                )
            )
        }
        return Result(content.replaceFirst(oldMatch, newMatch), occurrences)
    }

    private fun countOccurrences(text: String, substring: String): Int {
        if (substring.isEmpty()) return 0
        var count = 0
        var index = text.indexOf(substring)
        while (index != -1) {
            count++
            index = text.indexOf(substring, index + substring.length)
        }
        return count
    }
}
