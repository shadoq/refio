package pl.jclab.refio.core.llm

import pl.jclab.refio.core.llm.adapters.OpenAIAdapter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The user picks one level for every provider; each model must get a name it accepts. */
class ReasoningLevelsTest {

    @Test
    fun `a level the model has is sent as it is`() {
        assertEquals("medium", ReasoningLevels.resolve(ReasoningEffort.MEDIUM, levels("low,medium,high")))
    }

    @Test
    fun `a missing level becomes the next stronger one, or the strongest when there is none`() {
        assertEquals("high", ReasoningLevels.resolve(ReasoningEffort.MEDIUM, levels("low,high,max")))
        assertEquals("xhigh", ReasoningLevels.resolve(ReasoningEffort.HIGH, levels("low,medium,xhigh")))
        assertEquals("medium", ReasoningLevels.resolve(ReasoningEffort.HIGH, levels("low,medium")))
    }

    @Test
    fun `the two strongest levels fall back to the strongest the model has`() {
        assertEquals("max", ReasoningLevels.resolve(ReasoningEffort.XHIGH, levels("low,high,max")))
        assertEquals("xhigh", ReasoningLevels.resolve(ReasoningEffort.MAX, levels("low,medium,high,xhigh")))
        assertEquals("high", ReasoningLevels.resolve(ReasoningEffort.MAX, levels("low,medium,high")))
    }

    @Test
    fun `OFF switches reasoning off, and is low where that is not possible`() {
        assertEquals("none", ReasoningLevels.resolve(ReasoningEffort.OFF, levels("none,low,high")))
        assertEquals("low", ReasoningLevels.resolve(ReasoningEffort.OFF, levels("minimal,low,high")))
        assertEquals("medium", ReasoningLevels.resolve(ReasoningEffort.OFF, levels("medium,high,xhigh")))
    }

    @Test
    fun `a model whose levels are not known gets the weakest`() {
        assertEquals("low", ReasoningLevels.resolve(ReasoningEffort.HIGH, null))
        assertEquals("low", ReasoningLevels.resolve(ReasoningEffort.OFF, null))
    }

    @Test
    fun `OpenAI models get only levels they accept`() {
        val adapter = OpenAIAdapter(model = "gpt-5.5")
        fun sent(model: String, thinking: Any?) =
            adapter.reasoningEffortFor(thinking, ModelDefinitions.getDefinition("openai", model))

        // Pro models refuse "low" with HTTP 400.
        assertEquals("medium", sent("gpt-5.4-pro", null))
        assertEquals("medium", sent("gpt-5.2-pro", "low"))
        // These can stop reasoning, so OFF must not pay for it.
        for (model in listOf("gpt-5.1", "gpt-5.4", "gpt-5.6", "gpt-6-sol")) assertEquals("none", sent(model, null), model)
        assertEquals("low", sent("gpt-6.3-astra", null))
    }

    @Test
    fun `definitions use only level names the rule knows`() {
        val known = levels("none,minimal,low,medium,high,xhigh,max")
        val all = ModelDefinitions.OPENAI_MODELS + ModelDefinitions.ANTHROPIC_MODELS + ModelDefinitions.GEMINI_MODELS +
            ModelDefinitions.ZAI_MODELS + ModelDefinitions.OPENROUTER_MODELS
        for ((id, definition) in all) {
            val declared = definition.reasoningLevels ?: continue
            assertTrue(known.containsAll(declared), "$id: $declared")
            assertEquals(known.filter { it in declared }, declared, "$id is not ordered from the weakest")
        }
    }
}
