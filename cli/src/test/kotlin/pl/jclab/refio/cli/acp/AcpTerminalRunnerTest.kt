package pl.jclab.refio.cli.acp

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.tools.CommandRunRequest
import java.nio.file.Paths
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * With an IDE that has a terminal, `run_terminal_command` runs there: the user sees it where they
 * work, and the terminal is always released afterwards. Without one, the tool keeps its local process.
 */
class AcpTerminalRunnerTest {

    private val request = CommandRunRequest(
        command = "gradle test",
        shellCommand = listOf("/bin/sh", "-c", "gradle test"),
        workingDirectory = Paths.get("/work/app"),
        timeoutSeconds = 30,
        maxOutputChars = 1000,
        taskId = "task-1",
    )

    @Test
    fun `a client with a terminal runs the command there and releases it`() = runBlocking<Unit> {
        AcpTestClient().use { client ->
            client.start()
            val runner = AcpTerminalRunner(client.peer, clientHasTerminal = { true }, sessionIdFor = { it })
            val run = client.scope.async { runner.run(request) }

            val create = client.next()
            assertEquals("terminal/create", create.str("method"))
            val params = create.obj("params")
            assertEquals("task-1", params.str("sessionId"))
            assertEquals("/bin/sh", params.str("command"))
            assertEquals(2, (params["args"] as JsonArray).size)
            assertEquals(Paths.get("/work/app").toAbsolutePath().toString(), params.str("cwd"))
            client.respond(create["id"]!!, buildJsonObject { put("terminalId", "term-1") })

            val wait = client.next()
            assertEquals("terminal/wait_for_exit", wait.str("method"))
            assertEquals("term-1", wait.obj("params").str("terminalId"))
            client.respond(wait["id"]!!, buildJsonObject { put("exitCode", 1) })

            val output = client.next()
            assertEquals("terminal/output", output.str("method"))
            client.respond(output["id"]!!, buildJsonObject { put("output", "1 test failed"); put("truncated", false) })

            val release = client.next()
            assertEquals("terminal/release", release.str("method"))
            client.respond(release["id"]!!, buildJsonObject {})

            val result = run.await()!!
            assertEquals(1, result.exitCode)
            assertEquals("1 test failed", result.output)
            assertTrue(!result.timedOut)
        }
    }

    @Test
    fun `a command that outlives its timeout is killed in the client terminal`() = runBlocking<Unit> {
        AcpTestClient().use { client ->
            client.start()
            val runner = AcpTerminalRunner(client.peer, clientHasTerminal = { true }, sessionIdFor = { it })
            val run = client.scope.async { runner.run(request.copy(timeoutSeconds = 1)) }

            val create = client.next()
            client.respond(create["id"]!!, buildJsonObject { put("terminalId", "term-2") })
            assertEquals("terminal/wait_for_exit", client.next().str("method"))
            // No answer to wait_for_exit: the timeout passes.
            val kill = client.next()
            assertEquals("terminal/kill", kill.str("method"))
            client.respond(kill["id"]!!, buildJsonObject {})
            val output = client.next()
            client.respond(output["id"]!!, buildJsonObject { put("output", "still running"); put("truncated", false) })
            val release = client.next()
            assertEquals("terminal/release", release.str("method"))
            client.respond(release["id"]!!, buildJsonObject {})

            val result = run.await()!!
            assertTrue(result.timedOut)
            assertEquals("still running", result.output)
        }
    }

    @Test
    fun `a client without a terminal leaves the command to a local process`() = runBlocking<Unit> {
        AcpTestClient().use { client ->
            val runner = AcpTerminalRunner(client.peer, clientHasTerminal = { false }, sessionIdFor = { it })

            assertNull(runner.run(request))
        }
    }
}
