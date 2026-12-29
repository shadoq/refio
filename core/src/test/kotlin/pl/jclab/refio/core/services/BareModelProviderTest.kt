package pl.jclab.refio.core.services

import io.mockk.mockk
import pl.jclab.refio.core.llm.inferProvider
import pl.jclab.refio.core.subagents.models.SubagentDefinition
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A model written without a provider (`gpt-4.1-mini`) must go to the same provider wherever it is
 * written: in the settings, in a subagent's file or in a request.
 */
class BareModelProviderTest {

    @Test
    fun `a model without a provider goes to the same provider wherever it is written`() {
        val expected = mapOf(
            "gpt-4.1-mini" to "openai",
            "o1-preview" to "openai",
            "o3-mini" to "openai",
            "claude-sonnet" to "anthropic",
            "glm-4.7" to "zai",
            "gemini-3.5-flash" to "gemini",
            "qwen3.5:9b" to "ollama",
            "nomic-embed-text" to "ollama",
            // Only Ollama writes a tag after the name.
            "gpt-oss:20b" to "ollama",
            "gemini-3-flash-preview:cloud" to "ollama",
        )
        val settings = ModelSelectionService(mockk(relaxed = true))

        for ((model, provider) in expected) {
            val subagent = SubagentDefinition(name = "a", description = "x", systemPrompt = "y", model = model)

            assertEquals(provider to model, settings.parseModelString(model), "settings")
            assertEquals(model to provider, subagent.resolveModel(mockk(relaxed = true)), "subagent file")
            assertEquals(provider, inferProvider(model), "request: $model")
        }
    }
}
