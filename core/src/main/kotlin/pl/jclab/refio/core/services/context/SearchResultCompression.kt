package pl.jclab.refio.core.services.context

/**
 * Deterministic compression for search results (`grep_search`, `rag_search`, `find_usages`,
 * `code_intelligence`): hits grouped by file, a few per file, and an explicit count of what was left
 * out so the model can narrow the search.
 *
 * WHY not the LLM summarizer: it costs a model call in the middle of a turn, and on a local server
 * with one slot that call also pushes the conversation out of the prompt cache.
 */
object SearchResultCompression {

    val TOOLS = setOf("grep_search", "rag_search", "find_usages", "code_intelligence")

    const val MAX_HITS_PER_FILE = 5
    private const val MAX_HIT_LINE_CHARS = 200
    private const val MAX_FRAGMENT_LINES = 6
    private const val OMISSION_NOTE_RESERVE = 200
    private const val FILE_HEADER_EXTRA_CHARS = 50
    private const val NARROW_ADVICE = "Narrow the search (a subdirectory, a file filter or a more specific pattern) to see the rest."

    /** `path:12: text` (grep_search) and the indented `path:12  text` (code_intelligence). */
    private val LINE_HIT = Regex("^ {0,2}(\\S.*?):(\\d+)(?:: | {2})(.*)$")
    private val FILE_COUNT = Regex("^ {2}(.+): (\\d+) match\\(es\\)$")
    private val FRAGMENT_HEADER = Regex("^--- \\[\\d+] (.+?) (\\(similarity=[^)]*\\)) ---$")
    private val LINE_RANGE = Regex(":(\\d+(?:-\\d+)?)$")
    private val APPENDED_BLOCKS = listOf("\n\n[next-step hints]", "\n\n[⚠ progressive hint")

    private data class Hit(val file: String, val text: String)

    private class Parsed(val header: List<String>, val hits: List<Hit>, val footer: List<String>)

    /**
     * @return the compressed result of about [maxChars] characters, or null when [rawOutput] is not
     *   a list of hits (the caller then handles it as any other output)
     */
    fun compress(rawOutput: String, maxChars: Int): String? {
        val lines = rawOutput.lines()
        val compressed = when {
            lines.any { FRAGMENT_HEADER.matches(it) } -> renderByFile(parseFragments(rawOutput), maxChars)
            lines.any { FILE_COUNT.matches(it) } -> renderFileCounts(lines, maxChars)
            else -> parseLineHits(lines)?.let { renderByFile(it, maxChars) }
        }
        return compressed?.takeIf { it.length < rawOutput.length }
    }

    private fun parseLineHits(lines: List<String>): Parsed? {
        val header = mutableListOf<String>()
        val footer = mutableListOf<String>()
        val hits = mutableListOf<Hit>()
        for (line in lines) {
            val match = LINE_HIT.matchEntire(line)
            if (match != null) {
                val (file, number, text) = match.destructured
                hits += Hit(file, "$number: ${clip(text)}")
            } else if (line.isNotBlank()) {
                (if (hits.isEmpty()) header else footer).add(line)
            }
        }
        // Mostly other text with a few `path:12:` lines in it is not a hit list.
        if (hits.isEmpty() || hits.size < header.size + footer.size) return null
        return Parsed(header, hits, footer)
    }

