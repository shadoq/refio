package pl.jclab.refio.core.debug

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.debug.OllamaPromptStats.Stats
import kotlin.test.assertEquals

/**
 * How much of a prompt a local server had to read again is the number a prompt layout is judged
 * by, so it must come out of the stored response whatever shape that was stored in.
 */
class OllamaPromptStatsTest {

    @Test
    fun `reads cached tokens and prompt time from the final Ollama chunk`() {
        val payload = """{"normalized_response":"ok","raw_last_chunk":"{\"prompt_eval_count\":15070,\"prompt_eval_cached_count\":8191,\"prompt_eval_duration\":55400000000}"}"""

        assertEquals(Stats(8191, 55_400), OllamaPromptStats.parse(payload))
    }

    @Test
    fun `reads a final chunk stored as an object`() {
        val payload = """{"normalized_response":"ok","raw_last_chunk":{"prompt_eval_count":15070,"prompt_eval_cached_count":8191,"prompt_eval_duration":55400000000}}"""

        assertEquals(Stats(8191, 55_400), OllamaPromptStats.parse(payload))
    }

    @Test
    fun `leaves the cached count unknown when Ollama does not report it`() {
        val payload = """{"raw_last_chunk":{"prompt_eval_count":15070,"prompt_eval_duration":55400000000}}"""

        assertEquals(Stats(null, 55_400), OllamaPromptStats.parse(payload))
    }

    @Test
    fun `returns nulls for payloads it cannot read`() {
        for (payload in listOf(null, "", "not json", """{"normalized_response":"ok"}""", """{"raw_last_chunk":"[1,2]"}""")) {
            assertEquals(Stats(null, null), OllamaPromptStats.parse(payload), "payload: $payload")
        }
    }
}
