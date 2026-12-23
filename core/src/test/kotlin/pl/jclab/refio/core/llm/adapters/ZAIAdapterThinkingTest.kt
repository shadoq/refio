package pl.jclab.refio.core.llm.adapters

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * Regression tests for [ZAIAdapter.buildRequestBody] thinking handling.
 *
 * GLM 4.5+ models think by default unless the request carries `thinking.type=disabled`. The
 * adapter used to send no `thinking` field at all, so the user's "thinking OFF" toggle was a
 * silent no-op: on a long single-file task glm-5.3-flash spent its whole output budget
 * (32649 of 32684 completion tokens) on reasoning and ended the turn without a single tool call.
 */
class ZAIAdapterThinkingTest {

    /** Exposes the protected [ZAIAdapter.buildRequestBody] to the test. */
    private class Testable(model: String) : ZAIAdapter(model = model) {
        fun body(kwargs: Map<String, Any>): Map<String, Any> = buildRequestBody(
            requestMessages = listOf(mapOf("role" to "user", "content" to "hi")),
            effectiveMaxTokens = 1024,
            temperature = 0.7,
            streaming = false,
            kwargs = kwargs,
            requestId = "req-1",
        )
    }

    /** What is sent about reasoning: `thinking.type` and `reasoning_effort`. */
    private fun sent(model: String, thinking: Any?): Pair<Any?, Any?> {
        val body = Testable(model).body(if (thinking == null) emptyMap() else mapOf("thinking" to thinking))
        return (body["thinking"] as Map<*, *>)["type"] to body["reasoning_effort"]
    }

    @Test
    fun `OFF disables reasoning on models that allow it, also when nothing was asked`() {
        for (model in listOf("glm-4.6", "glm-5.1", "glm-5.2")) {
            assertEquals("disabled" to null, sent(model, false), model)
            assertEquals("disabled" to null, sent(model, null), model)
        }
    }

    @Test
    fun `OFF asks for a low level where reasoning cannot be disabled, instead of the default max`() {
        for (model in listOf("glm-5.3", "glm-5.3-flash", "glm-5.4")) {
            assertEquals("enabled" to "low", sent(model, null), model)
        }
    }

    @Test
    fun `the chosen level reaches models that have levels, under a name they accept`() {
        assertEquals("enabled" to "low", sent("glm-5.4", "low"))
        assertEquals("enabled" to "high", sent("glm-5.4", "medium"))
        assertEquals("enabled" to "high", sent("glm-5.2", "low"))
    }

    @Test
    fun `models that only know on and off get no level`() {
        assertEquals("enabled" to null, sent("glm-4.6", "high"))
    }
}
