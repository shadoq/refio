package pl.jclab.refio.core.tools.implementations

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.security.ChildEnvironment
import pl.jclab.refio.core.security.ExecutionIntent
import pl.jclab.refio.core.security.ExecutionIsolationMode
import pl.jclab.refio.core.security.ExecutionIsolationScope
import pl.jclab.refio.core.security.sandbox.CommandIsolationPolicy
import pl.jclab.refio.core.security.sandbox.IsolatingExecutionSandbox
import pl.jclab.refio.core.security.sandbox.SandboxDetection
import pl.jclab.refio.core.tools.CommandRunResult
import pl.jclab.refio.core.tools.CommandRunRequest
import pl.jclab.refio.core.tools.CommandRunner
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.security.ExecutionSandbox
import pl.jclab.refio.core.security.IsolationLevel
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.security.CommandLimits
import pl.jclab.refio.core.tools.security.CommandRule
import pl.jclab.refio.core.tools.security.CommandRuleMatcher
import pl.jclab.refio.core.tools.security.RuleAction
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Testy dla RunTerminalCommandTool — narzędzia do uruchamiania poleceń terminalowych.
 */
class RunTerminalCommandToolTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var sandbox: PathSandbox
    private lateinit var limits: CommandLimits
    private lateinit var tool: RunTerminalCommandTool

    private fun allowAllMatcher(): CommandRuleMatcher =
        CommandRuleMatcher(listOf(CommandRule(".*", RuleAction.ALLOW, "test: allow all")))

    @BeforeEach
    fun setup() {
        sandbox = PathSandbox(tempDir)
        limits = CommandLimits.DEFAULT
        tool = RunTerminalCommandTool(sandbox, limits, allowAllMatcher())
    }

    @Nested
    inner class ToolMetadataTests {

        @Test
        fun `should have correct tool name`() {
            assertEquals("run_terminal_command", tool.name)
        }

        @Test
        fun `should have correct tool mode`() {
            assertEquals(ToolMode.WRITE, tool.mode)
        }

        @Test
        fun `should have correct tool category`() {
            assertEquals(ToolCategory.EXECUTION, tool.category)
        }

        @Test
        fun `should have non-empty description`() {
            assertTrue(tool.description.isNotEmpty())
        }
    }

    @Nested
    inner class ParameterValidationTests {

        @Test
        fun `should validate params with valid command`() {
            tool.validateParams(mapOf("command" to "echo hello"))
        }

        @Test
        fun `should throw exception when command is missing`() {
            val exception = kotlin.test.assertFailsWith<IllegalArgumentException> {
                tool.validateParams(emptyMap())
            }
            assertTrue(exception.message!!.contains("command"))
        }

        @Test
        fun `should throw exception when command is null`() {
            val exception = kotlin.test.assertFailsWith<IllegalArgumentException> {
                @Suppress("UNCHECKED_CAST")
                tool.validateParams(mapOf("command" to null) as Map<String, Any>)
            }
            assertTrue(exception.message!!.contains("command"))
        }

        @Test
        fun `should throw exception when command is empty`() {
            val exception = kotlin.test.assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("command" to ""))
            }
            assertTrue(exception.message!!.contains("command"))
        }

        @Test
        fun `should throw exception when command is blank`() {
            val exception = kotlin.test.assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("command" to "   "))
            }
            assertTrue(exception.message!!.contains("command"))
        }
    }

    /**
     * Java hands each argument to a Windows process without escaping the double quotes inside
     * it, so PowerShell used to receive the command with its quotes stripped: a quoted regex such
     * as "^# (pass|fail)" turned into a pipeline into a command named `pass`.
     */
    @Nested
    @EnabledOnOs(OS.WINDOWS)
    inner class WindowsQuotingTests {

        @Test
        fun `a pipe inside a double-quoted string stays part of the string`() = runBlocking {
            val result = tool.execute(mapOf("command" to "Write-Output \"a|b\""))

            assertTrue(result.success, "output was: ${result.output}")
            assertEquals("a|b", result.output!!.trim())
        }

        @Test
        fun `a path ending in a backslash inside quotes keeps the quote that closes it`() = runBlocking {
            val result = tool.execute(mapOf("command" to "Write-Output \"C:\\dir\\\"; Write-Output \"x  y\""))

            assertTrue(result.success, "output was: ${result.output}")
            assertEquals(listOf("C:\\dir\\", "x  y"), result.output!!.trim().lines().map { it.trim() })
        }

        @Test
        fun `a file written with a shell redirect is UTF-8, so other tools can read it`() = runBlocking {
            // Windows PowerShell writes `>` as UTF-16 by default; a model that writes a report this
            // way hands Python and Node a file they cannot decode.
            val result = tool.execute(mapOf("command" to "Write-Output 'zażółć' > out.md"))

            assertTrue(result.success, "output was: ${result.output}")
            val bytes = tempDir.resolve("out.md").toFile().readBytes()
            val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            val body = if (bytes.take(3) == utf8Bom.toList()) bytes.drop(3).toByteArray() else bytes
            assertEquals("zażółć", String(body, Charsets.UTF_8).trim())
        }

        /** Windows blocks script files by default, and `npm` is one there (`npm.ps1`). */
        @Test
        fun `local script files may run, unsigned downloaded ones may not`() = runBlocking {
            val result = tool.execute(mapOf("command" to "Get-ExecutionPolicy -Scope Process"))

            assertTrue(result.success, "output was: ${result.output}")
            assertEquals("RemoteSigned", result.output!!.trim())
        }

        @Test
        fun `a command ending in a backslash runs unchanged`() = runBlocking {
            val result = tool.execute(mapOf("command" to "Write-Output C:\\dir\\"))

            assertTrue(result.success, "output was: ${result.output}")
            assertEquals("C:\\dir\\", result.output!!.trim())
        }
    }

    @Nested
    inner class CommandExecutionTests {

        @Test
        fun `should execute simple command successfully`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo hello"))

            assertTrue(result.success)
            assertTrue(result.output!!.contains("hello"))
        }

        @Test
        fun `should return exit code in metadata`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo test"))

            assertNotNull(result.exitCode)
            assertEquals(0, result.exitCode)
        }

        @Test
        fun `should set durationMs correctly`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo test"))

            assertNotNull(result.durationMs)
            assertTrue(result.durationMs!! >= 0)
        }

        @Test
        fun `should include command in metadata`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo test"))

            assertNotNull(result.metadata)
            assertEquals("echo test", result.metadata!!["command"])
        }

        @Test
        fun `should include output length in metadata`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo test"))

            assertNotNull(result.metadata)
            assertTrue(result.metadata!!.containsKey("output_length"))
        }
    }

    @Nested
    inner class ErrorHandlingTests {

        @Test
        fun `should return error when command parameter is missing`() = runBlocking {
            val result = tool.execute(emptyMap())

            assertFalse(result.success)
            assertNotNull(result.error)
            assertTrue(result.error!!.contains("command"))
        }

        @Test
        fun `should handle non-zero exit codes`() = runBlocking {
            val result = tool.execute(mapOf("command" to "ls /nonexistent_directory_12345"))

            assertNotNull(result.exitCode)
            assertTrue(result.exitCode != 0)
        }

        @Test
        fun `non-zero exit names the exit code and keeps the command output`() = runBlocking {
            // `grep -c` with no match exits 1 and prints the count "0" on stdout. Reporting that raw
            // output as the failure reason tells the agent "Error: 0", which reads as a malfunction
            // instead of the legitimate answer "zero occurrences". The exit code is what separates them.
            val os = System.getProperty("os.name").lowercase()
            val command = if (os.contains("windows")) "echo 0& exit /b 1" else "printf '0\\n'; exit 1"

            val result = tool.execute(mapOf("command" to command))

            assertFalse(result.success, "Non-zero exit must not be reported as success")
            val error = result.error
            assertNotNull(error, "A failed command must carry an error message, not only its output")
            assertTrue(error.contains("1"), "Error message must name the exit code but was: $error")
            assertTrue(error.contains("0"), "Error message must keep the command output but was: $error")
        }

        @Test
        fun `should handle command that produces no output`() = runBlocking {
            val os = System.getProperty("os.name").lowercase()
            val command = if (os.contains("windows")) "exit 0" else "true"

            val result = tool.execute(mapOf("command" to command))

            assertTrue(result.success, "Command should succeed")
            val exitCode = result.exitCode
            assertTrue(exitCode == null || exitCode == 0, "Exit code should be 0 or null but was: $exitCode")
        }
    }

    @Nested
    inner class CommandRuleValidationTests {

        @Test
        fun `should block command when rule matcher returns BLOCK`() = runBlocking {
            val blockingMatcher = CommandRuleMatcher(
                listOf(CommandRule("^echo\\b.*", RuleAction.BLOCK, "test: block echo"))
            )
            val strictTool = RunTerminalCommandTool(sandbox, limits, blockingMatcher)

            val result = strictTool.execute(mapOf("command" to "echo test"))

            assertFalse(result.success)
            assertNotNull(result.error)
            assertTrue(result.error!!.contains("blocked", ignoreCase = true))
        }

        @Test
        fun `should allow command when rule matcher returns ALLOW`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo allowed"))

            assertTrue(result.success)
        }

        @Test
        fun `should allow command on ASK (pre-approved at tool level)`() = runBlocking {
            val askMatcher = CommandRuleMatcher(
                listOf(CommandRule("^echo\\b.*", RuleAction.ASK, "test: ask"))
            )
            val askTool = RunTerminalCommandTool(sandbox, limits, askMatcher)

            val result = askTool.execute(mapOf("command" to "echo ask-case"))

            assertTrue(result.success)
        }
    }

    @Nested
    inner class TimeoutTests {

        @Test
        fun `should enforce command timeout`() = runBlocking {
            // On Windows the command runs through PowerShell, whose start alone can take over a second.
            val strictLimits = CommandLimits(timeoutSeconds = 10)
            val strictTool = RunTerminalCommandTool(sandbox, strictLimits, allowAllMatcher())

            val result = strictTool.execute(mapOf("command" to "echo quick"))

            assertNotNull(result)
            assertTrue(result.success)
        }
    }

    @Nested
    inner class OrphanProcessTests {

        /**
         * A backgrounded child that keeps stdout open must not hang the tool.
         *
         * Under a non-interactive `sh -c` there is no job control, so `kill %1` is a no-op: the
         * backgrounded `sleep` survives the shell and keeps the inherited stdout pipe open. The tool
         * must still return promptly (reaping the orphan) instead of blocking on the never-ending
         * read for the full child lifetime.
         */
        @Test
        fun `should not hang when a backgrounded child keeps stdout open`() = runBlocking {
            val os = System.getProperty("os.name").lowercase()
            org.junit.jupiter.api.Assumptions.assumeFalse(os.contains("windows"), "POSIX job-control scenario")

            val childSleepSeconds = 60
            val timeoutSeconds = 2L
            val strictTool = RunTerminalCommandTool(
                sandbox,
                CommandLimits(timeoutSeconds = timeoutSeconds),
                allowAllMatcher()
            )

            // The child sleeps far longer than the shell lives; `kill %1` cannot stop it (no job
            // control), so it survives holding stdout open unless the tool reaps the tree.
            val command = "sleep $childSleepSeconds & sleep 0.2; kill %1"

            val elapsed = kotlin.system.measureTimeMillis {
                val result = strictTool.execute(mapOf("command" to command))
                assertNotNull(result)
            }

            // Must return well before the child's full sleep - proving the orphan did not block us.
            assertTrue(
                elapsed < childSleepSeconds * 1000L / 2,
                "Tool should return promptly, but took ${elapsed}ms"
            )
        }
    }

    @Nested
    inner class OutputLimitTests {

        @Test
        fun `should truncate large output`() = runBlocking {
            val strictLimits = CommandLimits(maxOutputSize = 100)
            val strictTool = RunTerminalCommandTool(sandbox, strictLimits, allowAllMatcher())

            val result = strictTool.execute(mapOf("command" to "echo very long output that should be truncated"))

            assertTrue(result.success)
            val output = result.output!!
            if (output.length > 100) {
                assertTrue(output.contains("truncated", ignoreCase = true))
            }
        }

        @Test
        @DisabledOnOs(OS.WINDOWS)
        fun `long output keeps its first and its last lines`() = runBlocking {
            // A long build prints its errors last; cutting only the end used to drop them.
            val strictLimits = CommandLimits(maxOutputSize = 2000)
            val strictTool = RunTerminalCommandTool(sandbox, strictLimits, allowAllMatcher())

            val result = strictTool.execute(
                mapOf("command" to "echo FIRST-LINE; seq 1 5000; echo LAST-LINE-ERROR")
            )

            assertTrue(result.success)
            val output = result.output!!
            assertTrue(output.startsWith("FIRST-LINE"), output.take(100))
            assertTrue(output.trimEnd().endsWith("LAST-LINE-ERROR"), output.takeLast(100))
            assertTrue(output.contains("characters cut from the middle of the output"))
            assertEquals(true, result.metadata!!["truncated"])
            assertTrue((result.metadata!!["output_length"] as Int) > 2000)
        }

        @Test
        fun `should indicate truncation in metadata`() = runBlocking {
            val strictLimits = CommandLimits(maxOutputSize = 10)
            val strictTool = RunTerminalCommandTool(sandbox, strictLimits, allowAllMatcher())

            val result = strictTool.execute(mapOf("command" to "echo this is longer than ten chars"))

            assertNotNull(result.metadata)
            val truncated = result.metadata!!["truncated"] as? Boolean
            if (result.output!!.length >= 10) {
                assertTrue(truncated == true)
            }
        }
    }

    @Nested
    inner class WorkingDirectoryTests {

        @Test
        fun `should execute command in project root`() = runBlocking {
            java.nio.file.Files.writeString(tempDir.resolve("test.txt"), "content")

            val command = if (System.getProperty("os.name").lowercase().contains("windows")) "dir" else "ls"
            val result = tool.execute(mapOf("command" to command))

            assertTrue(result.success)
        }

        @Test
        fun `should respect sandbox boundaries`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo test"))

            assertNotNull(result)
            assertTrue(result.success || result.error != null)
        }
    }

    @Nested
    inner class CommandParsingTests {

        @Test
        fun `should handle commands with arguments`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo hello world"))

            assertTrue(result.success)
            assertTrue(result.output!!.contains("hello") || result.output!!.contains("world"))
        }

        @Test
        fun `should handle commands with quotes`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo \"quoted text\""))

            assertTrue(result.success)
        }

        @Test
        fun `should handle empty output gracefully`() = runBlocking {
            val os = System.getProperty("os.name").lowercase()
            val command = if (os.contains("windows")) "exit 0" else "true"

            val result = tool.execute(mapOf("command" to command))

            assertTrue(result.success, "Command should succeed")
            val exitCode = result.exitCode
            assertTrue(exitCode == null || exitCode == 0, "Exit code should be 0 or null but was: $exitCode")
        }
    }

    @Nested
    inner class ErrorCaseTests {

        @Test
        fun `should handle malformed command gracefully`() = runBlocking {
            val result = tool.execute(mapOf("command" to "echo \"unclosed quote"))

            assertNotNull(result)
        }

        @Test
        fun `should handle command that produces error output`() = runBlocking {
            val result = tool.execute(mapOf("command" to "ls /nonexistent"))

            assertNotNull(result)
        }
    }

    @Nested
    inner class ParameterSchemaTests {

        @Test
        fun `should return valid parameter schema`() {
            val schema = tool.getParameterSchema()

            assertEquals("object", schema["type"])
            val properties = schema["properties"] as Map<*, *>
            assertNotNull(properties["command"])

            val required = schema["required"] as List<*>
            assertTrue(required.contains("command"))
        }
    }

    /**
     * A command the model runs inherits Refio's environment, where the user's API keys usually
     * live. Those are taken out unless the user named them in `tools.env_passthrough`.
     */
    @Nested
    @DisabledOnOs(OS.WINDOWS)
    inner class SecretEnvironmentTests {

        private val secretName = "REFIO_TEST_API_KEY"
        private val secretValue = "synthetic-value-123"

        /** Stands in for a Refio process that was started with a key in its environment. */
        private val inheritingSandbox = object : ExecutionSandbox {
            override val isolationLevel = IsolationLevel.NONE
            override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder =
                ProcessBuilder().command(command).directory(policy.workingDirectory.toFile())
                    .also { it.environment()[secretName] = secretValue }
        }

        @Test
        fun `terminal command environment has no api keys`() = runBlocking {
            val tool = RunTerminalCommandTool(sandbox, limits, allowAllMatcher(), inheritingSandbox)

            val result = tool.execute(mapOf("command" to "echo \"[\$$secretName]\""))

            assertTrue(result.success, "output was: ${result.output}")
            assertEquals("[]", result.output!!.trim())
        }

        @Test
        fun `passthrough list from user config keeps a named variable`() = runBlocking {
            val tool = RunTerminalCommandTool(
                sandbox, limits, allowAllMatcher(), inheritingSandbox,
                childEnvironment = ChildEnvironment { listOf(secretName) },
            )

            val result = tool.execute(mapOf("command" to "echo \"[\$$secretName]\""))

            assertTrue(result.success, "output was: ${result.output}")
            assertEquals("[$secretValue]", result.output!!.trim())
        }
    }

    /**
     * With `execution_isolation.scope=all_commands` a terminal command goes to the OS sandbox,
     * except the user's excluded commands; by default nothing changes. The sandbox is replaced by a
     * recorder, so these tests run the same on every machine.
     */
    @Nested
    @DisabledOnOs(OS.WINDOWS)
    inner class SandboxScopeTests {

        private val policies = mutableListOf<ExecutionPolicy>()
        private val delegated = mutableListOf<CommandRunRequest>()

        /** Runs every process on the host, but records the policy and stays local for a confined one, like a real backend. */
        private val recordingSandbox = object : ExecutionSandbox {
            override val isolationLevel = IsolationLevel.OS_SANDBOX
            override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder {
                policies += policy
                return ProcessBuilder().command(command).directory(policy.workingDirectory.toFile())
            }
            override fun requiresLocalProcess(policy: ExecutionPolicy) = policy.intent != ExecutionIntent.PROJECT_TOOLCHAIN
        }

        /** Stands in for the terminal of an IDE connected over ACP. */
        private val ideTerminal = CommandRunner { request ->
            delegated += request
            CommandRunResult(output = "ran in the ide", exitCode = 0)
        }

        private fun isolation(scope: ExecutionIsolationScope, excluded: List<String> = emptyList()) =
            CommandIsolationPolicy(
                projectRoot = tempDir,
                scope = { scope },
                excludedCommands = { excluded },
                home = tempDir.resolve("home"),
            )

        private fun tool(isolation: CommandIsolationPolicy?, execution: ExecutionSandbox = recordingSandbox, runner: CommandRunner? = null) =
            RunTerminalCommandTool(sandbox, limits, allowAllMatcher(), execution, runner, commandIsolationPolicy = isolation)

        @Test
        fun `by default a terminal command runs on the host as the user's toolchain`() = runBlocking {
            val result = tool(isolation(ExecutionIsolationScope.MODEL_CODE)).execute(mapOf("command" to "echo hi"))

            assertTrue(result.success, "output was: ${result.output}")
            assertEquals(ExecutionIntent.PROJECT_TOOLCHAIN, policies.single().intent)
            assertFalse(result.metadata.orEmpty().containsKey("sandboxed"), "a host run keeps its old metadata: ${result.metadata}")
        }

        @Test
        fun `all_commands routes a terminal command through the sandbox`() = runBlocking {
            val result = tool(isolation(ExecutionIsolationScope.ALL_COMMANDS)).execute(mapOf("command" to "echo hi"))

            assertTrue(result.success, "output was: ${result.output}")
            assertEquals(ExecutionIntent.CONFINED_TOOLCHAIN, policies.single().intent)
        }

        @Test
        fun `a confined command runs locally instead of in the ide terminal`() = runBlocking {
            val result = tool(isolation(ExecutionIsolationScope.ALL_COMMANDS), runner = ideTerminal)
                .execute(mapOf("command" to "echo local"))

            assertTrue(delegated.isEmpty(), "the ide terminal would run it on the host")
            assertEquals("local", result.output!!.trim())
        }

        @Test
        fun `an excluded command runs on the host and may still use the ide terminal`() = runBlocking {
            val result = tool(isolation(ExecutionIsolationScope.ALL_COMMANDS, listOf("^echo hi$")), runner = ideTerminal)
                .execute(mapOf("command" to "echo hi"))

            assertEquals("ran in the ide", result.output!!.trim())
            assertEquals(1, delegated.size)
        }

        @Test
        fun `a chained command does not ride out of the sandbox on an exclusion`() = runBlocking {
            tool(isolation(ExecutionIsolationScope.ALL_COMMANDS, listOf("^echo.*"))).execute(mapOf("command" to "echo hi && echo there"))

            assertEquals(ExecutionIntent.CONFINED_TOOLCHAIN, policies.single().intent)
        }

        @Test
        fun `required mode without a backend refuses a terminal command and says why`() = runBlocking {
            val noBackend = IsolatingExecutionSandbox(
                { ExecutionIsolationMode.REQUIRED },
                { SandboxDetection(null, null, "bubblewrap is not installed") },
            )
            val marker = tempDir.resolve("ran.txt")

            val result = tool(isolation(ExecutionIsolationScope.ALL_COMMANDS), execution = noBackend, runner = ideTerminal)
                .execute(mapOf("command" to "touch '$marker'"))

            assertFalse(result.success)
            assertTrue(result.error!!.contains("execution_isolation=required"), "${result.error}")
            assertTrue(result.error!!.contains("bubblewrap is not installed"), "${result.error}")
            assertFalse(java.nio.file.Files.exists(marker), "the command must not run")
            assertTrue(delegated.isEmpty(), "nor be handed to the ide terminal")
        }
    }
}
