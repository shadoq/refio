package pl.jclab.refio.core.services.turn

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.debug.TurnStopReason
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.hooks.HookService

private val logger = dualLogger("TurnEndHook")

/**
 * Fires the `on_turn_end` hooks exactly once around a turn that has started, whatever ends it: a
 * result (its stop reason), an exception (`EXCEPTION`) or a cancel (`CANCELLED`, with who stopped
 * it). The hooks only observe: their outcome never changes the turn's result or exception.
 */
class TurnEndHook(private val hookService: HookService?) {

    suspend fun around(
        taskId: String,
        mode: TaskMode,
        agentName: String,
        depth: Int,
        listener: TurnEventListener?,
        turn: suspend () -> TurnResult,
    ): TurnResult {
        if (hookService == null) return turn()
        val base = mapOf(
            "taskId" to taskId,
            "mode" to mode.name,
            "agentName" to agentName,
            "depth" to depth.toString(),
        )
        val result = try {
            turn()
        } catch (e: CancellationException) {
            val source = CancelSource.of(e)
            // The turn's coroutine is cancelled; the hooks still run (capped at a short limit).
            val variables = base + mapOf(
                "success" to "false",
                "stopReason" to TurnStopReason.CANCELLED.name,
                "interruptedBy" to source.hookValue,
            )
            withContext(NonCancellable) { fire(variables, listener) }
            throw e
        } catch (e: Exception) {
            fire(base + mapOf(
                "success" to "false",
                "stopReason" to TurnStopReason.EXCEPTION.name,
                "error" to (e.message ?: e.javaClass.simpleName),
            ), listener)
            throw e
        }
        val variables = buildMap {
            putAll(base)
            put("iterations", result.iterations.toString())
            put("success", result.success.toString())
            put("stopReason", result.stopReason.name)
            if (result.stopReason == TurnStopReason.STREAM_GUARDRAIL) put("error", result.response)
        }
        fire(variables, listener)
        return result
    }

    /** Runs the hooks; an error in them never replaces the turn's own result or exception. */
    private suspend fun fire(variables: Map<String, String>, listener: TurnEventListener?) {
        try {
            hookService?.trigger(HookService.EVENT_ON_TURN_END, variables, listener)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn { "[HOOK] on_turn_end hooks failed: ${e.message}" }
        }
    }
}
