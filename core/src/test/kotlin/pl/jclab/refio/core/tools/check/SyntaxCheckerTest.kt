package pl.jclab.refio.core.tools.check

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.api.Test
import java.util.stream.Stream

class SyntaxCheckerTest {

    private val checker = SyntaxChecker()

    @ParameterizedTest(name = "{0}: valid file is clean, broken file fails at line {3}")
    @MethodSource("languages")
    fun `finds a syntax error on the right line and passes valid code`(file: String, valid: String, broken: String, errorLine: Int) {
        val clean = checker.check(file, valid)
        assertEquals(CheckStatus.CLEAN, clean.status, "valid $file reported: ${clean.problems}")

        val result = checker.check(file, broken)
        assertEquals(CheckStatus.ERRORS, result.status)
        assertEquals(errorLine, result.problems.first().line, "problems: ${result.problems}")
        assertEquals(file, result.problems.first().file)
    }

    @Test
    fun `an error inside an inline script is reported with the line number of the html page`() {
        val page = """
            <!DOCTYPE html>
            <html><body>
            <canvas id="c"></canvas>
            <script>
            const x = 1;
            function loop( {
            }
            </script>
            </body></html>
        """.trimIndent()

        val result = checker.check("game.html", page)

        assertEquals(CheckStatus.ERRORS, result.status)
        assertEquals(6, result.problems.first().line, "problems: ${result.problems}")
    }

    @Test
    fun `an error inside an inline style is reported`() {
        val page = "<html><head>\n<style>\nbody { color: red;\n</style></head><body></body></html>"

        val result = checker.check("page.html", page)

        assertEquals(CheckStatus.ERRORS, result.status)
    }

    @Test
    fun `shader and json script blocks are not parsed as javascript`() {
        val page = """
            <html><body>
            <script type="x-shader/x-fragment">void main() { gl_FragColor = vec4(1.0); }</script>
            <script type="application/json">{"a": 1}</script>
            <script type="module">import { a } from './a.js'; class Game { #s = 0; async run() { await a?.b ?? 1; } }</script>
            </body></html>
        """.trimIndent()

        val result = checker.check("page.html", page)

        assertEquals(CheckStatus.CLEAN, result.status, "problems: ${result.problems}")
    }

    @Test
    fun `kotlin and unknown files are not checked rather than called clean`() {
        assertEquals(CheckStatus.NOT_CHECKED, checker.check("Main.kt", "fun main() {").status)
        assertEquals(CheckStatus.NOT_CHECKED, checker.check("notes.txt", "anything").status)
    }

    @Test
    fun `c parser findings carry a note that the compiler is authoritative`() {
        val result = checker.check("main.c", "int main() { return 0 }")

        assertEquals(CheckStatus.ERRORS, result.status)
        assertTrue(result.note!!.contains("compiler"))
    }

    companion object {
        @JvmStatic
        fun languages(): Stream<Arguments> = Stream.of(
            Arguments.of("app.js", "class A { #x = 1; async f() { return this.#x ?? 0; } }\n", "const a = [1, 2;\nconst b = 3;\n", 1),
            Arguments.of("app.ts", "const x: number = 1;\nexport function f(a: string): string { return a; }\n", "const x: number = 1;\nconst y: number = ;\n", 2),
            Arguments.of("style.css", "a { color: red; }\n", "a { color: red; }\nb { color: \n", 2),
            Arguments.of("Main.java", "class Main { void f() { int x = 1; } }\n", "class Main {\n  void f() { int x = 1 }\n}\n", 2),
            Arguments.of("main.c", "int main(void) { return 0; }\n", "int main(void) {\n  return 0\n}\n", 2),
            Arguments.of("main.cpp", "#include <vector>\nint main() { std::vector<int> v; return 0; }\n", "int main() {\n  int x = 1\n  return x;\n}\n", 2),
            Arguments.of("main.rs", "fn main() { let x = 1; println!(\"{}\", x); }\n", "fn main() {\n    let x = 1\n    let y = 2;\n}\n", 2),
            Arguments.of("main.go", "package main\n\nfunc main() { x := 1; _ = x }\n", "package main\n\nfunc main() { x := }\n", 3),
            Arguments.of("app.py", "def f(x):\n    return x\n", "def f(x)\n    return x\n", 1),
        )
    }
}
