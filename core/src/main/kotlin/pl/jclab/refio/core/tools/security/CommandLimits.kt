package pl.jclab.refio.core.tools.security

/**
 * Execution limits for terminal/background commands.
 */
data class CommandLimits(
    /**
     * Default execution timeout in seconds.
     */
    val timeoutSeconds: Long = 120,

    /**
     * Maximum captured output size in characters (stdout+stderr combined).
     */
    val maxOutputSize: Int = 200_000
) {
    companion object {
        val DEFAULT = CommandLimits()

        val STRICT = CommandLimits(
            timeoutSeconds = 30,
            maxOutputSize = 50_000
        )
    }
}

/**
 * Captures command output up to [maxChars], keeping its beginning and its end.
 *
 * A long build prints its errors last, so output over the limit keeps the first 40% and the last
 * 60% of [maxChars] with one marker between them, instead of only the beginning. Memory stays
 * bounded while the output streams in: the tail is trimmed whenever it grows past twice its size.
 */
class HeadTailOutputBuffer(private val maxChars: Int) {
    init {
        require(maxChars > 0) { "maxChars must be positive: $maxChars" }
    }

    private val headCap = maxChars * 2 / 5
    private val tailCap = maxChars - headCap
    private val head = StringBuilder()
    private val tail = StringBuilder()

    /** Characters received so far, including the ones cut from the middle. */
    var totalChars: Long = 0
        private set

    val isTruncated: Boolean get() = totalChars > maxChars

    fun append(chars: CharArray, offset: Int, length: Int) {
        if (length <= 0) return
        totalChars += length
        val toHead = minOf(length, headCap - head.length).coerceAtLeast(0)
        head.append(chars, offset, toHead)
        if (toHead < length) {
            tail.append(chars, offset + toHead, length - toHead)
            if (tail.length > tailCap * 2) tail.delete(0, tail.length - tailCap)
        }
    }

    fun append(text: String) = append(text.toCharArray(), 0, text.length)

    fun text(): String {
        if (!isTruncated) return head.toString() + tail.toString()
        val omitted = totalChars - headCap - tailCap
        return head.toString() +
            "\n\n... ($omitted characters cut from the middle of the output; " +
            "showing the first $headCap and the last $tailCap of $totalChars) ...\n\n" +
            tail.substring(tail.length - tailCap)
    }

    companion object {
        /** [text] cut to [maxChars] the same way as streamed output. */
        fun cut(text: String, maxChars: Int): String =
            HeadTailOutputBuffer(maxChars).apply { append(text) }.text()
    }
}
