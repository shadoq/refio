package pl.jclab.refio.core.llm

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import pl.jclab.refio.core.llm.adapters.AnthropicAdapter
import pl.jclab.refio.core.llm.adapters.GenericOpenAIAdapter
import pl.jclab.refio.core.llm.adapters.GeminiAdapter
import pl.jclab.refio.core.llm.adapters.InfergenicAdapter
import pl.jclab.refio.core.llm.adapters.LMStudioAdapter
import pl.jclab.refio.core.llm.adapters.OllamaAdapter
import pl.jclab.refio.core.llm.adapters.OpenAIAdapter
import pl.jclab.refio.core.llm.adapters.OpenRouterAdapter
import pl.jclab.refio.core.llm.adapters.ZAIAdapter
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.security.NetworkPolicy

private val logger = dualLogger("ModelRegistry")

/**
 * Model capability types
 */
enum class ModelCapability {
    CHAT_COMPLETION,
    TEXT_COMPLETION,
    CODE_COMPLETION,
    EMBEDDINGS,
    IMAGE_GENERATION,
    VISION,
    AUDIO,
    TOOL_USE,
    REASONING,
    /** Answers typed questions with probabilities (Ollama `/v1/systemone`, OpenAI `/v1/decisions`). */
    DECISION,
}

/**
 * True for a model that serves only the decision API and cannot chat: Ollama answers `/api/chat`
 * for it with HTTP 400. Such a model belongs in the decision slot and nowhere else.
 */
fun isDecisionOnlyModel(capabilities: List<String>): Boolean =
    ModelCapability.DECISION.name in capabilities && ModelCapability.CHAT_COMPLETION.name !in capabilities

/** True for a model the completion judge can use through the decision API. */
fun supportsDecisions(capabilities: List<String>): Boolean = ModelCapability.DECISION.name in capabilities

/**
 * Model type categories
 */
enum class ModelType {
    TEXT,
    VISION,
    AUDIO,
    MULTIMODAL,
    EMBEDDING
}

/**
 * Comprehensive model definition with full configuration.
 * This is the static definition from the central registry.
 */
data class ModelDefinition(
    // Basic info
    val id: String,                    // "gpt-4.1-mini"
    val name: String,                  // "GPT-4.1 Mini"
    val provider: String,              // "openai"
    val description: String? = null,   // Human-readable description

    // Capabilities
    val capabilities: List<ModelCapability>,  // [CHAT, TEXT_COMPLETION, CODE_COMPLETION]
    val modelType: ModelType = ModelType.TEXT, // TEXT, VISION, AUDIO, etc.

    // Context & Token Limits
    val maxContext: Int,               // 128000 tokens
    val maxOutputTokens: Int? = null,  // 16384 tokens (if different from maxContext)

    // Pricing (USD per 1M tokens - industry standard)
    val costPer1MInput: Double,        // $0.15 / 1M input tokens
    val costPer1MOutput: Double,       // $0.60 / 1M output tokens
    // Cache-read price per 1M tokens for prompt caching. null = unknown; cached input is then
    // billed at the full input rate (no discount) so the total never underestimates.
    val costPer1MCachedInput: Double? = null,

    // Features & Capabilities
    val supportsVision: Boolean = false,
    val supportsReasoning: Boolean = false,  // o1-*, o3-* models
    val supportsStreaming: Boolean = true,
    val supportsFunctionCalling: Boolean = false,
    val supportsThinking: Boolean = false,   // Extended thinking mode

    // Reasoning Model Settings
    val reasoningTokensMultiplier: Double? = null,  // For reasoning models: multiply max_tokens by this factor (e.g., 2.5)
    // Some endpoints (e.g. OpenRouter's moonshotai/kimi-k3) reject an explicit
    // reasoning.enabled=false with a hard error. When true, adapters must not try to
    // suppress reasoning even when the user turns thinking OFF.
    val reasoningMandatory: Boolean = false,
    // Level names the provider accepts for this model, weakest first; "none" when reasoning can be
    // switched off. null = no named levels (on/off or a token budget) or not known.
    val reasoningLevels: List<String>? = null,

    // Provider-specific
    val endpointType: ApiEndpointType = ApiEndpointType.CHAT_COMPLETIONS,  // API endpoint to use (CHAT_COMPLETIONS, RESPONSES, etc.)
    val apiFormat: ApiFormat = ApiFormat.CHAT_COMPLETIONS,  // Request/response format (CHAT_COMPLETIONS, RESPONSES)
    val paramMappings: Map<String, String> = emptyMap(),  // max_tokens → max_completion_tokens
    val defaultParams: Map<String, Any> = emptyMap(),     // Default temperature, top_p, etc.
    val removeParams: List<String> = emptyList(),         // Params to remove for this model

    // Visibility & Status
    val active: Boolean = true,        // Show in UI
    val deprecated: Boolean = false,   // Mark as deprecated
    val replacedBy: String? = null     // "gpt-4.2-mini" if deprecated
)

