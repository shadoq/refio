package pl.jclab.refio.core.tools.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A long build prints its errors at the end. Output over the limit keeps its first 40% and its
 * last 60% with one marker between them, so the error survives the cut.
 */
class HeadTailOutputBufferTest {

    private fun marker(omitted: Long, total: Long, head: Int, tail: Int) =
        "\n\n... ($omitted characters cut from the middle of the output; " +
            "showing the first $head and the last $tail of $total) ...\n\n"

    @Test
    fun `output at the limit is kept whole`() {
        val buffer = HeadTailOutputBuffer(10)
        buffer.append("0123456789")

        assertEquals("0123456789", buffer.text())
        assertFalse(buffer.isTruncated)
        assertEquals(10L, buffer.totalChars)
    }

    @Test
    fun `one character over the limit cuts one from the middle`() {
        // limit 10: head 4 (40%), tail 6; 11 chars -> "0123" + marker + last 6 of "0123456789A"
        val buffer = HeadTailOutputBuffer(10)
        buffer.append("0123456789A")

        assertEquals("0123" + marker(1, 11, 4, 6) + "56789A", buffer.text())
        assertTrue(buffer.isTruncated)
        assertEquals(11L, buffer.totalChars)
    }

    @Test
    fun `the end of a long output survives`() {
        val output = "BUILD START\n" + "compiling module\n".repeat(1000) + "error: unresolved reference foo\n"
        val cut = HeadTailOutputBuffer.cut(output, 200)

        assertTrue(cut.startsWith("BUILD START\n"))
        assertTrue(cut.endsWith("error: unresolved reference foo\n"))
        assertTrue(cut.contains("characters cut from the middle of the output"))
    }

    @Test
    fun `output read in small chunks is cut the same as output read at once`() {
        val output = (1..5000).joinToString("\n") { "line $it" }
        val chunked = HeadTailOutputBuffer(1000)
        output.chunked(7).forEach { chunk -> chunked.append(chunk.toCharArray(), 0, chunk.length) }

        assertEquals(HeadTailOutputBuffer.cut(output, 1000), chunked.text())
        assertEquals(output.length.toLong(), chunked.totalChars)
    }

    @Test
    fun `cut leaves short output untouched`() {
        assertEquals("ok\n", HeadTailOutputBuffer.cut("ok\n", 10))
        assertEquals("", HeadTailOutputBuffer.cut("", 10))
    }
}
