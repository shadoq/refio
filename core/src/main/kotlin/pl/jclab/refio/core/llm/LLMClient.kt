package pl.jclab.refio.core.llm

import io.ktor.client.HttpClient
import pl.jclab.refio.core.api.StreamCallback
import pl.jclab.refio.core.api.StreamChunk
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.adapters.AnthropicAdapter
import pl.jclab.refio.core.llm.adapters.GenericOpenAIAdapter
import pl.jclab.refio.core.llm.adapters.GeminiAdapter
import pl.jclab.refio.core.llm.adapters.InfergenicAdapter
import pl.jclab.refio.core.llm.adapters.LLMKtorClientFactory
import pl.jclab.refio.core.llm.adapters.LMStudioAdapter
import pl.jclab.refio.core.llm.adapters.OllamaAdapter
import pl.jclab.refio.core.llm.adapters.OpenAIAdapter
import pl.jclab.refio.core.llm.adapters.OpenRouterAdapter
import pl.jclab.refio.core.llm.adapters.ZAIAdapter
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.llm.streaming.StreamAbortedException
import pl.jclab.refio.core.llm.streaming.StreamGuardrail
import pl.jclab.refio.core.llm.streaming.StreamGuardrails
import pl.jclab.refio.core.llm.streaming.OutputSizeLimiter
import pl.jclab.refio.core.services.logging.coreLogger
import pl.jclab.refio.core.services.monitoring.GlobalMetrics

private val logger = coreLogger("LLMClient")

/**
 * Unified LLM client that automatically selects the appropriate adapter.
 *
 * Example:
 * ```
 * val client = LLMClient(configService)
 *
 * // Use Ollama (local)
 * val response = client.complete(
 *     provider = "ollama",
 *     model = "qwen2.5:7b",
 *     messages = listOf(LLMMessage(role = "user", content = "Hello")),
 *     taskId = "task-123",
 *     apiLogRepository = apiLogRepo
 * )
 *
 * // Use OpenAI
 * val response = client.complete(
 *     provider = "openai",
 *     model = "gpt-4o-mini",
 *     messages = listOf(LLMMessage(role = "user", content = "Hello"))
 * )
 *
 * // Use Anthropic
 * val response = client.complete(
 *     provider = "anthropic",
 *     model = "claude-3-5-sonnet-20241022",
 *     messages = listOf(LLMMessage(role = "user", content = "Hello"))
 * )
 * ```
 */
