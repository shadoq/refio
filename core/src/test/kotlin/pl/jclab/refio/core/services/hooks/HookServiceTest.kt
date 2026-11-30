package pl.jclab.refio.core.services.hooks

import com.google.gson.JsonParser
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.config.HookDefinition
import pl.jclab.refio.core.config.HooksConfig
import pl.jclab.refio.core.services.turn.TurnEventListener
import java.nio.file.Path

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
}