    private fun parseFragments(rawOutput: String): Parsed {
        // Text appended after the tool output must not be cut together with the last fragment.
        val tailStart = APPENDED_BLOCKS.map { rawOutput.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: rawOutput.length
        val header = mutableListOf<String>()
        val hits = mutableListOf<Hit>()
        var file: String? = null
        var title = ""
        val body = mutableListOf<String>()

        fun closeFragment() {
            val current = file ?: return
            val text = buildString {
                append(title)
                body.take(MAX_FRAGMENT_LINES).forEach { append("\n    ").append(clip(it)) }
                if (body.size > MAX_FRAGMENT_LINES) append("\n    (+${body.size - MAX_FRAGMENT_LINES} more lines)")
            }
            hits += Hit(current, text)
            body.clear()
        }

        for (line in rawOutput.substring(0, tailStart).lines()) {
            val match = FRAGMENT_HEADER.matchEntire(line)
            if (match != null) {
                closeFragment()
                val (location, details) = match.destructured
                val range = LINE_RANGE.find(location)
                file = if (range != null) location.substring(0, range.range.first) else location
                title = listOfNotNull(range?.let { "lines ${it.groupValues[1]}" }, details).joinToString(" ")
            } else if (line.isNotBlank()) {
                (if (file == null) header else body).add(line)
            }
        }
        closeFragment()
        return Parsed(header, hits, rawOutput.substring(tailStart).lines().filter { it.isNotBlank() })
    }

    private fun renderByFile(parsed: Parsed, maxChars: Int): String {
        val header = notes(parsed.header, maxChars)
        val footer = notes(parsed.footer, maxChars)
        val byFile = parsed.hits.groupByTo(LinkedHashMap()) { it.file }
        val shown = LinkedHashMap<String, MutableList<Hit>>()
        var left = maxChars - OMISSION_NOTE_RESERVE - header.length - footer.length

        // One hit from every file first, then the second from every file, and so on.
        for (round in 0 until MAX_HITS_PER_FILE) {
            for ((file, hits) in byFile) {
                val hit = hits.getOrNull(round) ?: continue
                val cost = hit.text.length + 3 + if (file in shown) 0 else file.length + FILE_HEADER_EXTRA_CHARS
                if (cost > left && shown.isNotEmpty()) continue
                shown.getOrPut(file) { mutableListOf() } += hit
                left -= cost
            }
        }

        val omittedHits = parsed.hits.size - shown.values.sumOf { it.size }
        return buildString {
            if (header.isNotEmpty()) appendLine(header)
            // Files keep the order of the search, which ranks the best matches first.
            for ((file, hits) in byFile) {
                val kept = shown[file] ?: continue
                appendLine("$file (${hits.size} hit(s))")
                kept.forEach { appendLine("  ${it.text}") }
                if (hits.size > kept.size) appendLine("  ... ${hits.size - kept.size} more in this file")
            }
            if (omittedHits > 0) {
                appendLine(
                    "[$omittedHits of ${parsed.hits.size} hits omitted; " +
                        "${byFile.size - shown.size} of ${byFile.size} files not shown. $NARROW_ADVICE]"
                )
            }
            append(footer)
        }.trimEnd()
    }

    /** The `detail=summary` form of grep_search: one `path: N match(es)` line per file. */
    private fun renderFileCounts(lines: List<String>, maxChars: Int): String? {
        val counts = lines.filter { FILE_COUNT.matches(it) }
        val others = lines.filter { it.isNotBlank() && !FILE_COUNT.matches(it) }
        if (counts.size < others.size) return null
        val firstCount = lines.indexOfFirst { FILE_COUNT.matches(it) }
        val header = notes(lines.take(firstCount).filter { it.isNotBlank() }, maxChars)
        val footer = notes(lines.drop(firstCount).filter { it.isNotBlank() && !FILE_COUNT.matches(it) }, maxChars)

        var left = maxChars - OMISSION_NOTE_RESERVE - header.length - footer.length
        val kept = counts.takeWhile { line ->
            left -= line.length + 1
            left >= 0
        }
        val omitted = counts.drop(kept.size)
        return buildString {
            if (header.isNotEmpty()) appendLine(header)
            kept.forEach { appendLine(it) }
            if (omitted.isNotEmpty()) {
                val matches = omitted.sumOf { FILE_COUNT.matchEntire(it)!!.groupValues[2].toInt() }
                appendLine("[${omitted.size} of ${counts.size} files with $matches matches not shown. $NARROW_ADVICE]")
            }
            append(footer)
        }.trimEnd()
    }

    private fun notes(lines: List<String>, maxChars: Int): String =
        ToolResultCompression.headTailTruncate(lines.joinToString("\n"), maxChars / 4)

    private fun clip(line: String): String =
        if (line.length <= MAX_HIT_LINE_CHARS) line else line.take(MAX_HIT_LINE_CHARS) + "..."
}
