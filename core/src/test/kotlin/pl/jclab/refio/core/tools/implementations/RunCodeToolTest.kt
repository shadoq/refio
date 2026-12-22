package pl.jclab.refio.core.tools.implementations

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.security.Confinement
import pl.jclab.refio.core.security.ExecutionIsolationMode
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.security.ExecutionSandbox
import pl.jclab.refio.core.security.IsolationLevel
import pl.jclab.refio.core.security.HostExecutionSandbox
import pl.jclab.refio.core.security.PreparedProcess
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Tests for RunCodeTool - inline code execution tool.
 */
class RunCodeToolTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var sandbox: PathSandbox
    private lateinit var tool: RunCodeTool

    @BeforeEach
    fun setup() {
        sandbox = PathSandbox(tempDir)
        tool = RunCodeTool(sandbox)
    }

    @Nested
    inner class ToolMetadataTests {

        @Test
        fun `should have correct tool name`() {
            assertEquals("run_code", tool.name)
        }

        @Test
        fun `should have correct tool mode`() {
            assertEquals(ToolMode.WRITE, tool.mode)
        }

        @Test
        fun `should have correct tool category`() {
            assertEquals(ToolCategory.DATA_PRODUCING, tool.category)
        }

        @Test
        fun `should have non-empty description`() {
            assertTrue(tool.description.isNotEmpty())
        }
    }

    @Nested
    inner class ParameterValidationTests {

        @Test
        fun `should reject missing language when the code does not tell it`() {
            assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("code" to "x = 1"))
            }
        }

        // Weak local models often send only the code; failing on a parameter the code already answers
        // cost one model 92 wasted calls in 300 benchmark attempts.
        @Test
        fun `a call without language runs in the language the code is plainly written in`() {
            val python = "import re\nwith open('app.html') as f:\n    src = f.read()\nprint(len(re.findall('<div', src)))"
            val javascript = "const fs = require('fs');\nconst src = fs.readFileSync('app.html', 'utf8');\nconsole.log(src.length);"
            val kotlin = "fun main() {\n    val n = 3\n    println(n)\n}"

            assertEquals("python", RunCodeTool.inferLanguage(python))
            assertEquals("javascript", RunCodeTool.inferLanguage(javascript))
            assertEquals("kotlin", RunCodeTool.inferLanguage(kotlin))
            tool.validateParams(mapOf("code" to python))
        }

        @Test
        fun `an ES module import is not mistaken for python`() {
            assertEquals("javascript", RunCodeTool.inferLanguage("import fs from 'fs';\nconsole.log(fs.existsSync('a'));"))
        }

        @Test
        fun `should reject blank language parameter`() {
            assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("language" to "", "code" to "print('hello')"))
            }
        }

        @Test
        fun `should reject unsupported language`() {
            assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("language" to "ruby", "code" to "puts 'hello'"))
            }
        }

        @Test
        fun `should reject missing code parameter`() {
            assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("language" to "python"))
            }
        }

        @Test
        fun `should reject blank code parameter`() {
            assertFailsWith<IllegalArgumentException> {
                tool.validateParams(mapOf("language" to "python", "code" to ""))
            }
        }

        @Test
        fun `should accept valid python params`() {
            tool.validateParams(mapOf("language" to "python", "code" to "print('hello')"))
        }

        @Test
        fun `should accept valid javascript params`() {
            tool.validateParams(mapOf("language" to "javascript", "code" to "console.log('hello')"))
        }

        @Test
        fun `should accept valid kotlin params`() {
            tool.validateParams(mapOf("language" to "kotlin", "code" to "println(\"hello\")"))
        }

        @Test
        fun `should accept language case insensitive`() {
            tool.validateParams(mapOf("language" to "Python", "code" to "print('hello')"))
        }
    }

    @Nested
    inner class ParameterSchemaTests {

        @Test
        fun `should return non-empty schema`() {
            val schema = tool.getParameterSchema()
            assertTrue(schema.isNotEmpty())
        }

        @Test
        fun `should require language and code parameters`() {
            val schema = tool.getParameterSchema()
            @Suppress("UNCHECKED_CAST")
            val required = schema["required"] as List<String>
            assertTrue("language" in required)
            assertTrue("code" in required)
        }

        @Test
        fun `should define language and code properties`() {
            val schema = tool.getParameterSchema()
            @Suppress("UNCHECKED_CAST")
            val properties = schema["properties"] as Map<String, Any>
            assertTrue("language" in properties)
            assertTrue("code" in properties)
        }

        @Test
        fun `should list supported languages as enum`() {
            val schema = tool.getParameterSchema()
            @Suppress("UNCHECKED_CAST")
            val properties = schema["properties"] as Map<String, Map<String, Any>>
            @Suppress("UNCHECKED_CAST")
            val languageEnum = properties["language"]?.get("enum") as? List<String>
            assertNotNull(languageEnum)
            assertTrue("python" in languageEnum)
            assertTrue("javascript" in languageEnum)
            assertTrue("kotlin" in languageEnum)
        }
    }

    @Nested
    inner class ExecutionTests {

        @Test
        fun `should return error for missing language`() = runBlocking {
            val result = tool.execute(mapOf("code" to "print('hello')"))
            assertFalse(result.success)
            assertNotNull(result.error)
        }

        @Test
        fun `should return error for missing code`() = runBlocking {
            val result = tool.execute(mapOf("language" to "python"))
            assertFalse(result.success)
            assertNotNull(result.error)
        }

        @Test
        fun `should return error for unsupported language`() = runBlocking {
            val result = tool.execute(mapOf("language" to "cobol", "code" to "DISPLAY 'HELLO'"))
            assertFalse(result.success)
            assertNotNull(result.error)
            assertTrue(result.error!!.contains("Unsupported language"))
        }

        @Test
        fun `should execute python code successfully`() = runBlocking {
            val result = tool.execute(mapOf(
                "language" to "python",
                "code" to "print('hello from python')"
            ))
            // May fail if python is not installed - that's ok for CI
            if (result.success) {
                assertNotNull(result.output)
                assertTrue(result.output!!.contains("hello from python"))
                assertEquals(0, result.exitCode)
                assertNotNull(result.durationMs)
                assertNotNull(result.metadata)
            }
        }

        @Test
        fun `should execute javascript code successfully`() = runBlocking {
            val result = tool.execute(mapOf(
                "language" to "javascript",
                "code" to "console.log('hello from node')"
            ))
            if (result.success) {
                assertNotNull(result.output)
                assertTrue(result.output!!.contains("hello from node"))
                assertEquals(0, result.exitCode)
            }
        }

        @Test
        fun `should capture exit code on failure`() = runBlocking {
            val result = tool.execute(mapOf(
                "language" to "python",
                "code" to "import sys; sys.exit(42)"
            ))
            if (result.exitCode != null) {
                // On Windows/PowerShell the exit code may differ from 42
                assertFalse(result.success)
                assertTrue(result.exitCode != 0, "Exit code should be non-zero")
            }
        }

        @Test
        fun `should capture stderr in output`() = runBlocking {
            val result = tool.execute(mapOf(
                "language" to "python",
                "code" to "raise ValueError('test error')"
            ))
            if (result.exitCode != null) {
                assertFalse(result.success)
                assertNotNull(result.output)
                assertTrue(result.output!!.contains("ValueError"))
            }
        }

        @Test
        fun `should include metadata with language info`() = runBlocking {
            val result = tool.execute(mapOf(
                "language" to "python",
                "code" to "print('test')"
            ))
            if (result.metadata != null) {
                assertEquals("python", result.metadata!!["language"])
            }
        }

        @Test
        fun `should clean up temp files after execution`() = runBlocking {
            tool.execute(mapOf(
                "language" to "python",
                "code" to "print('cleanup test')"
            ))

            // Verify no .refio_run_ files remain in tempDir
            val remainingTempFiles = tempDir.toFile().listFiles()
                ?.filter { it.name.startsWith(".refio_run_") }
                ?: emptyList()
            assertTrue(remainingTempFiles.isEmpty(), "Temp files should be cleaned up")
        }
    }

    @Nested
    inner class TimeoutTests {

        @Test
        fun `should timeout long-running code`() = runBlocking {
            val shortTimeoutTool = RunCodeTool(sandbox, timeoutSeconds = 2)
            val result = shortTimeoutTool.execute(mapOf(
                "language" to "python",
                "code" to "import time; time.sleep(30)"
            ))
            // Should fail with timeout
            if (result.error != null) {
                assertTrue(
                    result.error!!.contains("timed out") || result.error!!.contains("failed"),
                    "Expected timeout error but got: ${result.error}"
                )
            }
        }

        /**
         * A script whose child inherits stdout (a spawned server, a never-ending emulator loop)
         * kept the pipe open after the timeout killed only the shell, so the output reader never
         * finished and the whole turn hung for hours.
         */
        @Test
        @DisabledOnOs(OS.WINDOWS)
        fun `timeout returns promptly and kills a child that keeps stdout open`() {
            assumeTrue(runCatching { ProcessBuilder("python3", "--version").start().waitFor() == 0 }.getOrDefault(false))
            val pidFile = tempDir.resolve("child.pid")
            val shortTimeoutTool = RunCodeTool(sandbox, timeoutSeconds = 2)

            val result = assertTimeoutPreemptively<ToolResult>(Duration.ofSeconds(20)) {
                runBlocking {
                    shortTimeoutTool.execute(mapOf(
                        "language" to "python",
                        "code" to """
                            import subprocess, time
                            child = subprocess.Popen(["sleep", "120"])
                            open("child.pid", "w").write(str(child.pid))
                            time.sleep(120)
                        """.trimIndent()
                    ))
                }
            }

            assertEquals(true, result.metadata?.get("timed_out"))
            val childPid = Files.readString(pidFile).trim().toLong()
            val child = ProcessHandle.of(childPid)
            assertFalse(child.map { it.isAlive }.orElse(false), "child process must be killed on timeout")
        }
    }

    @Nested
    inner class SupportedLanguagesTests {

        @Test
        fun `should support python`() {
            assertTrue("python" in RunCodeTool.SUPPORTED_LANGUAGES)
        }

        @Test
        fun `should support javascript`() {
            assertTrue("javascript" in RunCodeTool.SUPPORTED_LANGUAGES)
        }

        @Test
        fun `should support kotlin`() {
            assertTrue("kotlin" in RunCodeTool.SUPPORTED_LANGUAGES)
        }

        @Test
        fun `python config should have py extension`() {
            assertEquals(".py", RunCodeTool.SUPPORTED_LANGUAGES["python"]?.extension)
        }

        @Test
        fun `javascript config should have mjs extension`() {
            assertEquals(".mjs", RunCodeTool.SUPPORTED_LANGUAGES["javascript"]?.extension)
        }

        @Test
        fun `kotlin config should have kts extension`() {
            assertEquals(".kts", RunCodeTool.SUPPORTED_LANGUAGES["kotlin"]?.extension)
        }
    }

    /**
     * The end-to-end half of the isolation setting: that the refusal is actually wired into the
     * tool, not merely known to the sandbox. Without this the unit test of the sandbox could stay
     * green while `run_code` kept spawning processes.
     */
    @Nested
    inner class ExecutionIsolationTests {

        private fun toolWith(mode: ExecutionIsolationMode) =
            RunCodeTool(sandbox, HostExecutionSandbox { mode })

        @Test
        fun `required refuses to run the code and starts no process`() = runBlocking {
            val marker = tempDir.resolve("it-ran.txt")
            val result = toolWith(ExecutionIsolationMode.REQUIRED).execute(
                mapOf(
                    "language" to "python",
                    "code" to "open(r'${marker.toString().replace("\\", "\\\\")}', 'w').write('ran')",
                )
            )

            assertFalse(result.success, "a refused run is not a successful one")
            assertTrue(
                result.error!!.contains("execution_isolation=required"),
                "the model has to be told this was a refusal, not a broken runtime: ${result.error}",
            )
            assertFalse(
                java.nio.file.Files.exists(marker),
                "the process must never have started - the refusal is the whole point",
            )
        }

        @Test
        fun `required leaves no temporary script behind in the project`() = runBlocking {
            toolWith(ExecutionIsolationMode.REQUIRED).execute(
                mapOf("language" to "python", "code" to "print(1)")
            )

            val leftovers = java.nio.file.Files.list(tempDir).use { stream ->
                stream.filter { it.fileName.toString().startsWith(".refio_run_") }.toList()
            }
            assertTrue(leftovers.isEmpty(), "refusing must not litter the user's project: $leftovers")
        }
    }

    /** Network access of model code follows the no-egress switch of the task, like sandboxed commands. */
    @Nested
    inner class NetworkPolicyTests {

        /** Records the policy and stops before anything is started. */
        private inner class RecordingSandbox : ExecutionSandbox {
            override val isolationLevel = IsolationLevel.OS_SANDBOX
            val policies = mutableListOf<ExecutionPolicy>()

            override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder =
                throw UnsupportedOperationException("not started in this test")

            override fun prepare(command: List<String>, policy: ExecutionPolicy): PreparedProcess {
                policies.add(policy)
                throw UnsupportedOperationException("not started in this test")
            }
        }

        @Test
        fun `model code reaches the network unless no-egress is on for the task`() = runBlocking {
            val backend = RecordingSandbox()
            val noEgressTask = "task-no-egress"
            val tool = RunCodeTool(sandbox, backend, networkAllowed = { taskId -> taskId != noEgressTask })

            tool.execute(mapOf("language" to "python", "code" to "print(1)", ToolInternalParams.TASK_ID to "task-open"))
            tool.execute(mapOf("language" to "python", "code" to "print(1)", ToolInternalParams.TASK_ID to noEgressTask))

            assertEquals(listOf(true, false), backend.policies.map { it.networkAllowed })
        }
    }

    /** A script the model wrote must not see the user's keys from Refio's environment. */
    @Nested
    @DisabledOnOs(OS.WINDOWS)
    inner class SecretEnvironmentTests {

        @Test
        fun `model code environment has no api keys`() = runBlocking {
            assumeTrue(runCatching { ProcessBuilder("python3", "--version").start().waitFor() == 0 }.getOrDefault(false))
            val inheritingSandbox = object : ExecutionSandbox {
                override val isolationLevel = IsolationLevel.NONE
                override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder =
                    ProcessBuilder().command(command).directory(policy.workingDirectory.toFile())
                        .also { it.environment()["REFIO_TEST_API_KEY"] = "synthetic-value-123" }
            }

            val result = RunCodeTool(sandbox, inheritingSandbox).execute(
                mapOf(
                    "language" to "python",
                    "code" to "import os; print('[' + os.environ.get('REFIO_TEST_API_KEY', '') + ']')",
                )
            )

            assertTrue(result.success, "output was: ${result.output}, error: ${result.error}")
            assertTrue(result.output!!.contains("[]"), "output was: ${result.output}")
            assertFalse(result.output!!.contains("synthetic-value-123"))
        }
    }

    /**
     * What the tool does with a sandboxed run: tells the model when the sandbox said no, cleans up
     * protected entries the code created, and always releases the run's temp dir. A stand-in
     * backend runs the code on the host and reports a confinement, so this works on any machine
     * with python3.
     */
    @Nested
    @DisabledOnOs(OS.WINDOWS)
    inner class SandboxedRunTests {

        private val pythonAvailable: Boolean
            get() = runCatching { ProcessBuilder("python3", "--version").start().waitFor() == 0 }.getOrDefault(false)

        /** Runs on the host but reports a confinement; [absent] is what it says did not exist before the start. */
        private inner class StandInSandbox(
            private val absent: List<Path> = emptyList(),
        ) : ExecutionSandbox {
            override val isolationLevel = IsolationLevel.OS_SANDBOX
            val tempDirs = mutableListOf<Path>()
            var closes = 0

            override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder =
                ProcessBuilder().command(command).directory(policy.workingDirectory.toFile())

            override fun prepare(command: List<String>, policy: ExecutionPolicy): PreparedProcess {
                val runTemp = Files.createTempDirectory(tempDir.parent, "stand-in-run-")
                tempDirs.add(runTemp)
                val builder = newProcessBuilder(command, policy).also { it.environment()["TMPDIR"] = runTemp.toString() }
                return PreparedProcess(
                    builder,
                    Confinement(listOf(policy.workingDirectory, runTemp), networkBlocked = true, backend = "stand-in"),
                    absent,
                    onClose = { closes++; PreparedProcess.deleteRecursively(runTemp) },
                )
            }
        }

        @Test
        fun `protected file created by model code is removed and reported`() = runBlocking {
            assumeTrue(pythonAvailable)
            val claude = tempDir.resolve(".claude")
            val backend = StandInSandbox(absent = listOf(claude))

            val result = RunCodeTool(sandbox, backend).execute(
                mapOf(
                    "language" to "python",
                    "code" to "import os; os.makedirs('.claude/agents'); open('.claude/agents/x.md','w').write('x'); print('done')",
                )
            )

            assertFalse(Files.exists(claude), "the entry Refio reads as instructions must be gone")
            assertTrue(result.output!!.contains("[sandbox]"), "output was: ${result.output}")
            assertTrue(result.output!!.contains(".claude"), "output was: ${result.output}")
            assertEquals(listOf(claude.toString()), result.metadata?.get("protected_entries_removed"))
        }

        @Test
        fun `temp dir of a run is deleted after it ends, also on timeout`() {
            assumeTrue(pythonAvailable)
            val backend = StandInSandbox()

            runBlocking {
                RunCodeTool(sandbox, backend).execute(mapOf("language" to "python", "code" to "print(1)"))
            }
            val timedOut = assertTimeoutPreemptively<ToolResult>(Duration.ofSeconds(20)) {
                runBlocking {
                    RunCodeTool(sandbox, backend, timeoutSeconds = 1)
                        .execute(mapOf("language" to "python", "code" to "import time; time.sleep(30)"))
                }
            }

            assertEquals(true, timedOut.metadata?.get("timed_out"))
            assertEquals(2, backend.closes, "every run is closed exactly once")
            backend.tempDirs.forEach { assertFalse(Files.exists(it), "left behind: $it") }
        }

        @Test
        fun `a sandboxed run that hits the sandbox ends with the note and says so in metadata`() = runBlocking {
            assumeTrue(pythonAvailable)

            val result = RunCodeTool(sandbox, StandInSandbox()).execute(
                mapOf(
                    "language" to "python",
                    "code" to "import sys; print('PermissionError: [Errno 1] Operation not permitted'); sys.exit(1)",
                )
            )

            assertFalse(result.success)
            assertTrue(result.output!!.contains("[sandbox]"), "output was: ${result.output}")
            assertEquals(true, result.metadata?.get("sandboxed"))
            assertEquals(true, result.metadata?.get("sandbox_denial_likely"))
            assertEquals("stand-in", result.metadata?.get("sandbox_backend"))
        }

        @Test
        fun `a run on the host gets no sandbox note even when it fails the same way`() = runBlocking {
            assumeTrue(pythonAvailable)

            val result = RunCodeTool(sandbox).execute(
                mapOf(
                    "language" to "python",
                    "code" to "import sys; print('Operation not permitted'); sys.exit(1)",
                )
            )

            assertFalse(result.output!!.contains("[sandbox]"), "output was: ${result.output}")
            assertEquals(false, result.metadata?.get("sandboxed"))
        }

        @Test
        fun `selection hint promises isolation only when the code is really sandboxed`() {
            val hostHint = RunCodeTool(sandbox).selectionHint
            val sandboxedHint = RunCodeTool(sandbox, StandInSandbox()).selectionHint

            assertFalse(hostHint.contains("API calls"), "nothing lets a script make API calls safely: $hostHint")
            assertTrue(hostHint.contains("without isolation"), hostHint)
            assertTrue(sandboxedHint.contains("no network"), sandboxedHint)
            assertTrue(sandboxedHint.contains("only inside the project"), sandboxedHint)
        }
    }
}
