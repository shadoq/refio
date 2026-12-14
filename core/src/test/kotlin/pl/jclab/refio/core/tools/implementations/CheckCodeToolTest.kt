package pl.jclab.refio.core.tools.implementations

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.services.turn.VerificationCommandRunner
import pl.jclab.refio.core.services.turn.VerificationExecution
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.check.BrowserPageChecker
import pl.jclab.refio.core.tools.check.ToolchainChecker
import pl.jclab.refio.core.tools.security.CommandRuleDefaults
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

class CheckCodeToolTest {

    @TempDir
    lateinit var root: Path

    private fun tool(
        onPath: Set<String> = emptySet(),
        reply: (String) -> VerificationExecution = { VerificationExecution(0, "") },
    ): CheckCodeTool {
        val runner = object : VerificationCommandRunner {
            override fun run(command: String, workingDir: File, timeoutSeconds: Int) = reply(command)
        }
        return CheckCodeTool(
            projectRoot = root,
            sandbox = PathSandbox(root),
            // No browser in these tests: they are about the report, not the page run.
            browserChecker = BrowserPageChecker(root, findBrowser = { null }),
            toolchainChecker = ToolchainChecker(root, CommandRuleDefaults.createDefaultMatcher(), runner, isOnPath = { it in onPath }),
        )
    }

    private fun write(name: String, text: String) = Files.writeString(root.resolve(name), text)

    private fun run(tool: CheckCodeTool, vararg paths: String) = runBlocking {
        tool.execute(mapOf("paths" to paths.toList(), ToolInternalParams.MODE to "AGENT"))
    }

    @Test
    fun `a syntax error is reported as ERRORS with file and line`() {
        write("app.js", "const a = 1;\nconst b = [1, 2;\n")

        val result = run(tool(), "app.js")

        assertTrue(result.success)
        assertTrue(result.output!!.startsWith("ERRORS"), result.output)
        assertTrue(result.output!!.contains("app.js:2:"), result.output)
        assertEquals("ERRORS", result.metadata?.get("check_status"))
    }

    @Test
    fun `a file no step could check is never reported as clean`() {
        write("Main.kt", "fun main() {}")

        val result = run(tool(onPath = emptySet()), "Main.kt")

        assertTrue(result.output!!.startsWith("NOT FULLY CHECKED"), result.output)
        assertTrue(result.output!!.contains("Main.kt"))
        assertFalse(result.output!!.contains("CLEAN"))
    }

    @Test
    fun `a page checked only for syntax says the browser step did not run`() {
        write("index.html", "<!DOCTYPE html><html><body><script>let a = 1;</script></body></html>")

        val result = run(tool(), "index.html")

        assertTrue(result.output!!.startsWith("CLEAN"), result.output)
        assertTrue(result.output!!.contains("browser: not checked"), result.output)
    }

    @Test
    fun `the compiler overrides the parser for c files, which macros can confuse`() {
        write("main.c", "#define BEGIN {\nint main() BEGIN return 0; }\n")

        val result = run(tool(onPath = setOf("gcc")), "main.c")

        assertTrue(result.output!!.startsWith("CLEAN"), result.output)
        assertTrue(result.output!!.contains("parser findings dropped"), result.output)
    }

    @Test
    fun `compiler errors are reported`() {
        write("main.c", "int main() { return x; }\n")

        val result = run(tool(onPath = setOf("gcc")) { VerificationExecution(1, "main.c:1:21: error: 'x' undeclared") }, "main.c")

        assertTrue(result.output!!.startsWith("ERRORS"), result.output)
        assertTrue(result.output!!.contains("'x' undeclared"), result.output)
    }

    @Test
    fun `without a known mode the compiler is not run, so a plan turn cannot build`() {
        write("main.c", "int main() { return x; }\n")
        var commands = 0
        val tool = tool(onPath = setOf("gcc")) { commands++; VerificationExecution(1, "main.c:1:21: error") }

        val result = runBlocking { tool.execute(mapOf("paths" to listOf("main.c"))) }

        assertEquals(0, commands)
        assertTrue(result.output!!.contains("only in AGENT mode"), result.output)
    }

    @Test
    fun `a folder expands to the files it contains and skips build output`() {
        Files.createDirectories(root.resolve("src"))
        Files.createDirectories(root.resolve("node_modules/lib"))
        Files.writeString(root.resolve("src/a.js"), "const a = 1;")
        Files.writeString(root.resolve("node_modules/lib/b.js"), "const b = [;")

        val result = run(tool(onPath = emptySet()), "src")

        assertTrue(result.output!!.contains("src/a.js"), result.output)
        assertFalse(result.output!!.contains("b.js"), result.output)
    }

    @Test
    fun `paths sent as a json string are accepted`() {
        write("a.py", "x = 1\n")

        val result = runBlocking { tool().execute(mapOf("paths" to "[\"a.py\"]")) }

        assertTrue(result.output!!.contains("a.py"), result.output)
    }

    @Test
    fun `a path outside the project is refused`() {
        val result = runBlocking { tool().execute(mapOf("paths" to listOf("../outside.js"))) }

        assertFalse(result.success)
    }
}
