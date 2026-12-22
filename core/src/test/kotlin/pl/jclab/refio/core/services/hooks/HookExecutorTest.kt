package pl.jclab.refio.core.services.hooks

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.TimeUnit

class HookExecutorTest {

    private val isWindows = System.getProperty("os.name").lowercase().contains("win")

    @Test
    fun `runCommand executes shell command with variable substitution`(@TempDir tempDir: Path) = runBlocking<Unit> {
        val logFile = tempDir.resolve("hook.log")
        val executor = HookExecutor()

        val result = executor.runCommand(
            command = "echo tool={toolName} >> \"${logFile.toAbsolutePath()}\"",
            variables = mapOf("toolName" to "code_editing"),
            timeoutMs = 5000
        )

        assertTrue(result.success, "Command should succeed: ${result.error}")
        val content = logFile.toFile().readText()
        assertTrue(content.contains("tool=code_editing"), "Variable should be substituted. Got: $content")
    }

    @Test
    fun `runCommand returns failure on timeout`() = runBlocking<Unit> {
        val executor = HookExecutor()

        val result = executor.runCommand(
            command = if (isWindows) "ping -n 10 127.0.0.1" else "sleep 10",
            variables = emptyMap(),
            timeoutMs = 500
        )

        assertFalse(result.success)
        assertTrue(result.error?.contains("Timeout") == true)
    }

    @Test
    fun `runCommand substitutes multiple variables`() = runBlocking<Unit> {
        val executor = HookExecutor()

        val result = executor.runCommand(
            command = "echo {taskId}-{mode}-{toolName}",
            variables = mapOf("taskId" to "t1", "mode" to "AGENT", "toolName" to "read_file"),
            timeoutMs = 5000
        )

        assertTrue(result.success)
        assertTrue(result.output?.contains("t1-AGENT-read_file") == true, "Got: ${result.output}")
    }

    @Test
    fun `notify calls callback with substituted message`() {
        val executor = HookExecutor()
        var received: String? = null

        executor.notify(
            message = "Agent {agentName} completed with {iterations} iterations",
            variables = mapOf("agentName" to "code-reviewer", "iterations" to "5"),
            callback = { received = it }
        )

        assertEquals("Agent code-reviewer completed with 5 iterations", received)
    }

    @Test
    fun `a substituted value with shell syntax stays one argument`(@TempDir tempDir: Path) = runBlocking<Unit> {
        assumeFalse(isWindows, "POSIX quoting")
        val outFile = tempDir.resolve("arg.txt")
        val marker = tempDir.resolve("injected")
        val hostile = "x'; touch ${marker.toAbsolutePath()}; echo 'y \$HOME `id`"

        val result = HookExecutor().runCommand(
            command = "printf '%s' {value} > \"${outFile.toAbsolutePath()}\"",
            variables = mapOf("value" to hostile),
            timeoutMs = 5000
        )

        assertTrue(result.success, "Command should succeed: ${result.error}")
        assertEquals(hostile, outFile.toFile().readText())
        assertFalse(marker.toFile().exists(), "The value must not run as a command")
    }

    @Test
    fun `a value containing another placeholder is not expanded again`() = runBlocking<Unit> {
        assumeFalse(isWindows, "POSIX quoting")
        val result = HookExecutor().runCommand(
            command = "printf '%s|%s' {a} {b}",
            variables = mapOf("a" to "{b}", "b" to "second"),
            timeoutMs = 5000
        )

        assertEquals("{b}|second", result.output)
    }

    @Test
    fun `the payload reaches the command on stdin`(@TempDir tempDir: Path) = runBlocking<Unit> {
        assumeFalse(isWindows, "uses cat")
        val outFile = tempDir.resolve("stdin.json")
        val payload = """{"event":"before_tool","toolName":"read_file"}"""

        val result = HookExecutor().runCommand(
            command = "cat > \"${outFile.toAbsolutePath()}\"",
            variables = emptyMap(),
            timeoutMs = 5000,
            stdin = payload
        )

        assertTrue(result.success, "Command should succeed: ${result.error}")
        assertEquals(payload, outFile.toFile().readText())
    }

    @Test
    fun `the command runs in the project root with REFIO variables set`(@TempDir tempDir: Path) = runBlocking<Unit> {
        assumeFalse(isWindows, "uses pwd")
        val result = HookExecutor(workingDir = tempDir).runCommand(
            command = "pwd; echo \"\$REFIO_PROJECT_DIR|\$REFIO_EVENT\"",
            variables = emptyMap(),
            timeoutMs = 5000,
            environment = mapOf("REFIO_EVENT" to "before_tool")
        )

        val lines = result.output.orEmpty().lines()
        assertEquals(tempDir.toRealPath().toString(), Path.of(lines[0]).toRealPath().toString())
        assertEquals("${tempDir.toAbsolutePath()}|before_tool", lines[1])
    }

    @Test
    fun `runCommand exposes the exit code and stderr`() = runBlocking<Unit> {
        val result = HookExecutor().runCommand(
            command = "echo denied 1>&2 && exit 3",
            variables = emptyMap(),
            timeoutMs = 5000
        )

        assertFalse(result.success)
        assertEquals(3, result.exitCode)
        assertEquals("denied", result.stderr)
    }

    @Test
    fun `a timed out hook leaves no child process behind`(@TempDir tempDir: Path) = runBlocking<Unit> {
        assumeFalse(isWindows, "POSIX background jobs; on Windows the process tree is killed the same way but not tested here")
        val pidFile = tempDir.resolve("child.pid")

        val result = HookExecutor().runCommand(
            command = "sleep 60 & echo \$! > \"${pidFile.toAbsolutePath()}\"; sleep 60",
            variables = emptyMap(),
            timeoutMs = 500
        )

        assertTrue(result.timedOut)
        val child = ProcessHandle.of(pidFile.toFile().readText().trim().toLong())
        child.ifPresent { runCatching { it.onExit().get(5, TimeUnit.SECONDS) } }
        assertFalse(child.map { it.isAlive }.orElse(false), "The background sleep must be killed with the hook")
    }

    @Test
    fun `output larger than the cap is cut and does not hang the hook`() = runBlocking<Unit> {
        assumeFalse(isWindows, "uses head and tr")
        // Four times the cap: a reader that stopped at the cap would leave the writer blocked on a full pipe.
        val size = HookExecutor.MAX_OUTPUT_BYTES * 4

        val result = HookExecutor().runCommand(
            command = "head -c $size /dev/zero | tr '\\0' a",
            variables = emptyMap(),
            timeoutMs = 10_000
        )

        assertTrue(result.success, "Command should finish: ${result.error}")
        assertFalse(result.timedOut)
        assertTrue(result.outputTruncated)
        assertEquals(HookExecutor.MAX_OUTPUT_BYTES, result.output?.length)
    }
}