/**
 * Model configuration with metadata
 *
 * This data class is used by LLM adapters to represent model information
 * fetched dynamically from provider APIs or converted from ModelDefinition.
 */
data class ModelConfig(
    val id: String,
    val name: String,
    val provider: String,
    val capabilities: List<String>,
    val maxContext: Int,
    val costPer1mInput: Double,  // USD per 1M input tokens
    val costPer1mOutput: Double,  // USD per 1M output tokens
    val supportsStreaming: Boolean = true  // Most models support streaming; reasoning models (o1-*, o3-*) don't
)

/**
 * Extension function to convert ModelDefinition → ModelConfig
 */
fun ModelDefinition.toModelConfig(): ModelConfig {
    return ModelConfig(
        id = this.id,
        name = this.name,
        provider = this.provider,
        capabilities = this.capabilities.map { it.name },
        maxContext = this.maxContext,
        costPer1mInput = this.costPer1MInput,
        costPer1mOutput = this.costPer1MOutput,
        supportsStreaming = this.supportsStreaming
    )
}

// Simple cache to avoid repeated API calls (cache expires on restart)
private var modelsCache: Map<String, List<ModelConfig>>? = null
private var cacheTimestamp: Long = 0L
private const val CACHE_TTL_MS = 300_000L // 5 minutes
private const val LIST_MODELS_TIMEOUT_MS = 15_000L // 15s per-provider timeout for cloud providers
private const val LIST_MODELS_TIMEOUT_LOCAL_MS = 3_000L // 3s for local providers (ollama, lmstudio, infergenic)
private val modelsCacheMutex = Mutex()

private fun listModelsTimeoutFor(provider: String): Long = when (provider) {
    "ollama", "lmstudio", "infergenic" -> LIST_MODELS_TIMEOUT_LOCAL_MS
    else -> LIST_MODELS_TIMEOUT_MS
}

/**
 * Lists one provider's models and always releases the adapter afterwards.
 *
 * Every adapter owns an HTTP engine (threads + selector) and the list refreshes every 5 minutes
 * across all providers, so an adapter dropped without closing leaked an engine per provider per
 * refresh. `listModels()` is declared on the concrete adapters rather than on [BaseLLMAdapter], so
 * the call is captured next to the adapter that owns the engine.
 *
 * Returns null when the provider did not answer in time (the caller then keeps its previous list).
 * Throws [NoEgressViolationException] before any request when no-egress forbids this provider.
 */
