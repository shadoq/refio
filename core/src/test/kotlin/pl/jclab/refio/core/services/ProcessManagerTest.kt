package pl.jclab.refio.core.services

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.Assertions.assertThrows
import pl.jclab.refio.core.security.ExecutionIsolationMode
import pl.jclab.refio.core.security.ExecutionIsolationScope
import pl.jclab.refio.core.security.ExecutionIsolationUnavailable
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.security.sandbox.CommandIsolationPolicy
import pl.jclab.refio.core.security.sandbox.IsolatingExecutionSandbox
import pl.jclab.refio.core.security.sandbox.SandboxDetection
import pl.jclab.refio.core.security.ExecutionSandbox
import pl.jclab.refio.core.security.IsolationLevel
import java.io.File
import java.util.concurrent.TimeUnit

class ProcessManagerTest {

    private val manager = ProcessManager()
    private val workDir = File(System.getProperty("java.io.tmpdir"))

    @Test
    @Timeout(30)
    @DisabledOnOs(OS.WINDOWS)
    fun `chatty process is not blocked by a full pipe buffer`() {
        // Emits far more than the ~64KB OS pipe capacity; without a continuous drain
        // thread the child would block on write() and never exit.
        val command = "i=0; while [ \$i -lt 20000 ]; do echo line\$i; i=\$((i+1)); done"
        val managed = manager.start(command, workDir)

        assertTrue(
            managed.process.waitFor(20, TimeUnit.SECONDS),
            "process should exit because its output is continuously drained"
        )

        val (lines, _) = runBlocking { manager.readOutput(managed.processId, maxLines = 100000) }
        assertTrue(lines.isNotEmpty(), "drained output should be readable")
        // The buffer keeps the newest output when the cap is exceeded.
        assertTrue(lines.last() == "line19999", "newest output must be kept, got: ${lines.lastOrNull()}")
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `readOutput returns accumulated new output and running state`() = runBlocking {
        val managed = manager.start("echo hello", workDir)
        managed.process.waitFor(10, TimeUnit.SECONDS)
        // Give the drain thread a moment to flush.
        Thread.sleep(200)

        val (lines, isRunning) = manager.readOutput(managed.processId)
        assertTrue(lines.contains("hello"))
        assertFalse(isRunning)
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `stop kills the process`() {
        val managed = manager.start("sleep 60", workDir)
        assertTrue(managed.process.isAlive)

        manager.stop(managed.processId)

        assertTrue(managed.process.waitFor(10, TimeUnit.SECONDS), "process should be killed by stop()")
    }

    @Test
    @Timeout(60)
    @DisabledOnOs(OS.WINDOWS)
    fun `stop kills a child that backgrounded itself and outlived the shell`() {
        val orphan = startSelfBackgroundingProcess(manager)

        assertTrue(orphan.handle.isAlive, "the backgrounded child must outlive the shell")

        manager.stop(orphan.processId)

        assertTrue(waitUntilDead(orphan.handle), "stop() must kill the reparented child, not just the shell")
    }

    @Test
    @Timeout(60)
    @DisabledOnOs(OS.WINDOWS)
    fun `close kills a child that backgrounded itself`() {
        // close() runs the same reaping routine as the JVM shutdown hook, which is what protects
        // the user from a server left running after the IDE or CLI exits.
        val localManager = ProcessManager()
        val orphan = startSelfBackgroundingProcess(localManager)

        assertTrue(orphan.handle.isAlive, "the backgrounded child must outlive the shell")

        localManager.close()

        assertTrue(waitUntilDead(orphan.handle), "close() must kill the reparented child")
    }

    @Test
    @Timeout(60)
    @DisabledOnOs(OS.WINDOWS)
    fun `a process whose child still runs is reported as running`() {
        val localManager = ProcessManager()
        try {
            val orphan = startSelfBackgroundingProcess(localManager)

            val (_, isRunning) = runBlocking { localManager.readOutput(orphan.processId) }

            assertTrue(isRunning, "a live backgrounded child means the process is still running")
            assertTrue(
                localManager.get(orphan.processId) != null,
                "the entry must stay addressable so the user can still stop it"
            )
        } finally {
            localManager.close()
        }
    }

    private class SelfBackgroundingProcess(val processId: String, val handle: ProcessHandle)

    /**
     * Starts a command that backgrounds a child and then exits, so the child is reparented away
     * from the shell - the shape of `npm start &`, `nohup server &` and every daemonizing binary.
     * The shell lingers briefly so the descendant is observable before it is orphaned.
     */
    private fun startSelfBackgroundingProcess(target: ProcessManager): SelfBackgroundingProcess {
        val pidFile = File.createTempFile("refio-process-manager", ".pid")
        pidFile.deleteOnExit()
        val managed = target.start(
            "sleep 120 & echo \$! > ${pidFile.absolutePath}; sleep 1",
            workDir
        )
        assertTrue(managed.process.waitFor(20, TimeUnit.SECONDS), "the shell itself must exit")

        val pid = pidFile.readText().trim().toLong()
        val handle = ProcessHandle.of(pid).orElseThrow { AssertionError("child process $pid not found") }
        return SelfBackgroundingProcess(managed.processId, handle)
    }

    private fun waitUntilDead(handle: ProcessHandle): Boolean {
        val deadline = System.currentTimeMillis() + 10_000
        while (handle.isAlive && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
        return !handle.isAlive
    }

    @Test
    fun `buffer drops oldest lines beyond the cap`() {
        val javaExecutable = File(System.getProperty("java.home"), "bin/java").absolutePath
        val managed = ProcessManager.ManagedProcess(
            "test",
            "noop",
            ProcessBuilder(javaExecutable, "-version").start()
        )
        val line = "x".repeat(1000)
        repeat(ProcessManager.MAX_BUFFERED_CHARS / 1000 + 100) { managed.append(line) }
        managed.append("newest")

        var chars = 0
        synchronized(managed.pendingLines) {
            chars = managed.pendingLines.sumOf { it.length }
        }
        assertTrue(chars <= ProcessManager.MAX_BUFFERED_CHARS, "buffer must stay bounded, was $chars")

        val taken = managed.take(Int.MAX_VALUE)
        assertTrue(taken.first().startsWith("[output truncated:"), "truncation must be surfaced")
        assertTrue(taken.last() == "newest", "newest output must be kept")
    }

    @Test
    @Timeout(10)
    fun `completed process is evicted after retention period`() {
        val shortLivedManager = ProcessManager(completedRetentionMs = 50, cleanupIntervalMs = 10)
        try {
            val managed = shortLivedManager.start("echo done", workDir)
            assertTrue(managed.process.waitFor(5, TimeUnit.SECONDS))
            val deadline = System.currentTimeMillis() + 5000
            while (shortLivedManager.get(managed.processId) != null && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
            assertTrue(shortLivedManager.get(managed.processId) == null)
        } finally {
            shortLivedManager.close()
        }
    }

    /**
     * The checks before a background command assume the shell of the agent's terminal. Another shell
     * reads the same line differently: cmd.exe replaced `%NAME%`, so a path nobody checked was used.
     */
    @Test
    @Timeout(30)
    fun `a background command runs in the same shell as a terminal command`() {
        val managed = manager.start("echo '%PATH%'", workDir)
        assertTrue(managed.process.waitFor(20, TimeUnit.SECONDS))
        Thread.sleep(200)

        val (lines, _) = runBlocking { manager.readOutput(managed.processId) }

        assertTrue(lines.any { it.trim() == "%PATH%" }, "output was: $lines")
    }

    /**
     * `run_process_background` used to build its own process and hand the model's command the
     * whole environment of Refio, API keys included.
     */
    @Test
    @Timeout(30)
    @DisabledOnOs(OS.WINDOWS)
    fun `background process environment has no api keys`() {
        val inheritingSandbox = object : ExecutionSandbox {
            override val isolationLevel = IsolationLevel.NONE
            override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder =
                ProcessBuilder().command(command).directory(policy.workingDirectory.toFile())
                    .also { it.environment()["REFIO_TEST_API_KEY"] = "synthetic-value-123" }
        }
        val localManager = ProcessManager(executionSandbox = inheritingSandbox)
        try {
            val managed = localManager.start("echo \"[\$REFIO_TEST_API_KEY]\"", workDir)
            assertTrue(managed.process.waitFor(10, TimeUnit.SECONDS))
            Thread.sleep(200)

            val (lines, _) = runBlocking { localManager.readOutput(managed.processId) }

            assertTrue(lines.contains("[]"), "output was: $lines")
        } finally {
            localManager.close()
        }
    }

    /**
     * A background command the user asked to sandbox is refused, not quietly started on the host,
     * when `required` mode finds no backend.
     */
    @Test
    @Timeout(30)
    @DisabledOnOs(OS.WINDOWS)
    fun `background process honours required isolation mode`() {
        val marker = File(workDir, "refio-bg-required-${System.nanoTime()}.txt")
        val localManager = ProcessManager(
            executionSandbox = IsolatingExecutionSandbox(
                { ExecutionIsolationMode.REQUIRED },
                { SandboxDetection(null, null, "bubblewrap is not installed") },
            ),
            commandIsolationPolicy = CommandIsolationPolicy(
                projectRoot = workDir.toPath(),
                scope = { ExecutionIsolationScope.ALL_COMMANDS },
            ),
        )
        try {
            val error = assertThrows(ExecutionIsolationUnavailable::class.java) {
                localManager.start("touch '${marker.absolutePath}'", workDir)
            }

            assertTrue(error.message!!.contains("bubblewrap is not installed"), "${error.message}")
            assertTrue(localManager.listRunning().isEmpty())
            assertFalse(marker.exists(), "the command must not run")
        } finally {
            localManager.close()
            marker.delete()
        }
    }

    @Test
    @Timeout(30)
    @DisabledOnOs(OS.WINDOWS)
    fun `a background command the user excluded still starts on the host in required mode`() {
        val localManager = ProcessManager(
            executionSandbox = IsolatingExecutionSandbox(
                { ExecutionIsolationMode.REQUIRED },
                { SandboxDetection(null, null, "bubblewrap is not installed") },
            ),
            commandIsolationPolicy = CommandIsolationPolicy(
                projectRoot = workDir.toPath(),
                scope = { ExecutionIsolationScope.ALL_COMMANDS },
                excludedCommands = { listOf("^echo excluded$") },
            ),
        )
        try {
            val managed = localManager.start("echo excluded", workDir)

            assertTrue(managed.process.waitFor(10, TimeUnit.SECONDS))
        } finally {
            localManager.close()
        }
    }
}