class LLMClient(
    private val configService: pl.jclab.refio.core.services.ConfigService? = null,
    // Persistence sinks for auto-attribution of LLM cost. When a caller passes
    // taskId / subtaskId, complete() will increment the matching row after a
    // successful response. Optional so unit tests and standalone usage still work.
    private val taskRepository: pl.jclab.refio.core.db.repositories.TaskRepository? = null,
    private val subtaskRepository: pl.jclab.refio.core.db.repositories.SubtaskRepository? = null,
    // Test seam: when supplied, every adapter is built with this HttpClient instead of one from
    // the pool. Mirrors the per-adapter `httpClientOverride` so LLMClient can be exercised against
    // a Ktor MockEngine without real network I/O.
    private val httpClientOverride: HttpClient? = null,
    private val networkPolicy: pl.jclab.refio.core.security.NetworkPolicy? =
        configService?.let { pl.jclab.refio.core.security.NetworkPolicy(it) }
) {
    // Bug #18: Load HTTP client configuration from database
    private val httpClientConfig: HttpClientConfig by lazy {
        HttpClientConfig.fromConfigService(configService)
    }

    private val ktorLogger = dualLogger("LLMClient")

    /**
     * Pool of reusable HttpClients keyed by `provider:model`.
     *
     * Only the (expensive, CIO-thread-pool-backed) HttpClient is pooled — NOT the adapter. The
     * adapter is rebuilt per request so its `taskId`/`subtaskId`/`source` reflect the ACTUAL call.
     * Pooling the adapter instead (the previous design) baked the first request's attribution into
     * every later one: a PLAN turn or a title-generation call reusing the qwen `Chat` adapter logged
     * `source="Chat"` and was attributed to an earlier session's task. Building a fresh, cheap adapter
     * over the shared client keeps client reuse while making api-log attribution per-request.
     */
    private val httpClientPool = java.util.concurrent.ConcurrentHashMap<String, HttpClient>()

    data class PreparedRequestPayload(
        val systemMessages: List<String>,
        val messages: List<LLMMessage>,
        val estimatedInputTokens: Int
    )

    companion object {
        /** Providers with a registered adapter — checked before a client is pooled for the key. */
        private val SUPPORTED_PROVIDERS = setOf(
            "ollama", "openai", "anthropic", "gemini",
            "lmstudio", "generic_openai", "zai", "openrouter", "infergenic"
        )

        /**
         * Reply limit for a call that names none: the model's own limit when it is known, null when it
         * is not (the adapter then uses `limits.max_output_size`).
         *
         * Providers reject a request whose prompt and reply limit together exceed the window, so a long
         * prompt lowers the result, but never below what [configuredLimit] alone would have given.
         */
        internal fun defaultOutputLimit(
            provider: String,
            model: String,
            estimatedInputTokens: Int,
            configuredLimit: () -> Int,
        ): Int? {
            val definition = ModelDefinitions.getDefinition(provider, model) ?: return null
            val modelLimit = definition.maxOutputTokens?.takeIf { it > 0 } ?: return null
            // The estimate leaves out tool schemas and can be off, hence a tenth of the window spare.
            val room = definition.maxContext - definition.maxContext / 10 - estimatedInputTokens
            // The OpenAI adapter multiplies the limit of reasoning models afterwards.
            val multiplier = definition.reasoningTokensMultiplier.takeIf { provider.equals("openai", ignoreCase = true) } ?: 1.0
            val fitting = (room / multiplier).toInt()
            return if (fitting >= modelLimit) modelLimit else maxOf(fitting, minOf(configuredLimit(), modelLimit))
        }

        fun prepareRequestPayload(
            messages: List<LLMMessage>,
            systemPrompt: String? = null,
            contextContent: String? = null,
            systemMessages: List<String> = emptyList()
        ): PreparedRequestPayload {
            val allSystemMessages = buildList {
                addAll(systemMessages.filter { it.isNotBlank() })
                if (!systemPrompt.isNullOrBlank()) add(systemPrompt)
            }

            val finalMessages = injectContextAsUserMessage(messages, contextContent)
            val estimatedTokens = TokenEstimator.estimateRequestTokens(
                messages = finalMessages,
                systemPrompt = null,
                systemMessages = allSystemMessages
            )

            return PreparedRequestPayload(
                systemMessages = allSystemMessages,
                messages = finalMessages,
                estimatedInputTokens = estimatedTokens
            )
        }

        private fun injectContextAsUserMessage(
            messages: List<LLMMessage>,
            contextContent: String?
        ): List<LLMMessage> {
            if (contextContent.isNullOrBlank()) return messages

            val lastUserIndex = messages.indexOfLast { it.role == "user" }
            if (lastUserIndex >= 0) {
                val mutableMessages = messages.toMutableList()
                mutableMessages.add(lastUserIndex, LLMMessage(role = "user", content = contextContent))
                return mutableMessages.toList()
            }

            return messages + LLMMessage(role = "user", content = contextContent)
        }
    }
    /**
     * Send completion request to LLM provider (unified streaming).
     *
     * This is the SINGLE entry point for all LLM requests. Supports both streaming
     * and non-streaming modes with identical response handling.
     *
     * @param provider Provider name (ollama, openai, anthropic, openrouter)
     * @param model Model identifier
     * @param messages Conversation messages
     * @param systemPrompt Optional system prompt
     * @param maxTokens Maximum tokens to generate
     * @param temperature Sampling temperature
     * @param responseFormat Response format specification (OpenAI/OpenRouter only)
     * @param thinking Enable thinking mode (Anthropic Claude 3.5+ only)
     * @param noEgressEnabled If true, blocks external network calls
     * @param stream If true, streams response and calls onChunk callback
     * @param onChunk Callback for streaming chunks (only used when stream=true)
     * @param taskId For API logging
     * @param subtaskId For API logging
     * @param source Source of request: "Chat", "StepPlanner", "ToolSelector", etc.
     * @param contextContent Optional context content to inject as [user] message before last user prompt
     * @param kwargs Additional provider-specific parameters
     * @return LLMResponse with generated text and metadata (ALWAYS returned, regardless of streaming)
     * @throws IllegalArgumentException If provider is unknown
     * @throws NoEgressViolationException If no-egress is enabled and cloud provider is used
     * @throws Exception On API errors
     */
    suspend fun complete(
        provider: String,
        model: String,
        messages: List<LLMMessage>,
        systemPrompt: String? = null,
        maxTokens: Int? = null,
        temperature: Double = 0.7,
        responseFormat: Map<String, Any>? = null,
        thinking: Boolean = false,
        reasoningEffort: String? = null,
        noEgressEnabled: Boolean = false,
        stream: Boolean = false,
        onChunk: StreamCallback? = null,
        taskId: String? = null,
        subtaskId: String? = null,
        source: String? = null,
        contextContent: String? = null,
        systemMessages: List<String> = emptyList(),
        kwargs: Map<String, Any> = emptyMap()
    ): LLMResponse {
        val callStartMs = System.currentTimeMillis()
        val preparedRequest = prepareRequestPayload(
            messages = messages,
            systemPrompt = systemPrompt,
            contextContent = contextContent,
            systemMessages = systemMessages
        )
        val allSystemMessages = preparedRequest.systemMessages

        // No-egress enforcement: consult NetworkPolicy directly so internal callers (editing tools,
        // webpage summarizer, etc.) cannot bypass no-egress by omitting the boolean parameter.
        val effectiveNoEgress = noEgressEnabled || (networkPolicy?.isNoEgressEnabled(taskId) == true)

        logger.info {
            "[LLM_CLIENT] Starting request to: $provider/$model " +
                    "messages: ${messages.size} systemMessages: ${allSystemMessages.size} " +
                    "max_tokens: $maxTokens temperature: $temperature stream: $stream " +
                    "response_format: $responseFormat thinking: $thinking noEgress: $effectiveNoEgress"
        }

        // Known local providers are allowed only if their endpoint is actually local.
        // All other providers are blocked.
        if (effectiveNoEgress) {
            val providerLower = provider.lowercase()
            val localProviders = listOf("ollama", "lmstudio", InfergenicAdapter.PROVIDER)
            if (providerLower !in localProviders) {
                logger.warn {
                    "[LLM_CLIENT] No-egress violation blocked: provider '$provider' " +
                    "with model '$model' is not a local provider"
                }
                throw NoEgressViolationException(
                    "No-egress mode is enabled. Cannot use cloud provider: $provider. " +
                    "Only local providers (ollama, lmstudio, infergenic) are allowed."
                )
            }
            // Infergenic counts as local only on this machine: a daemon reachable on another address
            // is one on another machine with network access switched on.
            if (providerLower == InfergenicAdapter.PROVIDER) {
                val daemon = InfergenicAdapter.endpoint(configService, taskId)
                if (!pl.jclab.refio.core.security.NetworkPolicy.isLoopbackTarget(daemon)) {
                    logger.warn {
                        "[LLM_CLIENT] No-egress violation blocked: provider '$provider' has an endpoint off this machine '$daemon'"
                    }
                    throw NoEgressViolationException(
                        "No-egress mode is enabled. Provider $provider endpoint is not on this machine " +
                            "(loopback only): $daemon"
                    )
                }
            }
            // Even for local providers, verify the endpoint is actually localhost
            val endpoint = when (providerLower) {
                "ollama" -> configService?.getTyped(pl.jclab.refio.core.config.ConfigKeys.PROVIDER_OLLAMA_ENDPOINT) ?: "http://localhost:11434"
                "lmstudio" -> configService?.get(pl.jclab.refio.core.config.ConfigKeys.PROVIDER_LM_STUDIO_BASE_URL.key) ?: "http://localhost:1234"
                else -> ""
            }
            if (endpoint.isNotBlank() && !isLocalEndpoint(endpoint)) {
                logger.warn {
                    "[LLM_CLIENT] No-egress violation blocked: provider '$provider' " +
                    "has remote endpoint '$endpoint'"
                }
                throw NoEgressViolationException(
                    "No-egress mode is enabled. Provider $provider endpoint is not local: $endpoint"
                )
            }
        }

        // Context size validation - estimate tokens before sending
        // Include contextContent in token estimation
        val baseEstimatedTokens = TokenEstimator.estimateRequestTokens(messages, systemPrompt, systemMessages)
        val contextTokens = contextContent?.let { TokenEstimator.estimateTokens(it) + 10 } ?: 0  // +10 for message overhead
        val estimatedTokens = preparedRequest.estimatedInputTokens

        // Without a ConfigService the context window cannot be resolved, and guessing one here is
        // what used to reject prompts the provider would have accepted. Skip the pre-flight check
        // instead of inventing a limit; the provider still enforces its own.
        if (configService == null) {
            logger.warn {
                "[LLM_CLIENT] No ConfigService available - skipping context pre-flight check " +
                "(estimated ~$estimatedTokens tokens, base: $baseEstimatedTokens, context: $contextTokens)"
            }
        } else {
            val maxContext = TokenEstimator.getMaxContextForModel(model, provider, configService, taskId)
            // Reserve for output: use requested maxTokens, but cap at 50% of context to ensure input space
            val requestedReserve = maxTokens ?: 4096
            val reserveForOutput = minOf(requestedReserve, maxContext / 2)
            val availableForInput = maxContext - reserveForOutput

            logger.info {
                "[LLM_CLIENT] Token estimate: ~$estimatedTokens tokens (base: $baseEstimatedTokens, context: $contextTokens), " +
                "model max context: $maxContext, available for input: $availableForInput (reserving $reserveForOutput for output)"
            }

            if (estimatedTokens > availableForInput) {
                logger.error {
                    "[LLM_CLIENT] Context too large: estimated $estimatedTokens tokens exceeds available " +
                    "$availableForInput tokens (model max: $maxContext, output reserve: $reserveForOutput)"
                }
                throw ContextTooLargeException(
                    estimatedTokens = estimatedTokens,
                    maxContextTokens = maxContext,
                    availableTokens = availableForInput
                )
            }
        }

        // Log system messages
        allSystemMessages.forEachIndexed { i, sysMsg ->
            val sysPreview = if (sysMsg.length > 200) sysMsg.substring(0, 200) + "..." else sysMsg
            logger.debug { "[LLM_CLIENT] System message #${i+1}: ${sysMsg.length} chars, preview=$sysPreview" }
        }

        // Log message contents (truncated for readability)
        messages.forEachIndexed { i, msg ->
            val contentPreview = if (msg.content.length > 200) {
                msg.content.substring(0, 200) + "..."
            } else {
                msg.content
            }
            logger.debug { "[LLM_CLIENT] Message $i: role=${msg.role}, content=$contentPreview" }
        }

        logger.debug {
            "[LLM_CLIENT] Using timeout configuration: request=${httpClientConfig.requestTimeoutMs}ms, " +
            "connect=${httpClientConfig.connectTimeoutMs}ms"
        }

        // Get or create adapter (reuses HttpClient across requests for the same provider)
        val adapter: BaseLLMAdapter = getOrCreateAdapter(provider, model, taskId, subtaskId, source)

        try {
            logger.info { "[LLM_CLIENT] Calling $provider adapter for model $model (stream=$stream)" }

            val adapterKwargs: Map<String, Any> = buildMap<String, Any> {
                putAll(kwargs)
                if (responseFormat != null) put("response_format", responseFormat)
                // reasoningEffort takes precedence over the boolean `thinking` flag.
                // OpenAI adapter accepts either a Boolean or a String ("low"/"medium"/"high")
                // and maps it to the Responses API `reasoning.effort` field.
                if (reasoningEffort != null) {
                    put("thinking", reasoningEffort)
                } else if (thinking) {
                    put("thinking", true)
                }
            }

            val finalMessages = preparedRequest.messages
            if (!contextContent.isNullOrBlank()) {
                logger.debug { "[LLM_CLIENT] Injected context as user message. Final message order:" }
                finalMessages.forEachIndexed { idx, msg ->
                    val preview = if (msg.content.length > 80) msg.content.take(80) + "..." else msg.content
                    logger.debug { "[LLM_CLIENT]   [$idx] [${msg.role}] $preview" }
                }
            }

            // Streaming mode: accumulate content and call callback
            val contentBuilder = StringBuilder()
            var finalUsage: LLMUsage? = null
            var finalFinishReason: String? = null

            // Provider-agnostic guardrails — detect repetition loops, runaway output
            // size, and wall-clock deadlines. Instantiated per-request (stateful).
            // See core/llm/streaming/StreamGuardrails.kt for details.
            val guardrails = if (stream) {
                val streamingTimeoutSec = configService?.getTyped(
                    pl.jclab.refio.core.config.ConfigKeys.STREAMING_REQUEST_TIMEOUT
                ) ?: pl.jclab.refio.core.config.ConfigKeys.STREAMING_REQUEST_TIMEOUT.default
                // Wall clock = 90% of streaming timeout (10% buffer for cleanup/logging)
                val wallClockMs = (streamingTimeoutSec * 900L).coerceIn(60_000, 1_800_000)
                // Output ceiling: an explicit limits.max_output_chars wins, otherwise derive it
                // from this model's context window - a response cannot outgrow the window it is
                // generated into, and a fixed number is either too small for a large model or
                // useless for a small one.
                val configuredOutputChars = configService?.getTyped(
                    pl.jclab.refio.core.config.ConfigKeys.MAX_OUTPUT_CHARS
                ) ?: pl.jclab.refio.core.config.ConfigKeys.MAX_OUTPUT_CHARS.default
                val maxOutputChars = when {
                    configuredOutputChars > 0 -> configuredOutputChars
                    configService != null -> OutputSizeLimiter.ceilingForContext(
                        TokenEstimator.getMaxContextForModel(model, provider, configService, taskId)
                    )
                    // No config service: the model's window is unknowable here, so keep the
                    // historical fixed ceiling rather than guess one.
                    else -> OutputSizeLimiter.MIN_CEILING_CHARS
                }
                StreamGuardrails.defaults(wallClockMs, maxOutputChars)
            } else null

            // Per-index accumulation of a streaming native tool call's arguments, so the
            // api StreamChunk can carry a ready-to-render ToolCallProgress snapshot. Scoped to this
            // single complete() call; the adapter remains the source of truth for the final calls.
            val toolArgsByIndex = linkedMapOf<Int, StringBuilder>()
            val toolNameByIndex = linkedMapOf<Int, String>()
            val thinkingBuilder = StringBuilder()

            val streamCallback: ((pl.jclab.refio.core.llm.StreamChunk) -> Unit)? = if (stream) { llmChunk ->
                contentBuilder.append(llmChunk.delta)

                // Run guardrails BEFORE propagating the chunk downstream, so that
                // an abort fires on the exact delta that pushed us over the edge
                // and we don't wake up already-doomed subscribers.
                if (llmChunk.delta.isNotEmpty()) {
                    val decision = guardrails!!.check(llmChunk.delta)
                    if (decision is StreamGuardrail.Decision.Abort) {
                        val partial = guardrails.accumulatedContent()
                        logger.warn {
                            "[LLM_CLIENT] Stream aborted by guardrail: provider=$provider, model=$model, " +
                                "code=${decision.code}, reason=${decision.reason}, " +
                                "accumulated=${partial.length} chars, " +
                                "tailPreview=${partial.takeLast(200).replace("\n", "\\n")}"
                        }
                        throw StreamAbortedException(
                            code = decision.code,
                            reason = decision.reason,
                            partialContent = partial
                        )
                    }
                }

                val chunkCost = if (llmChunk.usage != null) {
                    estimateCost(llmChunk.usage, provider, model)
                } else 0.0

                logger.debug { "[LLM_CLIENT] Stream chunk received: delta=${llmChunk.delta.length} chars, hasOnChunk=${onChunk != null}, finishReason=${llmChunk.finishReason}" }

                // Accumulate native tool-call argument deltas into a renderable progress snapshot.
                val toolCallProgress = llmChunk.toolCallDelta?.let { d ->
                    val buf = toolArgsByIndex.getOrPut(d.index) { StringBuilder() }
                    d.argumentsDelta?.let { buf.append(it) }
                    d.nameDelta?.let { toolNameByIndex[d.index] = it }
                    pl.jclab.refio.core.api.ToolCallProgress(
                        index = d.index,
                        name = toolNameByIndex[d.index],
                        accumulatedArguments = buf.toString()
                    )
                }

                val thinkingPreview = llmChunk.thinking?.takeIf { it.isNotEmpty() }?.let { t ->
                    thinkingBuilder.append(t)
                    val from = (thinkingBuilder.length - StreamChunk.THINKING_PREVIEW_CHARS).coerceAtLeast(0)
                    thinkingBuilder.substring(from)
                }

                // Convert to API StreamChunk and call user callback
                onChunk?.invoke(StreamChunk(
                    delta = llmChunk.delta,
                    accumulated = contentBuilder.toString(),
                    isComplete = llmChunk.finishReason != null,
                    source = source,
                    usage = llmChunk.usage,
                    cost = chunkCost,
                    toolCallProgress = toolCallProgress,
                    thinkingPreview = thinkingPreview
                ))

                // Capture final usage/finishReason
                if (llmChunk.usage != null) {
                    finalUsage = llmChunk.usage
                }
                if (llmChunk.finishReason != null) {
                    finalFinishReason = llmChunk.finishReason
                }
            } else null

            // Call adapter (streaming or non-streaming based on flag).
            // Gate on a per-provider semaphore so a parallel-subagent fan-out can't open an
            // unbounded number of simultaneous streams to one provider and trip its rate limit.
            // Ollama is bypassed here (it self-throttles per endpoint inside its adapter).
            logger.info { "[LLM_CLIENT] Calling adapter.chat with streaming=$stream, hasStreamCallback=${streamCallback != null}, systemMessages=${allSystemMessages.size}, messages=${finalMessages.size}" }
            val outputLimit = maxTokens?.takeIf { it > 0 }
                ?: defaultOutputLimit(provider, model, estimatedTokens) {
                    configService?.getTyped(ConfigKeys.MAX_OUTPUT_SIZE, taskId) ?: ConfigKeys.MAX_OUTPUT_SIZE.default
                }
            val response = pl.jclab.refio.core.services.ProviderRequestGate.withPermit(provider) {
                adapter.chat(
                    messages = finalMessages,
                    systemMessages = allSystemMessages,
                    maxTokens = outputLimit,
                    temperature = temperature,
                    streaming = stream,
                    onStreamChunk = streamCallback,
                    kwargs = adapterKwargs
                )
            }

            // For streaming mode, build response from accumulated data while preserving
            // adapter-supplied fields (nativeToolCalls, thinking, rawResponse). Dropping
            // nativeToolCalls here would force AgentTurnLoop back into JSON-in-text parsing
            // even when the adapter successfully parsed the native tool_calls stream.
            val finalResponse = if (stream && contentBuilder.isNotEmpty()) {
                val usage = finalUsage ?: response.usage
                val cost = estimateCost(usage, provider, model)
                response.copy(
                    content = contentBuilder.toString(),
                    usage = usage,
                    model = model,
                    provider = provider,
                    cost = cost,
                    finishReason = finalFinishReason ?: response.finishReason
                )
            } else {
                response
            }

            // Log response details
            logger.info {
                "[LLM_CLIENT] Response received from $provider: " +
                        "tokens_in=${finalResponse.usage.inputTokens}, " +
                        "tokens_out=${finalResponse.usage.outputTokens}, " +
                        "cost=$${String.format("%.4f", finalResponse.cost)}, " +
                        "finish_reason=${finalResponse.finishReason}"
            }

            val contentPreview = if (finalResponse.content.length > 500) {
                finalResponse.content.substring(0, 500) + "..."
            } else {
                finalResponse.content
            }
            logger.debug { "[LLM_CLIENT] Response content: $contentPreview" }

            // Record request in global metrics
            try {
                GlobalMetrics.recordRequest(
                    tokensIn = finalResponse.usage.inputTokens,
                    tokensOut = finalResponse.usage.outputTokens,
                    costUsd = finalResponse.cost,
                    success = true
                )
            } catch (e: Exception) {
                logger.error(e) { "[LLM_CLIENT] Failed to record request in global metrics" }
            }

            // Auto-attribute LLM cost to the owning task / subtask. Single source of
            // truth so that every call-site that passes taskId / subtaskId is counted
            // — no need to remember calling TaskRepository.incrementMetrics manually.
            // API logs remain audit-only; user-visible stats come from task/subtask rows.
            val latencyMs = (System.currentTimeMillis() - callStartMs).toInt()
            if (taskId != null && taskRepository != null) {
                try {
                    taskRepository.incrementMetrics(
                        id = taskId,
                        tokensIn = finalResponse.usage.inputTokens,
                        tokensOut = finalResponse.usage.outputTokens,
                        costUsd = finalResponse.cost,
                        cachedTokens = finalResponse.usage.cachedInputTokens
                    )
                } catch (e: Exception) {
                    logger.warn(e) { "[LLM_CLIENT] Failed to increment task metrics for $taskId" }
                }
            }
            if (subtaskId != null && subtaskRepository != null) {
                try {
                    subtaskRepository.incrementLlmMetrics(
                        id = subtaskId,
                        llmModel = model,
                        llmProvider = provider,
                        inputTokens = finalResponse.usage.inputTokens,
                        outputTokens = finalResponse.usage.outputTokens,
                        costUsd = finalResponse.cost,
                        latencyMs = latencyMs
                    )
                } catch (e: Exception) {
                    logger.warn(e) { "[LLM_CLIENT] Failed to increment subtask metrics for $subtaskId" }
                }
            }

            logger.info { "[LLM_CLIENT] Request completed successfully for $provider/$model" }
            return finalResponse

        } catch (e: Exception) {
            logger.error(e) { "[LLM_CLIENT] Error during $provider request: ${e::class.simpleName}: ${e.message}" }

            try {
                GlobalMetrics.recordRequest(tokensIn = 0, tokensOut = 0, costUsd = 0.0, success = false)
            } catch (e2: Exception) {
                logger.error(e2) { "[LLM_CLIENT] Failed to record failed request in global metrics" }
            }

            throw e
        }
        // Note: adapter is NOT closed here — it is pooled and reused across requests.
        // Call LLMClient.shutdown() when the application exits to close all adapters.
    }

    /**
     * Build an adapter for the given provider+model combination.
     *
     * The HttpClient (expensive — CIO engine thread pool) is pooled by `provider:model` and reused,
     * but the ADAPTER is rebuilt on every call so its `taskId`/`subtaskId`/`source` reflect THIS
     * request. Baking those into a pooled adapter (the previous design) leaked the first request's
     * attribution onto every later api-log row. The adapter constructor is cheap (config lookups for
     * base URL) once it is handed a ready HttpClient.
     */
    private fun getOrCreateAdapter(
        provider: String,
        model: String,
        taskId: String?,
        subtaskId: String?,
        source: String?
    ): BaseLLMAdapter {
        val providerKey = provider.lowercase()
        // Unknown provider must fail BEFORE we create/pool a client for it.
        if (providerKey !in SUPPORTED_PROVIDERS) {
            logger.error { "[LLM_CLIENT] Unknown provider: $provider" }
            throw RefioError.ProviderNotConfigured(provider, "provider")
        }
        // Pool by provider:model — the same socket-timeout bucket the adapters used when they each
        // created their own client, so client reuse is unchanged; only attribution is now per-request.
        val poolKey = "$providerKey:$model"
        val httpClient = httpClientOverride ?: httpClientPool.computeIfAbsent(poolKey) {
            val socketTimeoutMs = configService?.getTyped(ConfigKeys.API_CALL_TIMEOUT, taskId)?.toLong()?.times(1000L)
                ?: ConfigKeys.API_CALL_TIMEOUT.default.toLong() * 1000L
            LLMKtorClientFactory.create(socketTimeoutMs, ktorLogger)
        }
        return when (providerKey) {
            "ollama" -> OllamaAdapter(model = model, configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            "openai" -> OpenAIAdapter(model = model, configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            "anthropic" -> AnthropicAdapter(model = model, configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            "gemini" -> GeminiAdapter(model = model, configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            "lmstudio" -> LMStudioAdapter(model = model, configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            "generic_openai" -> GenericOpenAIAdapter(model = model, providerName = "generic_openai", configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            "zai" -> ZAIAdapter(model = model, configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            "openrouter" -> OpenRouterAdapter(model = model, configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            InfergenicAdapter.PROVIDER -> InfergenicAdapter(model = model, configService = configService, taskId = taskId, subtaskId = subtaskId, source = source, httpClientOverride = httpClient)
            else -> {
                logger.error { "[LLM_CLIENT] Unknown provider: $provider" }
                throw RefioError.ProviderNotConfigured(provider, "provider")
            }
        }
    }

    /**
     * Shutdown all pooled HttpClients. Call this when the application is shutting down.
     * Adapters are transient (rebuilt per request over a pooled client) so there is nothing
     * else to close — only the shared clients own resources.
     */
    suspend fun shutdown() {
        httpClientPool.forEach { (poolKey, client) ->
            try {
                client.close()
            } catch (e: Exception) {
                logger.error(e) { "[LLM_CLIENT] Error closing HttpClient: $poolKey" }
            }
        }
        httpClientPool.clear()
    }

    /** The provider-reported charge wins; the local price table is only a fallback estimate. */
    internal fun estimateCost(usage: LLMUsage, provider: String, model: String): Double {
        return usage.upstreamCostUsd ?: calculateCost(
            provider = provider,
            model = model,
            inputTokens = usage.inputTokens,
            outputTokens = usage.outputTokens,
            cachedInputTokens = usage.cachedInputTokens,
            cacheWriteInputTokens = usage.cacheWriteInputTokens
        )
    }

    /**
     * Get list of supported providers.
     */
    fun getSupportedProviders(): List<String> {
        return listOf("ollama", "openai", "anthropic", "gemini", "openrouter", "lmstudio", "generic_openai", "zai", "infergenic")
    }

    /**
     * Infer provider from model name using pattern matching.
     *
     * @param model Model identifier
     * @return Provider name
     *
     * Examples:
     * ```
     * client.inferProvider("gpt-4o-mini")  // "openai"
     * client.inferProvider("claude-3-5-sonnet")  // "anthropic"
     * client.inferProvider("qwen2.5:7b")  // "ollama"
     * client.inferProvider("anthropic/claude-3.5-sonnet")  // "openrouter"
     * ```
     */
    fun inferProvider(model: String): String {
        return inferProvider(model, default = "ollama")
    }

    /**
     * Check whether a provider endpoint points at this machine or a private network.
     *
     * The verdict comes from the resolved addresses, not from the host text, so an endpoint named
     * like a private address cannot claim the local-provider exemption under no-egress.
     */
    private fun isLocalEndpoint(url: String): Boolean =
        pl.jclab.refio.core.security.NetworkPolicy.isLocalTarget(url)
}
