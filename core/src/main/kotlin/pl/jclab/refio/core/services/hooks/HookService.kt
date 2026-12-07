package pl.jclab.refio.core.services.hooks

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.config.HookDefinition
import pl.jclab.refio.core.config.HooksConfig
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.turn.TurnEventListener
import pl.jclab.refio.core.utils.GsonInstance

private val logger = dualLogger("HookService")

/** What a hook said about the action it was asked about. */
data class HookDecision(val blocked: Boolean, val reason: String? = null) {
    companion object {
        val ALLOW = HookDecision(blocked = false)
    }
}

/**
 * Data a hook reads on stdin next to the `{key}` variables. Too large or too free-form to be
 * substituted into a command line, so it only travels in the JSON payload.
 */
data class HookInput(
    /** The tool call's arguments as the model sent them (a JSON object). */
    val toolArgs: String? = null,
    /** The tool's result text; cut to [HookService.MAX_TOOL_RESULT_CHARS] in the payload. */
    val toolResult: String? = null,
    /** The user's message that starts the turn (for `before_turn_end`: the request being worked on). */
    val userInput: String? = null,
    /** The answer the agent is about to end its turn with; cut like [toolResult]. */
    val finalResponse: String? = null,
)

class HookService(
    private val configProvider: () -> HooksConfig?,
    private val hookExecutor: HookExecutor,
    private val notifyCallback: (String) -> Unit = {}
) {

    /**
     * Runs the hooks of [eventName] for their side effects only; a block they return is ignored.
     * `notify` hooks reach [listener] as well as the module-wide callback.
     */
    suspend fun trigger(
        eventName: String,
        variables: Map<String, String>,
        listener: TurnEventListener? = null,
        input: HookInput = HookInput(),
    ) {
        runHooks(eventName, variables, listener, input, stopOnBlock = false)
    }

    /**
     * Runs the hooks of [eventName] in order and returns the first block, or [HookDecision.ALLOW].
     * Hooks after a block do not run. A hook that fails, times out or exits with any code other
     * than 2 never blocks.
     */
    suspend fun decide(
        eventName: String,
        variables: Map<String, String>,
        listener: TurnEventListener? = null,
        input: HookInput = HookInput(),
    ): HookDecision = runHooks(eventName, variables, listener, input, stopOnBlock = true)

    private suspend fun runHooks(
        eventName: String,
        variables: Map<String, String>,
        listener: TurnEventListener?,
        input: HookInput,
        stopOnBlock: Boolean,
    ): HookDecision {
        val config = configProvider() ?: return HookDecision.ALLOW
        val hooks = getHooksForEvent(config, eventName) ?: return HookDecision.ALLOW
        val matching = hooks.filter { matchesFilter(it, variables) }
        if (matching.isEmpty()) return HookDecision.ALLOW

        val payload by lazy { buildPayload(eventName, variables, input) }
        val environment by lazy { buildEnvironment(eventName, variables) }

        // Hook commands block in Process.waitFor (up to their timeout); run them on the
        // IO dispatcher so the suspend turn path never blocks its caller thread.
        return withContext(Dispatchers.IO) {
            for (hook in matching) {
                val decision = executeHook(hook, variables, listener) { payload to environment }
                if (decision.blocked) {
                    logger.info { "[HOOK] $eventName blocked by a hook: ${decision.reason}" }
                    if (stopOnBlock) return@withContext decision
                }
            }
            HookDecision.ALLOW
        }
    }

    private fun getHooksForEvent(config: HooksConfig, eventName: String): List<HookDefinition>? {
        return when (eventName) {
            "before_turn_loop" -> config.beforeTurnLoop
            "after_turn_loop" -> config.afterTurnLoop
            "before_tool" -> config.beforeTool
            "after_tool" -> config.afterTool
            "before_turn_end" -> config.beforeTurnEnd
            "on_agent_complete" -> config.onAgentComplete
            "on_agent_error" -> config.onAgentError
            else -> {
                logger.warn { "[HOOK] Unknown event: $eventName" }
                null
            }
        }
    }

    private fun matchesFilter(hook: HookDefinition, variables: Map<String, String>): Boolean {
        val modes = hook.modes
        if (modes != null && modes.isNotEmpty()) {
            val currentMode = variables["mode"] ?: return true
            if (currentMode !in modes) return false
        }

        val matchPattern = hook.match
        if (matchPattern != null) {
            val toolName = variables["toolName"] ?: return true
            if (!Regex(matchPattern).containsMatchIn(toolName)) return false
        }

        return true
    }

    private fun executeHook(
        hook: HookDefinition,
        variables: Map<String, String>,
        listener: TurnEventListener?,
        commandInput: () -> Pair<String, Map<String, String>>,
    ): HookDecision {
        try {
            when (hook.action) {
                "run_command" -> {
                    val command = hook.command
                    if (command == null) {
                        logger.warn { "[HOOK] run_command hook missing 'command' field" }
                        return HookDecision.ALLOW
                    }
                    val timeout = hook.timeout ?: 30_000L
                    val (stdin, environment) = commandInput()
                    val result = hookExecutor.runCommand(command, variables, timeout, stdin, environment)
                    if (!result.success && result.exitCode != BLOCK_EXIT_CODE) {
                        logger.warn { "[HOOK] run_command failed: ${result.error}" }
                    }
                    return decisionOf(result)
                }
                "notify" -> {
                    val message = hook.message
                    if (message == null) {
                        logger.warn { "[HOOK] notify hook missing 'message' field" }
                        return HookDecision.ALLOW
                    }
                    val taskId = variables["taskId"].orEmpty()
                    hookExecutor.notify(message, variables) { text ->
                        notifyCallback(text)
                        listener?.onHookNotice(taskId, text)
                    }
                }
                else -> {
                    logger.warn { "[HOOK] Unknown action: ${hook.action}" }
                }
            }
        } catch (e: Exception) {
            logger.warn { "[HOOK] Hook execution failed: ${e.message}" }
        }
        return HookDecision.ALLOW
    }

    private fun buildPayload(eventName: String, variables: Map<String, String>, input: HookInput): String {
        val json = JsonObject()
        json.addProperty("event", eventName)
        for ((key, value) in variables) {
            val flag = if (key == "success") value.toBooleanStrictOrNull() else null
            if (flag != null) {
                json.addProperty(key, flag)
            } else {
                json.addProperty(key, value)
            }
        }
        input.toolArgs?.let { args ->
            val parsed = runCatching { JsonParser.parseString(args) }.getOrNull()?.takeIf { it.isJsonObject }
            json.add("toolArgs", parsed ?: JsonPrimitive(args))
        }
        input.toolResult?.let { result ->
            json.addProperty("toolResult", result.take(MAX_TOOL_RESULT_CHARS))
            if (result.length > MAX_TOOL_RESULT_CHARS) {
                json.addProperty("toolResultTruncated", true)
            }
        }
        input.userInput?.let { json.addProperty("userInput", it) }
        input.finalResponse?.let { json.addProperty("finalResponse", it.take(MAX_TOOL_RESULT_CHARS)) }
        return GsonInstance.gson.toJson(json)
    }

    private fun buildEnvironment(eventName: String, variables: Map<String, String>): Map<String, String> =
        buildMap {
            put("REFIO_EVENT", eventName)
            variables["taskId"]?.let { put("REFIO_TASK_ID", it) }
            variables["toolName"]?.let { put("REFIO_TOOL_NAME", it) }
        }

    companion object {
        /** Exit code by which a hook command blocks the action it was asked about. */
        const val BLOCK_EXIT_CODE = 2

        /** How much of a tool's result a hook receives on stdin. */
        const val MAX_TOOL_RESULT_CHARS = 8 * 1024

        private const val NO_REASON = "no reason given"

        /**
         * Exit code 2 blocks, with stderr (or else stdout) as the reason. Exit code 0 blocks only
         * when stdout is a JSON object with `"decision": "block"`. Anything else allows.
         */
        internal fun decisionOf(result: HookExecutor.CommandResult): HookDecision {
            val stdout = result.output?.trim().orEmpty()
            if (result.exitCode == BLOCK_EXIT_CODE) {
                val reason = result.stderr?.trim().orEmpty().ifBlank { stdout }.ifBlank { NO_REASON }
                return HookDecision(blocked = true, reason = reason)
            }
            if (result.exitCode != 0 || !stdout.startsWith("{")) {
                return HookDecision.ALLOW
            }
            val json = runCatching { JsonParser.parseString(stdout) }.getOrNull()
                ?.takeIf { it.isJsonObject }?.asJsonObject
                ?: return HookDecision.ALLOW
            val decision = json.get("decision")?.takeIf { it.isJsonPrimitive }?.asString
            if (!decision.equals("block", ignoreCase = true)) {
                return HookDecision.ALLOW
            }
            val reason = json.get("reason")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            return HookDecision(blocked = true, reason = reason?.ifBlank { null } ?: NO_REASON)
        }
    }
}
