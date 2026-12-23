package pl.jclab.refio.core.services.turn

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.api.StreamCallback
import pl.jclab.refio.core.api.TurnProfileOverrides
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.llm.ModelDefinitions
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.LLMRetryHandler
import pl.jclab.refio.core.services.TurnLoopConfig
import pl.jclab.refio.core.tools.base.ToolSchema
import pl.jclab.refio.core.logging.dualLogger

private val logger = dualLogger("TurnLLMCaller")

/**
 * Handles LLM invocation for turn execution.
 *
 * Responsibilities:
 * - Model selection (override, config, or default)
 * - LLM call execution with retry support
 * - Response format handling
 */
class TurnLLMCaller(
    private val llmClient: LLMClient,
    private val configService: ConfigService,
    private val retryHandler: LLMRetryHandler = LLMRetryHandler(llmClient),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * Call LLM with prompt.
     *
     * @param taskId Task ID for logging and tracking
     * @param mode Task mode (affects response format)
     * @param prompt Prompt with system message and conversation history
     * @param streamCallback Optional callback for streaming
     * @param model Optional model ID override
     * @param provider Optional provider override
     * @param profileOverrides Subagent profile overrides
     * @return LLM response with content, usage, and cost
     */
    suspend fun callLLM(
        taskId: String,
        mode: TaskMode,
        prompt: TurnPrompt,
        streamCallback: StreamCallback? = null,
        model: String? = null,
        provider: String? = null,
        profileOverrides: TurnProfileOverrides? = null,
        nativeToolSchemas: List<ToolSchema>? = null
    ): LLMResponse {
        val (modelId, providerName) = resolveModelSelection(
            mode = mode,
            taskId = taskId,
            model = model,
            provider = provider,
            profileOverrides = profileOverrides
        )

        logger.info { "[CALL_LLM] Final model selection: $providerName/$modelId" }

        val nativeToolsActive = !nativeToolSchemas.isNullOrEmpty()
        val responseFormat = if (nativeToolsActive) null else resolveResponseFormat(mode, providerName)
        val configuredEffort = configService.getTyped(ConfigKeys.GENERAL_REASONING_EFFORT, taskId)
        val thinkingEnabled = resolveThinkingEnabled(providerName, modelId, configuredEffort.isOn)
        val noEgressEnabled = configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED, taskId)
        val decisionTemperature = configService.getTyped<Double>(ConfigKeys.AGENT_DECISION_TEMPERATURE, taskId)
        // Retry budget for the decision call. Read here because this is the live retry site:
        // without it the handler's own defaults always won and the user-visible limits.max_retries
        // / limits.retry_delay_ms settings changed nothing.
        val maxAttempts = configService.getTyped(ConfigKeys.MAX_RETRIES, taskId)
        val retryDelayMs = configService.getTyped(ConfigKeys.RETRY_DELAY_MS, taskId)
        // A long task outlives model server restarts and model reloads: keep retrying for this
        // long instead of a fixed number of attempts. 0 brings back the attempt count above.
        val retryBudgetMs = configService.getTyped(ConfigKeys.LLM_RETRY_MAX_SECONDS, taskId) * 1000
        // Subagent override (if any) wins over the global level; otherwise the global effort
        // string flows only when thinking survived the capability gate.
        val reasoningEffortOverride = profileOverrides?.reasoningEffort
            ?: configuredEffort.toEffortString()?.takeIf { thinkingEnabled }
        if (profileOverrides?.reasoningEffort != null) {
            logger.info {
                "[CALL_LLM] Subagent reasoning_effort override: ${profileOverrides.reasoningEffort} " +
                    "(subagent=${profileOverrides.subagentName ?: "?"})"
            }
        }

        if (nativeToolsActive) {
            logger.info { "[NATIVE_TOOLS] Requesting: model=$modelId, tools=${nativeToolSchemas!!.size}, mode=$mode (response_format suppressed)" }
        }
        val extraKwargs = requestKwargs(nativeToolSchemas, prompt.cacheableSystemLength) +
            if (providerName == "ollama" && thinkingEnabled && nativeToolsActive &&
                configService.get(ConfigKeys.REPLAY_TOOL_THINKING.key, taskId = taskId) == "true"
            ) mapOf("replay_tool_thinking" to true) else emptyMap()

        return withContext(ioDispatcher) {
            // Route through the retry handler so a transient failure on the decision call - most
            // importantly an Ollama stream that aborts before the first token (contentBytes=0) on a
            // cold/slow model - is retried instead of killing the whole turn. The handler only
            // retries when NO chunk reached the UI yet (no duplicated output), which is exactly the
            // zero-byte-abort case observed on the e2e gate; a partially-streamed failure still
            // surfaces. No tool side effects have run at this point, so a clean re-call is safe.
            retryHandler.callWithRetry(
                provider = providerName,
                model = modelId,
                messages = prompt.messages,
                systemPrompt = prompt.systemPrompt,
                taskId = taskId,
                // Keep the "AgentTurnLoop" prefix (the call IS the decision turn) but suffix the
                // mode so PLAN and AGENT turns are distinguishable in the api-log Source column.
                source = "AgentTurnLoop:${mode.name}",
                maxRetries = maxAttempts,
                baseDelayMs = retryDelayMs,
                // Decision-turn temperature (ConfigKeys.AGENT_DECISION_TEMPERATURE, default 0.7).
                // The PLAN/AGENT turn picks the tool and emits the response-format envelope;
                // higher temperatures make small/local models more likely to deviate from the
                // contract (e.g. dump a whole file inline and hit the output-token cap →
                // truncated JSON → failed turn). Tunable per-deployment via config / Advanced UI.
                temperature = decisionTemperature,
                responseFormat = responseFormat,
                thinking = thinkingEnabled,
                reasoningEffort = reasoningEffortOverride,
                noEgressEnabled = noEgressEnabled,
                stream = streamCallback != null,
                onChunk = streamCallback,
                kwargs = extraKwargs,
                retryBudgetMs = retryBudgetMs
            )
        }
    }

    /**
     * Resolve model and provider selection based on overrides, request params, or config.
     *
     * Priority:
     * 1. Profile overrides (for subagents)
     * 2. Request parameters (from UI)
     * 3. Config-based (per operation type)
     */
    fun resolveModelSelection(
        mode: TaskMode,
        taskId: String,
        model: String?,
        provider: String?,
        profileOverrides: TurnProfileOverrides?
    ): ModelSelection {
        if (profileOverrides?.modelOverride != null && profileOverrides.providerOverride != null) {
            logger.info {
                "[MODEL_RESOLVE] Using profile override: ${profileOverrides.providerOverride}/${profileOverrides.modelOverride}"
            }
            return ModelSelection(profileOverrides.modelOverride, profileOverrides.providerOverride)
        }

        if (model != null && provider != null) {
            logger.info { "[MODEL_RESOLVE] Using request override: $provider/$model" }
            return ModelSelection(model, provider)
        }

        // If model is set but provider is missing, infer provider from model name
        if (model != null && provider == null) {
            val inferredProvider = llmClient.inferProvider(model)
            logger.info { "[MODEL_RESOLVE] Using request model with inferred provider: $inferredProvider/$model" }
            return ModelSelection(model, inferredProvider)
        }

        val operation = when (mode) {
            TaskMode.CHAT -> ModelOperation.DEFAULT
            TaskMode.PLAN -> ModelOperation.PLAN
            TaskMode.AGENT -> ModelOperation.CODING
        }
        val configModel = configService.getModel(operation, taskId)
        logger.info { "[MODEL_RESOLVE] Using config model: ${configModel.second}/${configModel.first}" }
        return ModelSelection(configModel.first, configModel.second)
    }

    /**
     * Gate the user's `thinking` request against the resolved model's capability.
     *
     * Some models advertised by upstream APIs (notably non-reasoning OpenAI Chat Completions
     * variants) reject the `thinking` parameter with HTTP 400 `Unknown parameter: 'thinking'`.
     * A known model that neither reasons nor thinks ([ModelDefinition.supportsReasoning] and
     * [ModelDefinition.supportsThinking] both false) gets `thinking = false`. Either flag is
     * enough to keep it: most reasoning models carry only `supportsReasoning`.
     *
     * Unknown models (no registry entry) pass through unchanged so locally-installed Ollama
     * / LM Studio / generic-OpenAI models keep working without per-id whitelisting.
     */
    fun resolveThinkingEnabled(provider: String, model: String, requested: Boolean): Boolean {
        if (!requested) return false
        val definition = ModelDefinitions.getDefinition(provider, model)
        if (definition != null && !definition.supportsThinking && !definition.supportsReasoning) {
            logger.info {
                "[CALL_LLM] Disabling thinking for $provider/$model - model definition declares no reasoning"
            }
            return false
        }
        return true
    }

    fun resolveResponseFormat(mode: TaskMode, provider: String?): Map<String, String>? {
        // Infergenic refuses response_format next to tools, and AGENT turns send tools.
        val isLocalProvider = provider.equals("ollama", ignoreCase = true) ||
            provider.equals("lmstudio", ignoreCase = true) ||
            provider.equals("infergenic", ignoreCase = true)

        return when {
            mode == TaskMode.CHAT -> null
            isLocalProvider -> null
            else -> mapOf("type" to "json_object")
        }
    }

    /**
     * Resolve max iterations from config or override.
     */
    fun resolveMaxIterations(
        config: TurnLoopConfig,
        profileOverrides: TurnProfileOverrides?
    ): Int {
        val override = profileOverrides?.maxIterationsOverride
        return if (override != null && override > 0) override else config.maxIterations
    }

    companion object {
        /**
         * Extra request fields of a turn's model call. Shared with the handoff note, which repeats
         * the turn's last request and must send the same fields to hit the same cached prefix.
         * The prompt-prefix cache boundary lets adapters that support it (currently Anthropic) place
         * a `cache_control` marker at the stable/volatile boundary; adapters that don't recognize
         * the key ignore it, so it is safe to send to every provider.
         */
        fun requestKwargs(nativeToolSchemas: List<ToolSchema>?, cacheableSystemLength: Int?): Map<String, Any> = buildMap {
            if (!nativeToolSchemas.isNullOrEmpty()) {
                put("native_tools", nativeToolSchemas)
            }
            cacheableSystemLength?.takeIf { it > 0 }?.let { put("cacheable_system_length", it) }
        }
    }
}

/**
 * Selected model and provider.
 */
data class ModelSelection(
    val model: String,
    val provider: String
)
