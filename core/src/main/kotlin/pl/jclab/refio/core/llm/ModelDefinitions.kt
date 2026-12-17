package pl.jclab.refio.core.llm

import pl.jclab.refio.core.services.ConfigService.Companion.DEFAULT_CONTEXT_SIZE
import pl.jclab.refio.core.llm.models.OPENAI_MODELS as openAiModels
import pl.jclab.refio.core.llm.models.ANTHROPIC_MODELS as anthropicModels
import pl.jclab.refio.core.llm.models.GEMINI_MODELS as geminiModels
import pl.jclab.refio.core.llm.models.ZAI_MODELS as zaiModels
import pl.jclab.refio.core.llm.models.OLLAMA_MODELS as ollamaModels
import pl.jclab.refio.core.llm.models.OPENROUTER_MODELS as openRouterModels

/**
 * API endpoint types for different model families.
 * Different models may require different API endpoints.
 */
enum class ApiEndpointType(val path: String) {
    /** Standard chat completions endpoint - used by most models */
    CHAT_COMPLETIONS("/chat/completions"),

    /** Responses endpoint - used by GPT-5.1 Codex models */
    RESPONSES("/responses"),

    /** Legacy text completions endpoint - deprecated but kept for compatibility */
    COMPLETIONS("/completions")
}

/**
 * API format types for request/response transformation.
 * Different endpoints use different request/response formats.
 */
enum class ApiFormat {
    /**
     * Chat Completions format:
     * - Request: {"messages": [{"role": "user", "content": "..."}]}
     * - Response: {"choices": [{"message": {"content": "..."}}]}
     */
    CHAT_COMPLETIONS,

    /**
     * Responses format (new OpenAI API):
     * - Request: {"input": "..." or [...]}
     * - Response: {"output": [{"type": "message", "content": [...]}]}
     */
    RESPONSES
}

/**
 * Central Model Registry - Single Source of Truth for LLM Model Definitions
 *
 * This object contains static definitions for all supported models with complete configuration:
 * - Capabilities (chat, vision, function calling, etc.)
 * - Pricing (per 1M tokens in USD - industry standard)
 * - Context limits and token limits
 * - Features (streaming, reasoning, thinking mode, etc.)
 * - Provider-specific parameter mappings
 *
 * Benefits:
 * - Single source of truth for model configuration
 * - Easy to add new models (single definition)
 * - Consistent behavior across adapters
 * - Fallback support for unknown models
 *
 * Usage:
 * ```
 * val definition = ModelDefinitions.getDefinition("openai", "gpt-4.1-mini")
 * val supportsStreaming = definition?.supportsStreaming ?: true
 * ```
 */
object ModelDefinitions {

    /** OpenAI models (data in models/OpenAIModels.kt). */
    val OPENAI_MODELS = openAiModels

    /** Anthropic models (data in models/AnthropicModels.kt). */
    val ANTHROPIC_MODELS = anthropicModels

    /** Google Gemini models (data in models/GeminiModels.kt). */
    val GEMINI_MODELS = geminiModels

    /**
     * LM Studio Models Registry (local, OpenAI-compatible)
     *
     * LM Studio hosts user-downloaded models; we keep this empty and rely on dynamic listing
     * with zero-cost fallback definitions.
     */
    val LM_STUDIO_MODELS = emptyMap<String, ModelDefinition>()

    /** Z.AI models (data in models/ZaiModels.kt). */
    val ZAI_MODELS = zaiModels

    /** Ollama models (data in models/OllamaModels.kt). */
    val OLLAMA_MODELS = ollamaModels

    /** OpenRouter curated families, matched by prefix in [getDefinition] (data in models/OpenRouterModels.kt). */
    val OPENROUTER_MODELS = openRouterModels

    /**
     * Get model definition by ID and provider.
     * Returns null if not found (use fallback).
     *
     * @param provider Provider name (openai, anthropic, ollama)
     * @param modelId Model identifier
     * @return ModelDefinition if found, null otherwise
     */
    fun getDefinition(provider: String, modelId: String): ModelDefinition? {
        return when (provider.lowercase()) {
            "openai" -> OPENAI_MODELS[modelId]
            "anthropic" -> ANTHROPIC_MODELS[modelId]
            "ollama" -> OLLAMA_MODELS[modelId]
            "gemini" -> GEMINI_MODELS[modelId]
            "lmstudio" -> LM_STUDIO_MODELS[modelId]
            "zai" -> ZAI_MODELS[modelId]
            "openrouter" -> OPENROUTER_MODELS.entries
                .firstOrNull { (prefix, _) -> modelId.startsWith(prefix) }
                ?.value
                ?.copy(id = modelId, name = modelId)
            else -> null
        }
    }

    /**
     * Get all definitions for a provider.
     *
     * @param provider Provider name
     * @return Map of model ID to ModelDefinition
     */
    fun getProviderDefinitions(provider: String): Map<String, ModelDefinition> {
        return when (provider.lowercase()) {
            "openai" -> OPENAI_MODELS
            "anthropic" -> ANTHROPIC_MODELS
            "ollama" -> OLLAMA_MODELS
            "gemini" -> GEMINI_MODELS
            "lmstudio" -> LM_STUDIO_MODELS
            "zai" -> ZAI_MODELS
            else -> emptyMap()
        }
    }

    /**
     * Create synthetic ModelDefinition for models not yet in registry.
     *
     * Semantyka: provider API zwraca model którego nie ma w naszym statycznym rejestrze
     * (nowy release). Tworzymy best-effort definicję z defaultami — **nie jest to
     * silent default**, callery muszą zalogować WARN. Zgodne z regułą "no fallbacks":
     * to nie fallback w execution path, tylko enumeracja zewnętrznych zasobów.
     *
     * @param provider Provider name
     * @param modelId Model identifier
     * @param maxContext Context window size (default: 32768)
     * @return ModelDefinition with conservative defaults
     */
    fun syntheticDefinitionFor(
        provider: String,
        modelId: String,
        maxContext: Int = DEFAULT_CONTEXT_SIZE
    ): ModelDefinition {
        return ModelDefinition(
            id = modelId,
            name = modelId,
            provider = provider,
            description = "Unknown model (synthetic definition)",
            capabilities = listOf(ModelCapability.CHAT_COMPLETION),
            modelType = ModelType.TEXT,
            maxContext = maxContext,
            maxOutputTokens = null,
            costPer1MInput = 0.0,
            costPer1MOutput = 0.0,
            supportsVision = false,
            supportsReasoning = false,
            supportsStreaming = true,
            supportsFunctionCalling = false,
            active = true
        )
    }
}
