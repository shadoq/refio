package pl.jclab.refio.core.llm.adapters

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.LLMToolCall
import pl.jclab.refio.core.services.PromptTokenEstimator
import pl.jclab.refio.core.services.TokenRatioCalibrator
import pl.jclab.refio.core.tools.base.ToolSchema
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Regression for the pre-send Ollama context-overflow estimate.
 *
 * Devil's-advocate review of branch `fix`: [OllamaAdapter.estimateOllamaInputTokens] estimated tokens
 * with the flat 3.5 chars/token default ([PromptTokenEstimator.estimateBase] with no model), ignoring
 * the model entirely. Dense local tokenizers (qwen/llama ~3.2 chars/token) were therefore UNDER-counted,
 * so a prompt that truly overflows num_ctx could slip past the [OLLAMA_CONTEXT_OVERFLOW] warning /
 * ContextOverflowTracker — the exact silent-truncation failure mode docs/0057 exists to surface. The
 * estimate must use the model's tokenizer ratio.
 */
class OllamaAdapterInputEstimateTest {

    @Test
    fun `input estimate uses the model tokenizer ratio, not the flat default`() {
        // Fixture model name hits the qwen/coder family prior (3.2) and is never observed by another
        // test, so the calibrator returns the clean prior — no cross-test contamination.
        val adapter = OllamaAdapter(model = "qwen-fixture-coder-7b")
        val messages = listOf(mapOf("role" to "user", "content" to "x".repeat(5000)))
        val messageChars = 5000 + 10 // estimateOllamaInputTokens adds 10 per message for role tokens

        val modelAware = PromptTokenEstimator.estimateBase("x".repeat(messageChars), "qwen-fixture-coder-7b")
        val flatDefault = PromptTokenEstimator.estimateBase("x".repeat(messageChars))

        // Precondition: the qwen ratio (3.2) genuinely differs from the flat 3.5 default, so the
        // assertion below actually distinguishes the buggy (flat) path from the fixed (model) path.
        assertTrue(modelAware > flatDefault, "qwen ratio must over-count vs the flat default")
        assertEquals(modelAware, adapter.estimateOllamaInputTokens(messages, null))
    }

    @AfterEach
    fun forgetCalibration() {
        TokenRatioCalibrator.reset()
    }

    /**
     * Measured on 300 benchmark attempts of a local model: the calibrator learned its ratio from the
     * system prompt and message text only, while the estimate below also counts ~30k characters of
     * native tool schemas. The learned ratio came out far denser than the tokenizer, every later
     * estimate overshot the real prompt 1.4-2x, num_predict was clamped to its 512 floor, and 57 of
     * 300 attempts ended with a reply cut off before its tool call. Calibrating on one request must
     * make the estimate of that same request match what the server reported.
     */
    @Test
    fun `after calibrating on a request with tool schemas the estimate of that request matches the real count`() {
        val model = "calibration-fixture-model"
        val adapter = OllamaAdapter(model = model)
        val system = "s".repeat(4_000)
        val user = "u".repeat(6_000)
        val tools = listOf(ToolSchema("write_file", "d".repeat(500), mapOf("schema" to "p".repeat(29_000))))
        val realTokens = 10_800

        val requestChars = PromptTokenEstimator.requestChars(system, listOf(LLMMessage("user", user)), tools)
        TokenRatioCalibrator.observe(model, requestChars, realTokens, truncationSuspected = false)

        val estimate = adapter.estimateOllamaInputTokens(
            adapter.toOllamaMessages(listOf(system), listOf(LLMMessage("user", user))),
            tools,
        )
        assertTrue(abs(estimate - realTokens) < realTokens * 0.02, "estimate $estimate vs real $realTokens")
    }

    @Test
    fun `the arguments of earlier tool calls count toward the input estimate`() {
        val adapter = OllamaAdapter(model = "qwen-fixture-coder-7b")
        val fileBody = "x".repeat(20_000)
        val call = LLMToolCall("1", "create_new_file", """{"path":"a.html","content":"$fileBody"}""")
        val withCall = adapter.toOllamaMessages(emptyList(), listOf(LLMMessage("assistant", "", toolCalls = listOf(call))))
        val withoutCall = adapter.toOllamaMessages(emptyList(), listOf(LLMMessage("assistant", "")))

        val difference = adapter.estimateOllamaInputTokens(withCall, null) - adapter.estimateOllamaInputTokens(withoutCall, null)

        assertTrue(difference >= PromptTokenEstimator.estimateBase(fileBody, "qwen-fixture-coder-7b"), "difference $difference")
    }
}
