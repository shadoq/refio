package pl.jclab.refio.core.services

import pl.jclab.refio.core.api.ModelPricing
import pl.jclab.refio.core.config.ModelPresetConfig

/**
 * A predefined combination of models for the model slots, shared by the IDE and terminal settings.
 *
 * Models use the "provider/modelId" format.
 */
data class ModelPreset(
    val name: String,
    val defaultModel: String,
    val planModel: String,
    val codingModel: String,
    val weakModel: String,
    val strongModel: String
) {
    companion object {
        /**
         * Built-in presets. A cloud preset keeps its most expensive model for the strong slot (tasks the
         * agent hands over on purpose); the default slot, which every chat message uses, stays on a cheaper one.
         */
        val PRESETS = listOf(
            ModelPreset(
                name = "Anthropic Economy",
                defaultModel = "anthropic/claude-haiku-5-5",
                planModel = "anthropic/claude-haiku-5-5",
                codingModel = "anthropic/claude-haiku-5-5",
                weakModel = "anthropic/claude-haiku-5-5",
                strongModel = "anthropic/claude-sonnet-5-6",
            ),
            ModelPreset(
                name = "Anthropic Balanced",
                defaultModel = "anthropic/claude-sonnet-5-6",
                planModel = "anthropic/claude-sonnet-5-6",
                codingModel = "anthropic/claude-sonnet-5-6",
                weakModel = "anthropic/claude-haiku-5-5",
                strongModel = "anthropic/claude-opus-5-6",
            ),
            ModelPreset(
                name = "Anthropic Max",
                defaultModel = "anthropic/claude-sonnet-5-6",
                planModel = "anthropic/claude-opus-5-6",
                codingModel = "anthropic/claude-opus-5-6",
                weakModel = "anthropic/claude-haiku-5-5",
                strongModel = "anthropic/claude-fable-5-2",
            ),
            ModelPreset(
                name = "OpenAI Economy",
                defaultModel = "openai/gpt-6-luna",
                planModel = "openai/gpt-6-luna",
                codingModel = "openai/gpt-6-luna",
                weakModel = "openai/gpt-6-luna",
                strongModel = "openai/gpt-6.2-sol",
            ),
            ModelPreset(
                name = "OpenAI Balanced",
                defaultModel = "openai/gpt-6.1-terra",
                planModel = "openai/gpt-6.2-sol",
                codingModel = "openai/gpt-6.2-sol",
                weakModel = "openai/gpt-6-luna",
                strongModel = "openai/gpt-6.3-astra",
            ),
            ModelPreset(
                name = "OpenAI Max",
                defaultModel = "openai/gpt-6.2-sol",
                planModel = "openai/gpt-6.3-astra",
                codingModel = "openai/gpt-6.3-astra",
                weakModel = "openai/gpt-6-luna",
                strongModel = "openai/gpt-6.3-astra",
            ),
            ModelPreset(
                name = "Gemini Economy",
                defaultModel = "gemini/gemini-3.5-flash-lite",
                planModel = "gemini/gemini-3.5-flash-lite",
                codingModel = "gemini/gemini-3.5-flash-lite",
                weakModel = "gemini/gemini-3.1-flash-lite",
                strongModel = "gemini/gemini-4-hydrogen",
            ),
            ModelPreset(
                name = "Gemini Balanced",
                defaultModel = "gemini/gemini-3.8-flash",
                planModel = "gemini/gemini-4-hydrogen",
                codingModel = "gemini/gemini-4-hydrogen",
                weakModel = "gemini/gemini-3.1-flash-lite",
                strongModel = "gemini/gemini-4-carbon",
            ),
            ModelPreset(
                name = "Z.AI GLM 5.4",
                defaultModel = "zai/glm-5.3-flash",
                planModel = "zai/glm-5.4",
                codingModel = "zai/glm-5.4",
                weakModel = "zai/glm-5.3-flash",
                strongModel = "zai/glm-5.4",
            ),
            ModelPreset(
                name = "Ollama Qwen 4",
                defaultModel = "ollama/qwen4:latest",
                planModel = "ollama/qwen4:latest",
                codingModel = "ollama/qwen4:latest",
                weakModel = "ollama/qwen4:latest",
                strongModel = "ollama/qwen4:latest",
            ),
            ModelPreset(
                name = "Ollama Qwen 3.8",
                defaultModel = "ollama/qwen3.8:27b",
                planModel = "ollama/qwen3.8:27b",
                codingModel = "ollama/qwen3.8:27b",
                weakModel = "ollama/qwen3.5:9b",
                strongModel = "ollama/qwen3.8:27b",
            ),
            ModelPreset(
                name = "Ollama Qwen 3.5 Small",
                defaultModel = "ollama/qwen3.5:9b",
                planModel = "ollama/qwen3.5:9b",
                codingModel = "ollama/qwen3.5:9b",
                weakModel = "ollama/qwen3.5:9b",
                strongModel = "ollama/qwen3.5:35b",
            ),
            ModelPreset(
                name = "Ollama Qwen 3.5 Large",
                defaultModel = "ollama/qwen3.5:35b",
                planModel = "ollama/qwen3.5:35b",
                codingModel = "ollama/qwen3.5:35b",
                weakModel = "ollama/qwen3.5:9b",
                strongModel = "ollama/qwen3.5:122b",
            ),
            ModelPreset(
                name = "Ollama Gemma 4",
                defaultModel = "ollama/gemma4:e4b",
                planModel = "ollama/gemma4:31b",
                codingModel = "ollama/gemma4:31b",
                weakModel = "ollama/gemma4:e2b",
                strongModel = "ollama/gemma4:31b",
            ),
            ModelPreset(
                name = "Ollama GPT-OSS",
                defaultModel = "ollama/gpt-oss:20b",
                planModel = "ollama/gpt-oss:20b",
                codingModel = "ollama/gpt-oss:20b",
                weakModel = "ollama/gpt-oss:20b",
                strongModel = "ollama/gpt-oss:120b",
            ),
            ModelPreset(
                name = "Local + Claude",
                defaultModel = "ollama/qwen4:latest",
                planModel = "ollama/qwen4:latest",
                codingModel = "ollama/qwen4:latest",
                weakModel = "ollama/qwen3.5:9b",
                strongModel = "anthropic/claude-sonnet-5-6",
            ),
        )

        /** A preset defined under `models.presets` in config.yaml; missing slots take the default model. */
        fun fromConfig(config: ModelPresetConfig): ModelPreset = ModelPreset(
            name = "[Custom] ${config.name}",
            defaultModel = config.defaultModel,
            planModel = config.planModel ?: config.defaultModel,
            codingModel = config.codingModel ?: config.defaultModel,
            weakModel = config.weakModel ?: config.defaultModel,
            strongModel = config.strongModel ?: config.defaultModel
        )
    }
}

