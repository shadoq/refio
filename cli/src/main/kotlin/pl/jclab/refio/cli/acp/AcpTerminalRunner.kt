package pl.jclab.refio.cli.acp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.tools.CommandRunRequest
import pl.jclab.refio.core.tools.CommandRunResult
import pl.jclab.refio.core.tools.CommandRunner

private val logger = dualLogger("AcpTerminalRunner")

/**
 * Runs `run_terminal_command` in the IDE's own terminal (`terminal/create`, `terminal/wait_for_exit`,
 * `terminal/output`, `terminal/release`), so the user sees the command run where they work. Used only
 * when the client said it has a terminal; otherwise it declines and the tool starts a local process.
 *
 * The command's rules and the approval already ran in the tool; this only executes. A timeout kills
 * the terminal and keeps the output so far; a cancelled turn kills it too. The terminal is always
 * released, since the client holds its output until then.
 */
class AcpTerminalRunner(
    private val peer: AcpPeer,
    /** True when the client advertised `terminal` in its capabilities. */
    private val clientHasTerminal: () -> Boolean,
    /** The ACP session a task's command belongs to, or null when there is none. */
    private val sessionIdFor: (taskId: String?) -> String?,
) : CommandRunner {

    override suspend fun run(request: CommandRunRequest): CommandRunResult? {
        if (!clientHasTerminal()) {
            return null
        }
        val sessionId = sessionIdFor(request.taskId) ?: return null
        val created = peer.request("terminal/create", buildJsonObject {
            put("sessionId", sessionId)
            put("command", request.shellCommand.first())
            put("args", JsonArray(request.shellCommand.drop(1).map { JsonPrimitive(it) }))
            put("cwd", request.workingDirectory.toAbsolutePath().toString())
            // Bytes, not characters: room for multi-byte text, the tool cuts to its own limit anyway.
            put("outputByteLimit", request.maxOutputChars.toLong() * BYTES_PER_CHAR)
        })
        val terminalId = (created as? JsonObject)?.str("terminalId")
            ?: throw IllegalStateException("The IDE created no terminal (no terminalId in its answer)")
        val ids = buildJsonObject {
            put("sessionId", sessionId)
            put("terminalId", terminalId)
        }
        logger.info { "[ACP] command in client terminal $terminalId: ${request.command}" }
        try {
            val exit = withTimeoutOrNull(request.timeoutSeconds * 1000) {
                peer.request("terminal/wait_for_exit", ids) as? JsonObject ?: JsonObject(emptyMap())
            }
            if (exit == null) {
                peer.request("terminal/kill", ids)
            }
            val output = peer.request("terminal/output", ids) as? JsonObject ?: JsonObject(emptyMap())
            val exitStatus = output["exitStatus"] as? JsonObject
            return CommandRunResult(
                output = output.str("output") ?: "",
                exitCode = exit?.int("exitCode") ?: exitStatus?.int("exitCode"),
                timedOut = exit == null,
                outputTruncated = (output["truncated"] as? JsonPrimitive)?.booleanOrNull ?: false,
            )
        } catch (e: CancellationException) {
            quietly("terminal/kill", ids)
            throw e
        } finally {
            quietly("terminal/release", ids)
        }
    }

    /** A clean-up request that must go out even from a cancelled turn and must not hang it. */
    private suspend fun quietly(method: String, ids: JsonObject) {
        withContext(NonCancellable) {
            withTimeoutOrNull(CLEANUP_TIMEOUT_MS) {
                runCatching { peer.request(method, ids) }
                    .onFailure { logger.warn { "[ACP] $method failed: ${it.message}" } }
            }
        }
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    private companion object {
        const val BYTES_PER_CHAR = 4L
        const val CLEANUP_TIMEOUT_MS = 5_000L
    }
}
