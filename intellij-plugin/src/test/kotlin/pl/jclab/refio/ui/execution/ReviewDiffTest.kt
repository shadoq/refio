package pl.jclab.refio.ui.execution

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.tools.DiffUtils
import kotlin.test.assertEquals

/** The user accepts or rejects what these lines say, so each one must show which side it belongs to. */
class ReviewDiffTest {

    private fun shown(removed: String, inserted: String, max: Int = 100) =
        ReviewDiff.lines(DiffUtils.ReviewRange(0, inserted.length, removed, inserted), max).map { it.toString() }

    @Test
    fun `every line of a multi-line edit carries its own sign`() {
        assertEquals(listOf("- a", "- b", "+ c", "+ ", "+ d"), shown("a\r\nb\r\n", "c\n\nd\n"))
    }

    @Test
    fun `an edit that only adds or only removes shows one side`() {
        assertEquals(listOf("+ new"), shown("", "new\n"))
        assertEquals(listOf("- old"), shown("old", ""))
    }

    @Test
    fun `a long edit says how many lines are not shown`() {
        assertEquals(
            listOf("- x", "+ 1", "+ 2", "  … 3 more lines, open the file to see them"),
            shown("x\n", "1\n2\n3\n4\n5\n", max = 2)
        )
    }

    @Test
    fun `characters that would hide text are shown as codes`() {
        assertEquals(listOf("+ a\\u202eb"), shown("", "a\u202eb\n"))
    }
}