internal suspend fun listModelsAndClose(
    provider: String,
    configService: pl.jclab.refio.core.services.ConfigService?
): List<ModelConfig>? {
    val (adapter, listModels) = when (provider) {
        "ollama" -> OllamaAdapter(configService = configService).let { a -> a to suspend { a.listModels() } }
        "openai" -> OpenAIAdapter(configService = configService).let { a -> a to suspend { a.listModels() } }
        "anthropic" -> AnthropicAdapter(configService = configService).let { a -> a to suspend { a.listModels() } }
        "openrouter" -> OpenRouterAdapter(configService = configService).let { a -> a to suspend { a.listModels() } }
        "gemini" -> GeminiAdapter(configService = configService).let { a -> a to suspend { a.listModels() } }
        "lmstudio" -> LMStudioAdapter(configService = configService).let { a -> a to suspend { a.listModels() } }
        "infergenic" -> InfergenicAdapter(configService = configService).let { a -> a to suspend { a.listModels() } }
        "generic_openai" -> GenericOpenAIAdapter(
            model = configService?.getTyped(ConfigKeys.PROVIDER_CUSTOM_OPENAI_MODEL) ?: "custom-openai",
            providerName = "generic_openai",
            configService = configService
        ).let { a -> a to suspend { a.listModels() } }
        "zai" -> ZAIAdapter(
            model = "glm-4.5",
            configService = configService
        ).let { a -> a to suspend { a.listModels() } }
        else -> {
            logger.error { "[ModelRegistry] Unknown provider: $provider" }
            return emptyList()
        }
    }

    return try {
        configService?.let { assertModelListingAllowed(provider, adapter, NetworkPolicy(it)) }
        withTimeoutOrNull(listModelsTimeoutFor(provider)) { listModels() }
    } finally {
        withContext(NonCancellable) {
            runCatching { adapter.close() }
        }
    }
}

/** The same rule as for a conversation: only a local provider on a local endpoint passes no-egress. */
private fun assertModelListingAllowed(provider: String, adapter: Any, networkPolicy: NetworkPolicy) {
    val source = "$provider model list"
    when (adapter) {
        is OllamaAdapter -> networkPolicy.assertRemoteEgressAllowed(source, adapter.endpoint())
        is LMStudioAdapter -> networkPolicy.assertRemoteEgressAllowed(source, adapter.endpoint())
        is InfergenicAdapter -> networkPolicy.assertLoopbackEgressAllowed(source, adapter.endpoint())
        else -> networkPolicy.assertEgressAllowed(source, "$provider API")
    }
}

private fun getCachedModelsIfFresh(now: Long = System.currentTimeMillis()): List<ModelConfig>? {
    val cached = modelsCache ?: return null
    if ((now - cacheTimestamp) >= CACHE_TTL_MS) return null
    return cached.values.flatten()
}

/**
 * Infers provider from model name using common patterns.
 *
 * Examples:
 * - "gpt-4o-mini" -> "openai"
 * - "claude-3-5-sonnet" -> "anthropic"
 * - "qwen2.5:7b" -> "ollama"
 * - "anthropic/claude-3.5-sonnet" -> "openrouter"
 *
 * @param model Model identifier
 * @param default Default provider if inference fails (default: "ollama")
 * @return Inferred provider name
 */
fun inferProvider(model: String, default: String = "ollama"): String =
    // OpenRouter format: "provider/model"
    if (model.contains("/")) "openrouter" else providerOfBareModel(model, default)

/**
 * The provider of a model written without one, judged by its name; [default] when the name tells
 * nothing. The one rule for settings, subagent files and requests.
 */
fun providerOfBareModel(model: String, default: String = "ollama"): String = when {
    // Only Ollama writes a tag after the name ("gpt-oss:20b"), so it comes before the families.
    model.contains(":") -> "ollama"
    model.startsWith("gpt-") || model.startsWith("o1") || model.startsWith("o3") -> "openai"
    model.startsWith("glm-") -> "zai"
    model.startsWith("claude-") -> "anthropic"
    model.startsWith("gemini-") -> "gemini"
    else -> default
}

/**
 * Returns the last cached model snapshot regardless of TTL freshness, or empty if
 * nothing has ever been fetched. Never triggers remote calls. Use this for read-only
 * UI listings that should not block on slow providers.
 */
fun getCachedModelsSnapshot(): List<ModelConfig> {
    return modelsCache?.values?.flatten() ?: emptyList()
}