/**
 * Whether a model with no saved visibility is offered in the model pickers. Local and user-configured
 * endpoints are free to show; for paid providers only the cheaper tiers are shown, so a catalogue of
 * hundreds of cloud models does not flood the pickers and a new flagship does not appear on its own
 * after a refresh: a priced model above [EXPENSIVE_PRICE_USD] stays hidden until the user shows it.
 */
object ModelVisibilityDefaults {

    /** Input plus output price per 1M tokens up to which a paid model is cheap enough to show by its price alone. */
    const val CHEAP_PRICE_USD = 6.0

    /** Input plus output price per 1M tokens above which a paid model is never shown on its own (Fable, Pro tiers). */
    const val EXPENSIVE_PRICE_USD = 30.0

    fun isShownByDefault(provider: String, modelId: String, pricing: ModelPricing?): Boolean {
        val id = modelId.lowercase()
        val total = pricing?.let { it.inputPer1MTokens + it.outputPer1MTokens }
        val byName = when (provider.lowercase()) {
            "ollama", "lmstudio", "generic_openai", "infergenic" -> return true
            "openai" -> id.contains("gpt-4o") || id.contains("gpt-3.5") || id.contains("mini") || id.contains("nano")
            "anthropic" -> id.contains("haiku") || id.contains("sonnet") || id.contains("opus")
            "gemini", "google" -> id.contains("flash")
            "openrouter" -> return total != null && total < 2.0
            "zai" -> id.contains("glm-4.5")
            else -> false
        }
        if (total == null) return byName
        return total <= EXPENSIVE_PRICE_USD && (byName || total <= CHEAP_PRICE_USD)
    }
}
