package pl.jclab.refio.core.services.hooks

import com.google.gson.JsonParser
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.config.HookDefinition
import pl.jclab.refio.core.config.HooksConfig
import pl.jclab.refio.core.services.turn.TurnEventListener
import java.nio.file.Path
import java.util.concurrent.TimeUnit

class HookServiceTest {

    @Test
    fun `trigger before_tool executes matching hooks`() {
        val notifications = mutableListOf<String>()
        val config = HooksConfig(
            beforeTool = listOf(
                HookDefinition(
                    action = "notify",
                    message = "Running {toolName}",
                    match = "code_editing|multi_edit"
                )
            )
        )
        val service = HookService(
            configProvider = { config },
            hookExecutor = HookExecutor(),
            notifyCallback = { notifications.add(it) }
        )

        runBlocking { service.trigger("before_tool", mapOf("toolName" to "code_editing", "taskId" to "t1", "mode" to "AGENT")) }

        assertEquals(1, notifications.size)
        assertEquals("Running code_editing", notifications[0])
    }

    @Test
    fun `trigger before_tool skips non-matching hooks`() {
        val notifications = mutableListOf<String>()
        val config = HooksConfig(
            beforeTool = listOf(
                HookDefinition(
                    action = "notify",
                    message = "Running {toolName}",
                    match = "code_editing"
                )
            )
        )
        val service = HookService(
            configProvider = { config },
            hookExecutor = HookExecutor(),
            notifyCallback = { notifications.add(it) }
        )

        runBlocking { service.trigger("before_tool", mapOf("toolName" to "read_file", "taskId" to "t1", "mode" to "AGENT")) }

        assertEquals(0, notifications.size)
    }

    @Test
    fun `trigger filters by mode`() {
        val notifications = mutableListOf<String>()
        val config = HooksConfig(
            onAgentComplete = listOf(
                HookDefinition(
                    action = "notify",
                    message = "Done in {mode}",
                    modes = listOf("AGENT")
                )
            )
        )
        val service = HookService(
            configProvider = { config },
            hookExecutor = HookExecutor(),
            notifyCallback = { notifications.add(it) }
        )

        runBlocking { service.trigger("on_agent_complete", mapOf("mode" to "PLAN", "taskId" to "t1", "iterations" to "5")) }
        assertEquals(0, notifications.size, "PLAN mode should not match")

        runBlocking { service.trigger("on_agent_complete", mapOf("mode" to "AGENT", "taskId" to "t1", "iterations" to "5")) }
        assertEquals(1, notifications.size, "AGENT mode should match")
    }

    @Test
    fun `trigger with null config does nothing`() {
        val service = HookService(
            configProvider = { null },
            hookExecutor = HookExecutor(),
            notifyCallback = {}
        )

        runBlocking { service.trigger("before_tool", mapOf("toolName" to "read_file")) }
    }

    @Test
    fun `trigger on_agent_error executes hooks`() {
        val notifications = mutableListOf<String>()
        val config = HooksConfig(
            onAgentError = listOf(
                HookDefinition(
                    action = "notify",
                    message = "Error: {error}"
                )
            )
        )
        val service = HookService(
            configProvider = { config },
            hookExecutor = HookExecutor(),
            notifyCallback = { notifications.add(it) }
        )

        runBlocking { service.trigger("on_agent_error", mapOf("error" to "Max iterations exceeded", "mode" to "AGENT", "taskId" to "t1")) }

        assertEquals(1, notifications.size)
        assertEquals("Error: Max iterations exceeded", notifications[0])
    }

    private val isWindows = System.getProperty("os.name").lowercase().contains("win")

    private fun serviceWith(vararg commands: String, timeout: Long? = null) = HookService(
        configProvider = {
            HooksConfig(beforeTool = commands.map { HookDefinition(action = "run_command", command = it, timeout = timeout) })
        },
        hookExecutor = HookExecutor()
    )

    private val toolVars = mapOf("toolName" to "run_terminal_command", "taskId" to "t1", "mode" to "AGENT")

    @Test
    fun `exit code 2 blocks with stderr as the reason`() {
        assumeFalse(isWindows, "POSIX command syntax")
        val service = serviceWith("echo 'Do not touch the lockfile' 1>&2; exit 2")

        val decision = runBlocking { service.decide("before_tool", toolVars) }

        assertTrue(decision.blocked)
        assertEquals("Do not touch the lockfile", decision.reason)
    }