/**
 * Builds the new cache from a refresh round. A provider that failed or timed out is
 * reported as `null` and keeps whatever it had before: an unreachable provider is not
 * the same as a provider with no models, and dropping its entry would make every model
 * it offers vanish from the UI until the next successful fetch.
 *
 * An empty (non-null) result IS authoritative - that is how a provider says "nothing
 * here anymore" after its key or endpoint was removed.
 */
internal fun mergeProviderModels(
    previous: Map<String, List<ModelConfig>>,
    fetched: Map<String, List<ModelConfig>?>
): Map<String, List<ModelConfig>> {
    val merged = previous.toMutableMap()
    fetched.forEach { (provider, models) ->
        if (models != null) {
            merged[provider] = models
        }
    }
    return merged
}

/**
 * Gets all models from all providers dynamically.
 * Results are cached for 5 minutes to avoid excessive API calls.
 *
 * @param configService Optional ConfigService for API keys (uses env vars as fallback)
 * @param fetchIfMissing When false, returns the current cache (even if stale or empty)
 *                      without performing any remote calls. UI screens that just want
 *                      to display the last known state should pass false.
 * @return List of all available models from all providers
 */
suspend fun getAllModels(
    configService: pl.jclab.refio.core.services.ConfigService? = null,
    fetchIfMissing: Boolean = true
): List<ModelConfig> {
    getCachedModelsIfFresh()?.let {
        GlobalMetrics.recordCacheAccess("model_registry", hit = true)
        return it
    }

    if (!fetchIfMissing) {
        GlobalMetrics.recordCacheAccess("model_registry", hit = false)
        return getCachedModelsSnapshot()
    }

    return modelsCacheMutex.withLock {
        getCachedModelsIfFresh()?.let {
            GlobalMetrics.recordCacheAccess("model_registry", hit = true)
            return@withLock it
        }
        GlobalMetrics.recordCacheAccess("model_registry", hit = false)

        val now = System.currentTimeMillis()
        logger.info { "[ModelRegistry] Fetching models from all providers (single-flight, parallel providers)" }

        // Null models = fetch failed; the provider keeps its previous entry (see mergeProviderModels).
        data class ProviderFetch(val name: String, val models: List<ModelConfig>?)

        val previousModels = modelsCache ?: emptyMap()

        val genericOpenAiConfigured = configService
            ?.getTyped(ConfigKeys.PROVIDER_CUSTOM_OPENAI_BASE_URL)
            ?.isNotBlank() == true
        // Infergenic only when it is in use: asking an absent daemon costs the 3 s timeout per refresh.
        val infergenicInUse = InfergenicAdapter.isInUse(configService)
        if (!infergenicInUse) {
            logger.debug { "[ModelRegistry] Infergenic not configured and its daemon never ran here - not asking it" }
        }
        val providerNames = buildList {
            add("ollama"); add("openai"); add("anthropic"); add("openrouter")
            add("gemini"); add("lmstudio"); add("zai")
            if (infergenicInUse) add("infergenic")
            if (genericOpenAiConfigured) add("generic_openai")
        }

        val results = coroutineScope {
            providerNames.map { name ->
                async {
                    try {
                        val models = listModelsAndClose(name, configService)
                        if (models == null) {
                            logger.warn {
                                "[ModelRegistry] Timeout fetching $name models (${listModelsTimeoutFor(name)}ms), " +
                                    "keeping ${previousModels[name]?.size ?: 0} previously known models"
                            }
                            ProviderFetch(name, null)
                        } else {
                            logger.info { "[ModelRegistry] Fetched ${models.size} models from $name" }
                            ProviderFetch(name, models)
                        }
                    } catch (e: Exception) {
                        logger.warn {
                            "[ModelRegistry] Failed to fetch $name models: ${e.message}, " +
                                "keeping ${previousModels[name]?.size ?: 0} previously known models"
                        }
                        ProviderFetch(name, null)
                    }
                }
            }.awaitAll()
        }

        val allModels = mergeProviderModels(previousModels, results.associate { it.name to it.models })
        modelsCache = allModels
        cacheTimestamp = now

        val totalModels = allModels.values.flatten()
        logger.info { "[ModelRegistry] Total ${totalModels.size} models available" }
        totalModels
    }
}

