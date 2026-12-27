package pl.jclab.refio.ui.execution

import pl.jclab.refio.core.services.turn.ApprovalText
import pl.jclab.refio.core.tools.DiffUtils

/** The lines the review panel draws for one edit: what was removed, then what was put in its place. */
internal object ReviewDiff {

    enum class Kind(val sign: String) { REMOVED("- "), ADDED("+ "), NOTE("  ") }

    data class Line(val kind: Kind, val text: String) {
        override fun toString() = kind.sign + text
    }

    /** At most [maxPerSide] lines of each side; a cut side ends with a note that says how much is missing. */
    fun lines(range: DiffUtils.ReviewRange, maxPerSide: Int = MAX_PER_SIDE): List<Line> =
        side(range.removed, Kind.REMOVED, maxPerSide) + side(range.inserted, Kind.ADDED, maxPerSide)

    fun count(text: String): Int = split(text).size

    private fun side(text: String, kind: Kind, max: Int): List<Line> {
        val all = split(text)
        val shown = all.take(max).map { line ->
            Line(kind, ApprovalText.visible(if (line.length > MAX_LINE) line.take(MAX_LINE) + "…" else line))
        }
        val hidden = all.size - shown.size
        return if (hidden == 0) shown else shown + Line(Kind.NOTE, "… $hidden more lines, open the file to see them")
    }

    private fun split(text: String): List<String> =
        if (text.isEmpty()) emptyList() else text.replace("\r\n", "\n").removeSuffix("\n").split("\n")

    private const val MAX_PER_SIDE = 100
    private const val MAX_LINE = 1000
}