    @Test
    fun `a JSON block on stdout blocks with its reason`() {
        assumeFalse(isWindows, "POSIX echo quoting")
        val service = serviceWith("""echo '{"decision": "block", "reason": "Run the tests first"}'""")

        val decision = runBlocking { service.decide("before_tool", toolVars) }

        assertTrue(decision.blocked)
        assertEquals("Run the tests first", decision.reason)
    }

    @Test
    fun `exit code 0 without a block decision and other exit codes allow`() {
        assumeFalse(isWindows, "POSIX command syntax")
        assertFalse(runBlocking { serviceWith("echo all good").decide("before_tool", toolVars) }.blocked)
        assertFalse(runBlocking { serviceWith("echo broken 1>&2; exit 1").decide("before_tool", toolVars) }.blocked)
        assertFalse(runBlocking { serviceWith("exit 3").decide("before_tool", toolVars) }.blocked)
    }

    @Test
    fun `a hook that times out never blocks`() {
        assumeFalse(isWindows, "uses sleep")
        val service = serviceWith("sleep 5; exit 2", timeout = 300)

        assertFalse(runBlocking { service.decide("before_tool", toolVars) }.blocked)
    }

    @Test
    fun `the first block wins and later hooks do not run`(@TempDir tempDir: Path) {
        assumeFalse(isWindows, "POSIX redirection")
        val marker = tempDir.resolve("second-ran")
        val service = serviceWith(
            "echo first 1>&2; exit 2",
            "echo second 1>&2; touch \"${marker.toAbsolutePath()}\"; exit 2"
        )

        val decision = runBlocking { service.decide("before_tool", toolVars) }

        assertEquals("first", decision.reason)
        assertFalse(marker.toFile().exists(), "A hook after the blocking one must not run")
    }

    @Test
    fun `the hook receives the event payload on stdin and REFIO variables`(@TempDir tempDir: Path) {
        assumeFalse(isWindows, "uses cat")
        val stdinFile = tempDir.resolve("payload.json")
        val envFile = tempDir.resolve("env.txt")
        val service = serviceWith(
            "cat > \"${stdinFile.toAbsolutePath()}\"; echo \"\$REFIO_EVENT|\$REFIO_TASK_ID|\$REFIO_TOOL_NAME\" > \"${envFile.toAbsolutePath()}\""
        )

        runBlocking {
            service.decide(
                "before_tool", toolVars,
                input = HookInput(toolArgs = """{"command":"rm -rf build"}""", toolResult = "x".repeat(HookService.MAX_TOOL_RESULT_CHARS + 10))
            )
        }

        val payload = JsonParser.parseString(stdinFile.toFile().readText()).asJsonObject
        assertEquals("before_tool", payload["event"].asString)
        assertEquals("run_terminal_command", payload["toolName"].asString)
        assertEquals("AGENT", payload["mode"].asString)
        assertEquals("rm -rf build", payload["toolArgs"].asJsonObject["command"].asString)
        assertEquals(HookService.MAX_TOOL_RESULT_CHARS, payload["toolResult"].asString.length)
        assertTrue(payload["toolResultTruncated"].asBoolean)
        assertEquals("before_tool|t1|run_terminal_command", envFile.toFile().readText().trim())
    }

    @Test
    fun `notify reaches the turn listener`() {
        val listener = mockk<TurnEventListener>(relaxed = true)
        val service = HookService(
            configProvider = { HooksConfig(afterTool = listOf(HookDefinition(action = "notify", message = "{toolName} finished"))) },
            hookExecutor = HookExecutor()
        )

        runBlocking { service.trigger("after_tool", toolVars, listener) }

        verify(exactly = 1) { listener.onHookNotice("t1", "run_terminal_command finished") }
    }

    private fun serviceFor(config: HooksConfig, executor: HookExecutor = HookExecutor()) =
        HookService(configProvider = { config }, hookExecutor = executor)

    private fun beforeTool(command: String, onFailure: String? = null, timeout: Long? = null, match: String? = null) =
        HooksConfig(
            beforeTool = listOf(
                HookDefinition(action = "run_command", command = command, timeout = timeout, match = match, onFailure = onFailure)
            )
        )

    private fun failedReason(command: String, why: String) =
        "hook '$command' failed ($why); it is set to on_failure: block"

    @Test
    fun `a before_tool hook that times out blocks the tool when on_failure is block`() {
        assumeFalse(isWindows, "uses sleep")
        val service = serviceFor(beforeTool("sleep 5", onFailure = "block", timeout = 300))

        val decision = runBlocking { service.decide("before_tool", toolVars) }

        assertTrue(decision.blocked)
        assertEquals(failedReason("sleep 5", "timed out after 300 ms"), decision.reason)
    }