/**
 * Gets models from a specific provider dynamically.
 *
 * @param provider Provider name (ollama, openai, anthropic, openrouter)
 * @param configService Optional ConfigService for API keys
 * @return List of models from the specified provider
 */
suspend fun getModelsByProvider(
    provider: String,
    configService: pl.jclab.refio.core.services.ConfigService? = null
): List<ModelConfig> {
    // Check cache first
    val now = System.currentTimeMillis()
    if (modelsCache != null && (now - cacheTimestamp) < CACHE_TTL_MS) {
        val cached = modelsCache!![provider]
        if (cached != null) return cached
    }

    logger.info { "[ModelRegistry] Fetching models from provider: $provider" }

    return try {
        val models = listModelsAndClose(provider.lowercase(), configService)
        val existing = modelsCache ?: emptyMap()
        val fetched = if (models == null) {
            logger.warn {
                "[ModelRegistry] Timeout fetching $provider models (${listModelsTimeoutFor(provider.lowercase())}ms), " +
                    "keeping ${existing[provider]?.size ?: 0} previously known models"
            }
            existing[provider].orEmpty()
        } else {
            models
        }

        // Merge result into shared cache so subsequent cache-only reads
        // (e.g. StatusBar via getModelConfigFromCache) see fresh data.
        modelsCache = existing + (provider to fetched)
        if (cacheTimestamp == 0L) {
            cacheTimestamp = System.currentTimeMillis()
        }

        fetched
    } catch (e: Exception) {
        logger.error(e) { "[ModelRegistry] Failed to fetch models from $provider: ${e.message}" }
        emptyList()
    }
}

/**
 * Gets configuration for a specific model by ID.
 * Searches across all providers to find the model.
 *
 * @param modelId Model identifier
 * @param configService Optional ConfigService for API keys
 * @return ModelConfig if found, null otherwise
 */
suspend fun getModelConfig(
    modelId: String,
    configService: pl.jclab.refio.core.services.ConfigService? = null
): ModelConfig? {
    val allModels = getAllModels(configService)
    return allModels.find { it.id == modelId }
}

/**
 * Gets model config from cache only, without triggering network requests.
 * Returns null if model not found in cache or cache is empty.
 * Safe to call from any thread (including AWT/EDT).
 */
fun getModelConfigFromCache(modelId: String): ModelConfig? {
    return modelsCache?.values?.flatten()?.find { it.id == modelId }
}

/**
 * Like [getModelConfigFromCache] but only among [provider]'s models. Needed where two providers
 * list the same name: Infergenic serves the models of the Ollama store under their Ollama names.
 */
fun getProviderModelFromCache(provider: String, modelId: String): ModelConfig? {
    return modelsCache?.entries
        ?.firstOrNull { it.key.equals(provider, ignoreCase = true) }
        ?.value
        ?.find { it.id == modelId }
}

/**
 * Clears the models cache. Call this when you want to force refresh from APIs.
 */
fun clearModelsCache() {
    modelsCache = null
    cacheTimestamp = 0L
    logger.info { "[ModelRegistry] Cache cleared" }
}

/**
 * Clears the cache entry for a single provider, leaving other providers' entries intact.
 * Used when a single provider's config changes (e.g. Ollama context size) so we don't
 * evict fresh data for unrelated providers.
 */
fun clearModelsCacheForProvider(provider: String) {
    val existing = modelsCache ?: return
    val key = existing.keys.firstOrNull { it.equals(provider, ignoreCase = true) } ?: return
    modelsCache = existing - key
    logger.info { "[ModelRegistry] Cache cleared for provider: $key" }
}
