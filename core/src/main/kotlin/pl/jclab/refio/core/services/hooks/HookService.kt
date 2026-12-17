package pl.jclab.refio.core.services.hooks

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.config.HookDefinition
import pl.jclab.refio.core.config.HooksConfig
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.turn.TurnEventListener
import pl.jclab.refio.core.utils.GsonInstance
import java.util.concurrent.ConcurrentHashMap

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

/**
 * What one hook run came to. [Failed] means the hook itself did not work (it could not start, timed
 * out, exited with a code other than 0 and 2, wrote an answer that is not valid, or is configured
 * wrongly); its `on_failure` setting decides whether that blocks the action.
 */
internal sealed class HookOutcome {
    object Allow : HookOutcome()
    data class Block(val reason: String) : HookOutcome()
    data class Failed(val reason: String) : HookOutcome()
}

class HookService(
    private val configProvider: () -> HooksConfig?,
    private val hookExecutor: HookExecutor,
    private val notifyCallback: (String) -> Unit = {}
) {

    /** A hook with its `match` compiled and its `on_failure` setting resolved, once per configuration. */
    private class PreparedHook(
        val definition: HookDefinition,
        val index: Int,
        val matchRegex: Regex?,
        /** Why the hook cannot run as written; null when it can. */
        val invalid: String?,
        val blockOnFailure: Boolean,
    ) {
        val label: String get() = definition.command ?: definition.message ?: definition.action
    }

    private class Prepared(val source: HooksConfig, val byEvent: Map<String, List<PreparedHook>>)

    @Volatile
    private var prepared: Prepared? = null

    /** Failures already shown to the user in the current turn, as `taskId` to hook keys. */
    private val reportedFailures = ConcurrentHashMap<String, MutableSet<String>>()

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
     * Hooks after a block do not run. A hook that fails (see [HookOutcome.Failed]) blocks only
     * when it is set to `on_failure: block` on an event that can block; otherwise it lets the
     * action go ahead. Either way the user is told, once per hook and turn.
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
        val taskId = variables["taskId"].orEmpty()
        if (eventName == EVENT_ON_TURN_END) {
            // The turn is over: a hook that fails in the next one is reported again.
            reportedFailures.remove(taskId)
        }
        if (eventName !in EVENTS) {
            logger.warn { "[HOOK] Unknown event: $eventName" }
            return HookDecision.ALLOW
        }
        val config = configProvider() ?: return HookDecision.ALLOW
        val hooks = preparedFor(config)[eventName].orEmpty()
        val matching = hooks.filter { matchesFilter(eventName, it, variables) }
        if (matching.isEmpty()) return HookDecision.ALLOW

        val payload by lazy { buildPayload(eventName, variables, input) }
        val environment by lazy { buildEnvironment(eventName, variables) }
        // A stopped turn must not wait long for its cleanup hooks.
        val timeoutCap = if (eventName == EVENT_ON_TURN_END && variables["stopReason"] == STOP_REASON_CANCELLED) {
            CANCELLED_TURN_END_TIMEOUT_MS
        } else {
            Long.MAX_VALUE
        }

        // Hook commands wait for their process (up to their timeout); run them on the IO
        // dispatcher so the suspend turn path never blocks its caller thread.
        return withContext(Dispatchers.IO) {
            for (hook in matching) {
                val decision = when (val outcome = executeHook(hook, variables, listener, timeoutCap) { payload to environment }) {
                    HookOutcome.Allow -> HookDecision.ALLOW
                    is HookOutcome.Block -> HookDecision(blocked = true, reason = outcome.reason)
                    is HookOutcome.Failed -> {
                        logger.warn { "[HOOK] $eventName hook '${hook.label}' failed: ${outcome.reason}" }
                        reportFailure(eventName, hook, outcome.reason, taskId, listener)
                        if (hook.blockOnFailure) {
                            HookDecision(
                                blocked = true,
                                reason = "hook '${hook.label}' failed (${outcome.reason}); it is set to on_failure: block",
                            )
                        } else {
                            HookDecision.ALLOW
                        }
                    }
                }
                if (decision.blocked) {
                    logger.info { "[HOOK] $eventName blocked by a hook: ${decision.reason}" }
                    if (stopOnBlock) return@withContext decision
                }
            }
            HookDecision.ALLOW
        }
    }

    /** The hooks of [config] by event, checked and compiled once per configuration. */
    private fun preparedFor(config: HooksConfig): Map<String, List<PreparedHook>> {
        prepared?.takeIf { it.source == config }?.let { return it.byEvent }
        configWarnings(config).forEach { warning -> logger.warn { "[HOOK] $warning" } }
        val byEvent = hookLists(config).associate { (event, list) ->
            event to list.mapIndexed { index, hook -> prepare(event, index, hook) }
        }
        prepared = Prepared(config, byEvent)
        return byEvent
    }

    private fun prepare(event: String, index: Int, hook: HookDefinition): PreparedHook {
        val regex = compileMatch(hook.match)
        return PreparedHook(
            definition = hook,
            index = index,
            matchRegex = regex.getOrNull(),
            invalid = if (regex.isFailure) "bad match regex '${hook.match}'" else null,
            blockOnFailure = event in BLOCKING_EVENTS && hook.onFailure?.trim()?.lowercase() == ON_FAILURE_BLOCK,
        )
    }

    private fun matchesFilter(eventName: String, hook: PreparedHook, variables: Map<String, String>): Boolean {
        val modes = hook.definition.modes
        if (modes != null && modes.isNotEmpty()) {
            val currentMode = variables["mode"] ?: return true
            if (currentMode !in modes) return false
        }

        // A hook whose pattern does not compile runs and fails, so the user hears about it.
        val regex = hook.matchRegex ?: return true
        val subject = if (eventName == EVENT_ON_TURN_END) variables["stopReason"] else variables["toolName"]
        return subject == null || regex.containsMatchIn(subject)
    }

    private suspend fun executeHook(
        hook: PreparedHook,
        variables: Map<String, String>,
        listener: TurnEventListener?,
        timeoutCap: Long,
        commandInput: () -> Pair<String, Map<String, String>>,
    ): HookOutcome {
        hook.invalid?.let { return HookOutcome.Failed("invalid hook: $it") }
        val definition = hook.definition
        return try {
            when (definition.action) {
                "run_command" -> {
                    val command = definition.command
                        ?: return HookOutcome.Failed("invalid hook: run_command without command")
                    val timeout = minOf(definition.timeout ?: DEFAULT_TIMEOUT_MS, timeoutCap)
                    val (stdin, environment) = commandInput()
                    outcomeOf(hookExecutor.runCommand(command, variables, timeout, stdin, environment), timeout)
                }
                "notify" -> {
                    val message = definition.message
                        ?: return HookOutcome.Failed("invalid hook: notify without message")
                    val taskId = variables["taskId"].orEmpty()
                    hookExecutor.notify(message, variables) { text ->
                        notifyCallback(text)
                        listener?.onHookNotice(taskId, text)
                    }
                    HookOutcome.Allow
                }
                else -> HookOutcome.Failed("invalid hook: unknown action '${definition.action}'")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HookOutcome.Failed("could not start: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Tells the user that [hook] failed, once per hook and turn of [taskId]. */
    private fun reportFailure(
        eventName: String,
        hook: PreparedHook,
        reason: String,
        taskId: String,
        listener: TurnEventListener?,
    ) {
        val reported = reportedFailures.computeIfAbsent(taskId) { ConcurrentHashMap.newKeySet() }
        if (!reported.add("$eventName#${hook.index}")) return
        val effect = when {
            eventName !in BLOCKING_EVENTS -> ""
            hook.blockOnFailure -> " The action was blocked (on_failure: block)."
            else -> " The action went ahead (on_failure: allow)."
        }
        listener?.onHookNotice(taskId, "Hook '${hook.label}' ($eventName) failed: $reason.$effect")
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
            variables["stopReason"]?.let { put("REFIO_STOP_REASON", it) }
        }

    companion object {
        /** Exit code by which a hook command blocks the action it was asked about. */
        const val BLOCK_EXIT_CODE = 2

        /** How much of a tool's result a hook receives on stdin. */
        const val MAX_TOOL_RESULT_CHARS = 8 * 1024

        /** Fired once for every turn that started, after it ended, whatever ended it. */
        const val EVENT_ON_TURN_END = "on_turn_end"

        /** The longest an `on_turn_end` hook may run after the turn was cancelled. */
        const val CANCELLED_TURN_END_TIMEOUT_MS = 10_000L

        private const val DEFAULT_TIMEOUT_MS = 30_000L
        private const val STOP_REASON_CANCELLED = "CANCELLED"
        private const val NO_REASON = "no reason given"
        private const val ON_FAILURE_ALLOW = "allow"
        private const val ON_FAILURE_BLOCK = "block"

        private val EVENTS = setOf(
            "before_turn_loop", "after_turn_loop", "before_tool", "after_tool", "before_turn_end",
            "on_agent_complete", "on_agent_error", EVENT_ON_TURN_END,
        )

        /**
         * Events whose action a failing hook may block. `before_turn_end` is left out on purpose:
         * a block there sends the model back to work, and the model cannot repair a broken hook.
         */
        private val BLOCKING_EVENTS = setOf("before_turn_loop", "before_tool")

        private fun hookLists(config: HooksConfig): List<Pair<String, List<HookDefinition>>> = listOf(
            "before_turn_loop" to config.beforeTurnLoop,
            "after_turn_loop" to config.afterTurnLoop,
            "before_tool" to config.beforeTool,
            "after_tool" to config.afterTool,
            "before_turn_end" to config.beforeTurnEnd,
            "on_agent_complete" to config.onAgentComplete,
            "on_agent_error" to config.onAgentError,
            EVENT_ON_TURN_END to config.onTurnEnd,
        ).map { (event, list) -> event to list.orEmpty() }

        private fun compileMatch(pattern: String?): Result<Regex?> =
            if (pattern == null) Result.success(null) else runCatching { Regex(pattern) }

        /**
         * What is wrong in [config]'s hooks, one line each, named by their YAML path: a `match`
         * that is not a valid regular expression, an `on_failure` value other than `allow` and
         * `block`, and `on_failure: block` on an event where a failure cannot block anything.
         */
        fun configWarnings(config: HooksConfig): List<String> = buildList {
            hookLists(config).forEach { (event, hooks) ->
                hooks.forEachIndexed { index, hook ->
                    val path = "hooks.$event[$index]"
                    compileMatch(hook.match).exceptionOrNull()?.let { error ->
                        val detail = error.message?.lineSequence()?.firstOrNull().orEmpty()
                        add("$path: bad match regex '${hook.match}' ($detail); the hook fails every time it runs")
                    }
                    when (hook.onFailure?.trim()?.lowercase()) {
                        null, ON_FAILURE_ALLOW -> Unit
                        ON_FAILURE_BLOCK -> if (event !in BLOCKING_EVENTS) {
                            add(
                                "$path: on_failure: block has no effect on this event; " +
                                    "only before_turn_loop and before_tool can be blocked by a failing hook"
                            )
                        }
                        else -> add("$path: unknown on_failure '${hook.onFailure}'; using allow (valid values: allow, block)")
                    }
                }
            }
        }

        /**
         * What a finished command means. Exit code 2 blocks, with stderr (or else stdout) as the
         * reason. Exit code 0 allows, unless stdout is a JSON object: then `"decision": "block"`
         * blocks, no decision or `allow` / `approve` allows, and any other decision is a failure;
         * stdout that starts like JSON but is not a JSON object (or was cut at the output limit)
         * is a failure too. Any other exit code, a timeout and a start error are failures.
         */
        internal fun outcomeOf(result: HookExecutor.CommandResult, timeoutMs: Long): HookOutcome {
            if (result.timedOut) return HookOutcome.Failed("timed out after $timeoutMs ms")
            val exitCode = result.exitCode
                ?: return HookOutcome.Failed("could not start: ${result.error ?: "unknown error"}")
            val stdout = result.output?.trim().orEmpty()
            if (exitCode == BLOCK_EXIT_CODE) {
                val reason = result.stderr?.trim().orEmpty().ifBlank { stdout }.ifBlank { NO_REASON }
                return HookOutcome.Block(reason)
            }
            if (exitCode != 0) return HookOutcome.Failed("exited with code $exitCode")
            if (!stdout.startsWith("{")) return HookOutcome.Allow
            if (result.outputTruncated) return HookOutcome.Failed("output too large")
            val json = runCatching { JsonParser.parseString(stdout) }.getOrNull()
                ?.takeIf { it.isJsonObject }?.asJsonObject
                ?: return HookOutcome.Failed("invalid JSON on stdout")
            val decisionElement = json.get("decision") ?: return HookOutcome.Allow
            val decision = decisionElement.takeIf { it.isJsonPrimitive }?.asString
            return when {
                decision.equals("block", ignoreCase = true) -> {
                    val reason = json.get("reason")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                    HookOutcome.Block(reason?.ifBlank { null } ?: NO_REASON)
                }
                decision.equals("allow", ignoreCase = true) || decision.equals("approve", ignoreCase = true) ->
                    HookOutcome.Allow
                else -> HookOutcome.Failed("unknown decision '${decision ?: decisionElement}'")
            }
        }
    }
}
