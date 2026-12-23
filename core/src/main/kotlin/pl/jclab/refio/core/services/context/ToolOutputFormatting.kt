package pl.jclab.refio.core.services.context

import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.ChatMessage
import pl.jclab.refio.core.services.ConfigService

/** Select the tool output the model sees. Persistence keeps the full result separately. */
internal object ToolOutputFormatting {
    val defaultLimit get() = ConfigKeys.TOOL_SUMMARY_PREVIEW_CHARS.default

    fun limit(config: ConfigService?, taskId: String? = null): Int =
        config?.getTyped(ConfigKeys.TOOL_SUMMARY_PREVIEW_CHARS, taskId)?.takeIf { it > 0 } ?: defaultLimit

    private val diagnosticTools = setOf("run_code", "run_terminal_command", "http_request", "check_code")
    fun isDiagnosticTool(name: String) = name.lowercase() in diagnosticTools

    /** Shared by the history renderer, its budget estimate and the fallback turn builder. */
    fun conversationContent(msg: ChatMessage, limit: Int): String {
        val body = msg.content.ifBlank { msg.rawOutput?.takeIf { it.isNotBlank() } ?: "(empty tool result)" }
        // Structured summaries and delegated reports have their own budgets.
        return DiffCompressor.compress(if (msg.isSummarized) body else preview(body, limit), msg.subtaskId)
    }

    // Prefer a concrete cause over a generic "FAILED" or the command's exit banner.
    private val diagnostics = listOf(
        Regex("""(?i)AssertionError\b|Caused by:|\bexpected\s*[:<]|\bactual\s*[:<]|\b(?:Type|Value|Key|Index|Runtime|Syntax|Reference)Error:"""),
        Regex("""(?im)^e: |: error:|\berror(?:\s+[A-Z]+\d+)?:|\[ERROR]|\b[\w.]{0,120}exception:|unresolved reference"""),
        Regex("""(?im)^FAIL(?:ED)?[: ]|^not ok |^Traceback \(|^Tests run:|^Tests:|^Recovery:|^Next steps:""")
    )

    /**
     * Keep literal excerpts in source order. The middle of a test log often has the only
     * assertion, followed by thousands of lines of successful tests or cleanup.
     */
    fun preview(text: String, limit: Int = defaultLimit): String {
        if (text.length <= limit) return text
        if (limit < 512) return ToolResultCompression.headTailTruncate(text, limit)
        val edge = limit / 4
        val anchors = mutableListOf<Int>()
        search@ for (pattern in diagnostics) {
            for (hit in pattern.findAll(text, edge)) {
                val pos = hit.range.first
                if (pos >= text.length - edge) break
                if (anchors.none { kotlin.math.abs(it - pos) < limit / 8 }) anchors.add(pos)
                if (anchors.size == 2) break@search
            }
        }
        if (anchors.isEmpty()) return ToolResultCompression.headTailTruncate(text, limit)

        // Reserve room for an omission marker between each pair of excerpts.
        val window = (limit - 2 * edge - 40 * (anchors.size + 1)) / anchors.size
        return buildString {
            var end = 0
            fun excerpt(start: Int, stop: Int) {
                val from = if (text[start].isLowSurrogate()) start + 1 else start
                val to = if (text[stop - 1].isHighSurrogate()) stop - 1 else stop
                if (from > end) append("\n... [${from - end} chars omitted] ...\n")
                if (to > end) append(text, maxOf(end, from), to)
                end = maxOf(end, to)
            }
            excerpt(0, edge)
            for (pos in anchors.sorted()) {
                val start = pos - window / 3
                excerpt(start, start + minOf(window, text.length - start))
            }
            excerpt(text.length - edge, text.length)
        }
    }
}
