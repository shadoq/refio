package pl.jclab.refio.core.services.turn

import pl.jclab.refio.core.tools.DiffUtils
import java.util.concurrent.ConcurrentHashMap

/** Editor-owned subscription. CLI and unattended turns retain no file text. */
class ReviewSession {
    data class File(val path: String, val original: String, val expected: String, val ranges: List<DiffUtils.ReviewRange>)
    private val files = linkedMapOf<String, File>()


    @Synchronized fun record(path: String, before: String, after: String) {
        if (before == after) return
        val prev = files[path]?.takeIf { it.expected == before }
        if (prev == null) files.remove(path)
        if (files.size >= 24 && prev == null) return
        val original = prev?.original ?: before
        val ranges = DiffUtils.reviewRanges(original, after)
        if (ranges.isEmpty()) files.remove(path)
        else files[path] = File(path, original, after, ranges)
    }

    @Synchronized fun pending() = files.values.toList()
    @Synchronized fun decide(file: File, index: Int, reject: Boolean, edit: (String) -> Boolean): Boolean {
        if (files[file.path] !== file) return false
        val range = file.ranges.getOrNull(index) ?: return false
        val expected = if (reject) file.expected.replaceRange(range.start, range.end, range.removed) else file.expected
        if (!edit(expected)) return false
        val delta = expected.length - file.expected.length
        val remaining = file.ranges.mapIndexedNotNull { n, item ->
            when {
                n == index -> null
                n < index -> item
                else -> item.copy(start = item.start + delta, end = item.end + delta)
            }
        }
        if (remaining.isEmpty()) files.remove(file.path)
        else {
            val baseline = remaining.asReversed().fold(expected) { text, pending ->
                text.replaceRange(pending.start, pending.end, pending.removed)
            }
            files[file.path] = file.copy(original = baseline, expected = expected, ranges = remaining)
        }
        return true
    }

    companion object {
        private val sessions = ConcurrentHashMap<String, ReviewSession>()
        fun observe(id: String) = sessions.computeIfAbsent(id) { ReviewSession() }
        fun release(id: String) { sessions.remove(id) }
        internal fun current(id: String) = sessions[id]
    }
}
