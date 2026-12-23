package pl.jclab.refio.core.services

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.ModelPricing
import pl.jclab.refio.core.llm.ModelDefinitions
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Presets pick models for the user in one click, and the list of models comes back after every refresh:
 * neither may quietly put the most expensive model where every message goes.
 */
class ModelPresetsTest {

    private fun price(model: String): Double {
        val (provider, id) = model.split("/", limit = 2)
        val def = ModelDefinitions.getDefinition(provider, id) ?: error("$model is not in the model registry")
        return (def.costPer1MInput ?: 0.0) + (def.costPer1MOutput ?: 0.0)
    }

    private fun slots(p: ModelPreset) = listOf(p.defaultModel, p.planModel, p.codingModel, p.weakModel, p.strongModel)

    @Test
    fun `every built-in preset names models the registry knows`() {
        ModelPreset.PRESETS.flatMap(::slots).forEach { model -> price(model) }
    }

    @Test
    fun `no preset puts an expensive model in the slot every message uses`() {
        ModelPreset.PRESETS.forEach { preset ->
            assertTrue(price(preset.defaultModel) <= ModelVisibilityDefaults.EXPENSIVE_PRICE_USD, "${preset.name}: ${preset.defaultModel}")
            assertTrue(price(preset.weakModel) <= price(preset.defaultModel), "${preset.name}: the weak model costs more than the default")
        }
    }

    @Test
    fun `the most expensive model of a preset is at most its strong model`() {
        ModelPreset.PRESETS.forEach { preset ->
            assertTrue(slots(preset).all { price(it) <= price(preset.strongModel) }, "${preset.name}: a slot costs more than the strong model")
        }
    }

    @Test
    fun `the Qwen 4 preset keeps one local model loaded and does not cut its long answers`() {
        val preset = ModelPreset.PRESETS.single { it.name == "Ollama Qwen 4" }
        // A second local model would make Ollama swap 37 GB of weights in the middle of a task.
        assertEquals(setOf("ollama/qwen4:latest"), slots(preset).toSet())
        // Without a limit of its own the model falls back to the global 32K one, too short for a big file.
        assertEquals(131_072, ModelDefinitions.getDefinition("ollama", "qwen4:latest")?.maxOutputTokens)
    }

    @Test
    fun `a new flagship is not shown on its own after a refresh`() {
        // Fable 5.2 costs $8 in / $40 out per 1M tokens.
        assertFalse(ModelVisibilityDefaults.isShownByDefault("anthropic", "claude-fable-5-2", ModelPricing(8.0, 40.0)))
        // Even a name the cheap tier matches stays hidden at a flagship price.
        assertFalse(ModelVisibilityDefaults.isShownByDefault("openai", "gpt-9-mini", ModelPricing(10.0, 40.0)))
    }

    @Test
    fun `Opus is shown, the tiers above 30 dollars are not`() {
        // Opus 5.5 is $4 + $20, Opus 4.8 $5 + $25: at most $30 per 1M tokens in and out.
        assertTrue(ModelVisibilityDefaults.isShownByDefault("anthropic", "claude-opus-5-5", ModelPricing(4.0, 20.0)))
        assertTrue(ModelVisibilityDefaults.isShownByDefault("anthropic", "claude-opus-4-8", ModelPricing(5.0, 25.0)))
        // Opus 4.1 is $15 + $75.
        assertFalse(ModelVisibilityDefaults.isShownByDefault("anthropic", "claude-opus-4-1", ModelPricing(15.0, 75.0)))
    }

    @Test
    fun `cheap and local models are shown without asking`() {
        assertTrue(ModelVisibilityDefaults.isShownByDefault("anthropic", "claude-sonnet-5-5", ModelPricing(2.0, 10.0)))
        assertTrue(ModelVisibilityDefaults.isShownByDefault("openai", "gpt-6-luna", ModelPricing(0.1, 0.5)))
        assertTrue(ModelVisibilityDefaults.isShownByDefault("ollama", "qwen4:latest", null))
    }
}