    @Test
    fun `a before_tool hook that times out lets the tool run by default`() {
        assumeFalse(isWindows, "uses sleep")
        val service = serviceFor(beforeTool("sleep 5", timeout = 300))

        assertFalse(runBlocking { service.decide("before_tool", toolVars) }.blocked)
    }

    @Test
    fun `a hook that cannot start blocks with on_failure block and names the command`(@TempDir tempDir: Path) {
        // A working directory that does not exist makes the process start itself fail.
        val service = serviceFor(
            beforeTool("./check.sh", onFailure = "block"),
            HookExecutor(workingDir = tempDir.resolve("missing-dir")),
        )

        val decision = runBlocking { service.decide("before_tool", toolVars) }

        assertTrue(decision.blocked)
        val reason = decision.reason.orEmpty()
        assertTrue(reason.startsWith("hook './check.sh' failed (could not start: "), reason)
        assertTrue(reason.endsWith("; it is set to on_failure: block"), reason)
    }

    @Test
    fun `exit code 1 is a failure, not a block, unless on_failure is block`() {
        assumeFalse(isWindows, "POSIX command syntax")
        val command = "echo broken 1>&2; exit 1"

        assertFalse(runBlocking { serviceFor(beforeTool(command)).decide("before_tool", toolVars) }.blocked)

        val decision = runBlocking { serviceFor(beforeTool(command, onFailure = "block")).decide("before_tool", toolVars) }
        assertTrue(decision.blocked)
        assertEquals(failedReason(command, "exited with code 1"), decision.reason)
    }

    @Test
    fun `exit code 2 without a reason still blocks`() {
        assumeFalse(isWindows, "POSIX command syntax")

        val decision = runBlocking { serviceFor(beforeTool("exit 2")).decide("before_tool", toolVars) }

        assertTrue(decision.blocked)
        assertEquals("no reason given", decision.reason)
    }

    @Test
    fun `plain text on stdout with exit 0 allows`() {
        assumeFalse(isWindows, "POSIX echo")
        val listener = mockk<TurnEventListener>(relaxed = true)

        val decision = runBlocking {
            serviceFor(beforeTool("echo all good", onFailure = "block")).decide("before_tool", toolVars, listener)
        }

        assertFalse(decision.blocked)
        verify(exactly = 0) { listener.onHookNotice(any(), any()) }
    }

    @Test
    fun `broken JSON on stdout with exit 0 is a failure`() {
        assumeFalse(isWindows, "POSIX echo quoting")
        val command = "echo '{broken'"
        val listener = mockk<TurnEventListener>(relaxed = true)

        val allowed = runBlocking { serviceFor(beforeTool(command)).decide("before_tool", toolVars, listener) }
        assertFalse(allowed.blocked)
        verify(exactly = 1) { listener.onHookNotice("t1", match { it.contains("invalid JSON on stdout") }) }

        val blocked = runBlocking { serviceFor(beforeTool(command, onFailure = "block")).decide("before_tool", toolVars) }
        assertTrue(blocked.blocked)
        assertEquals(failedReason(command, "invalid JSON on stdout"), blocked.reason)
    }

    @Test
    fun `unknown decision value is a failure`() {
        assumeFalse(isWindows, "POSIX echo quoting")
        val command = """echo '{"decision": "maybe"}'"""

        val decision = runBlocking { serviceFor(beforeTool(command, onFailure = "block")).decide("before_tool", toolVars) }

        assertTrue(decision.blocked)
        assertEquals(failedReason(command, "unknown decision 'maybe'"), decision.reason)
    }

    @Test
    fun `a JSON answer that allows is not a failure`() {
        assumeFalse(isWindows, "POSIX echo quoting")
        val listener = mockk<TurnEventListener>(relaxed = true)

        val decision = runBlocking {
            serviceFor(beforeTool("""echo '{"decision": "approve"}'""", onFailure = "block"))
                .decide("before_tool", toolVars, listener)
        }

        assertFalse(decision.blocked)
        verify(exactly = 0) { listener.onHookNotice(any(), any()) }
    }

    @Test
    fun `on_failure block on before_turn_end is ignored with a warning`() {
        assumeFalse(isWindows, "POSIX command syntax")
        val config = HooksConfig(
            beforeTurnEnd = listOf(HookDefinition(action = "run_command", command = "exit 1", onFailure = "block"))
        )

        val decision = runBlocking { serviceFor(config).decide("before_turn_end", mapOf("taskId" to "t1", "mode" to "AGENT")) }

        assertFalse(decision.blocked, "A failing before_turn_end hook must not send the agent back to work")
        val warnings = HookService.configWarnings(config)
        assertEquals(1, warnings.size, warnings.toString())
        assertTrue(warnings[0].startsWith("hooks.before_turn_end[0]: on_failure: block has no effect"), warnings[0])
    }

