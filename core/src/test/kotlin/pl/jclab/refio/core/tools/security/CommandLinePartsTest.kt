package pl.jclab.refio.core.tools.security

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A chained line is judged command by command only when the split is certain; otherwise it asks. */
class CommandLinePartsTest {

    private fun split(command: String) = CommandLineParts.split(command, windows = false)

    @Test
    fun `a chain gives each of its commands`() {
        assertEquals(listOf("npm test"), split("npm test"))
        assertEquals(listOf("cd app", "npm test", "tail -5"), split("cd app && npm test | tail -5"))
        assertEquals(listOf("cat a", "cat b", "true"), split("cat a; cat b || true;"))
        assertEquals(listOf("cat a", "cat b"), split("cat a |\n\n cat b\n"))
    }

    @Test
    fun `a comment at the end stays with its command`() {
        assertEquals(listOf("cd src", "ls # list the files"), split("cd src && ls # list the files"))
        assertEquals(listOf("ls a#b"), split("ls a#b"))
    }

    @Test
    fun `an operator in quotes or behind a backslash is text`() {
        assertEquals(listOf("rg \"a|b\" src", "wc -l"), split("rg \"a|b\" src | wc -l"))
        assertEquals(listOf("rg 'a;b' src"), split("rg 'a;b' src"))
        assertEquals(listOf("rg a\\|b src"), split("rg a\\|b src"))
        assertEquals(listOf("rg \"say \\\"x\\\"; y\""), split("rg \"say \\\"x\\\"; y\""))
    }

    @Test
    fun `output joined or thrown away is not part of the command`() {
        assertEquals(listOf("npm test"), split("npm test 2>&1"))
        assertEquals(listOf("npm test", "tail"), split("npm test 2>&1 | tail"))
        assertEquals(listOf("ls x"), split("ls x 2>/dev/null"))
        assertEquals(listOf("ls x"), split("ls x >/dev/null 2>&1"))
        assertEquals(listOf("ls x"), split("ls x &> /dev/null"))
        assertEquals(listOf("ls x", "wc"), split("ls x &>/dev/null | wc"))
        assertEquals(listOf("cat"), split("cat </dev/null"))
        assertEquals(listOf("ls dir2"), split("ls dir2>/dev/null"), "the digit belongs to the name")
        assertEquals(listOf("cat a\\ 2"), split("cat a\\ 2>/dev/null"), "the blank before the digit is part of the name")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "ls > out.txt", "ls >> out.txt", "ls 2> err.txt", "ls > /dev/nullx", "ls > /dev/null/../x", "cat < in.txt", "cat <<EOF\nx\nEOF",
            "cat <<< x", "cat <(ls)", "ls >&out.txt", "ls >&3", "ls &>/dev/null rm x", "ls &>> /dev/null rm x", "ls &>/dev/null 2>x", "ls &", "ls & rm x", "ls |& sh", "ls \$(rm x)", "ls `rm x`", "ls \"\$(rm x)\"",
            "ls # it's\nrm x # it's", "ls # a; rm x", "ls # it's", "ls \$'\\'' ; rm x # '", "(rm x)", "ls () (rm x); ls", "ls \\\nrm", "ls 'a\nb'", "ls 'open", "ls \"open", "ls\rrm x", "ls &&", "ls |", "&& ls", "; ls", "ls ;; ls", "", "  ",
        ],
    )
    fun `a line that writes a file, substitutes or is not read for certain is not split`(command: String) {
        assertNull(split(command), command)
    }

    @Test
    fun `on Windows a line with an operator is never split`() {
        assertEquals(listOf("npm test"), CommandLineParts.split("npm test", windows = true))
        assertNull(CommandLineParts.split("npm test 2>&1", windows = true))
        assertNull(CommandLineParts.split("npm test; ls", windows = true))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "nohup npm test", "time npm test", "time -p npm test", "nice npm test", "nice -n 10 npm test", "nice -10 npm test",
            "timeout 60 npm test", "timeout 1.5m npm test", "timeout -k 5 60s npm test", "timeout -s KILL 60 npm test",
            "timeout --preserve-status --signal=TERM 60 npm test", "stdbuf -oL npm test", "stdbuf -oL -e0 npm test",
            "nohup nice -n 5 timeout 60 npm test",
        ],
    )
    fun `a program that only changes how the command runs is taken off`(command: String) {
        assertEquals("npm test", CommandLineParts.stripWrappers(command))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "env A=1 npm test", "sudo npm test", "xargs npm test", "timeout npm test", "timeout --help", "timeout 60 -x npm", "nohup \$CMD test",
            "nohup \"\$CMD\" test", "nohup `x` test", "nice --adjustment=5 npm test", "nohup", "timeline test", "nohupx npm test",
        ],
    )
    fun `any other program in front stays`(command: String) {
        assertEquals(command, CommandLineParts.stripWrappers(command))
    }
}