    @Test
    fun `an unknown on_failure value warns and lets the action go ahead`() {
        assumeFalse(isWindows, "POSIX command syntax")
        val config = beforeTool("exit 1", onFailure = "deny")

        assertFalse(runBlocking { serviceFor(config).decide("before_tool", toolVars) }.blocked)
        val warnings = HookService.configWarnings(config)
        assertEquals(1, warnings.size, warnings.toString())
        assertTrue(warnings[0].startsWith("hooks.before_tool[0]: unknown on_failure 'deny'"), warnings[0])
    }

    @Test
    fun `an invalid match regex does not throw into the turn and counts as a failure`() {
        val listener = mockk<TurnEventListener>(relaxed = true)

        val allowed = runBlocking { serviceFor(beforeTool("echo hi", match = "[")).decide("before_tool", toolVars, listener) }
        assertFalse(allowed.blocked)
        verify(exactly = 1) { listener.onHookNotice("t1", match { it.contains("invalid hook: bad match regex") }) }

        val blocked = runBlocking {
            serviceFor(beforeTool("echo hi", match = "[", onFailure = "block")).decide("before_tool", toolVars)
        }
        assertTrue(blocked.blocked)
        assertEquals(failedReason("echo hi", "invalid hook: bad match regex '['"), blocked.reason)
        assertTrue(HookService.configWarnings(beforeTool("echo hi", match = "[")).single().startsWith("hooks.before_tool[0]: bad match regex"))
    }

    @Test
    fun `a failing hook is reported to the user once per turn`() {
        assumeFalse(isWindows, "POSIX command syntax")
        val listener = mockk<TurnEventListener>(relaxed = true)
        val service = serviceFor(HooksConfig(afterTool = listOf(HookDefinition(action = "run_command", command = "exit 1"))))

        runBlocking {
            repeat(3) { service.trigger("after_tool", toolVars, listener) }
        }
        verify(exactly = 1) { listener.onHookNotice("t1", any()) }

        runBlocking {
            service.trigger("on_turn_end", mapOf("taskId" to "t1", "stopReason" to "COMPLETED"), listener)
            service.trigger("after_tool", toolVars, listener)
        }
        verify(exactly = 2) { listener.onHookNotice("t1", any()) }
    }

    @Test
    fun `on_turn_end match selects turns by stop reason`() {
        val notifications = mutableListOf<String>()
        val service = HookService(
            configProvider = {
                HooksConfig(onTurnEnd = listOf(HookDefinition(action = "notify", message = "stopped {interruptedBy}", match = "^CANCELLED$")))
            },
            hookExecutor = HookExecutor(),
            notifyCallback = { notifications.add(it) },
        )

        runBlocking {
            service.trigger("on_turn_end", mapOf("taskId" to "t1", "stopReason" to "COMPLETED"))
            service.trigger("on_turn_end", mapOf("taskId" to "t1", "stopReason" to "COST_LIMIT"))
            service.trigger("on_turn_end", mapOf("taskId" to "t1", "stopReason" to "CANCELLED", "interruptedBy" to "user"))
        }

        assertEquals(listOf("stopped user"), notifications)
    }

    @Test
    fun `cancelling the turn stops a running hook at once`(@TempDir tempDir: Path) {
        assumeFalse(isWindows, "uses sleep and a pid file")
        val pidFile = tempDir.resolve("hook.pid")
        val service = serviceFor(beforeTool("echo \$\$ > \"${pidFile.toAbsolutePath()}\"; sleep 30; true", timeout = 60_000))

        val elapsed = runBlocking {
            val job = launch(Dispatchers.Default) { service.decide("before_tool", toolVars) }
            withTimeout(10_000) { while (!pidFile.toFile().exists() || pidFile.toFile().readText().isBlank()) delay(10) }
            val start = System.nanoTime()
            job.cancelAndJoin()
            (System.nanoTime() - start) / 1_000_000
        }

        assertTrue(elapsed < 5_000, "Cancelling must not wait for the hook to finish, took $elapsed ms")
        val shell = ProcessHandle.of(pidFile.toFile().readText().trim().toLong())
        shell.ifPresent { runCatching { it.onExit().get(5, TimeUnit.SECONDS) } }
        assertFalse(shell.map { it.isAlive }.orElse(false), "The hook process must be gone after the cancel")
    }
}
