package pl.jclab.refio.core.llm

import com.google.gson.Gson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.gson.gson
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.config.ConfigKey
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.ConfigScope
import pl.jclab.refio.core.services.ConfigService
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * How long a reply the provider is asked to allow when the caller names no limit, as the agent loop
 * does. Capping it at `limits.max_output_size` cut whole-file writes off at ~32k tokens on models
 * that can return 128k.
 */
class LLMClientOutputLimitTest {

    @Test
    fun `a model with a known limit gets that limit, whatever the configured size is`() {
        assertEquals(128_000, sentLimit("anthropic", "claude-sonnet-5-5"))
    }

    @Test
    fun `a model without a known limit gets the configured size`() {
        assertEquals(CONFIGURED, sentLimit("anthropic", "claude-not-in-the-table"))
    }

    @Test
    fun `a limit named by the caller is kept`() {
        assertEquals(1_500, sentLimit("anthropic", "claude-sonnet-5-5", maxTokens = 1_500))
    }

    @Test
    fun `the reasoning allowance never asks for more than the model can return`() {
        assertEquals(128_000, sentLimit("openai", "gpt-5.5", field = "max_completion_tokens"))
    }

    @Test
    fun `a long conversation leaves less than the full limit so prompt and reply fit the window`() {
        // 200k window, 64k limit: a prompt of ~150k tokens plus 64k would be rejected by the provider.
        val prompt = "word ".repeat(120_000)
        val promptTokens = LLMClient.prepareRequestPayload(listOf(LLMMessage("user", prompt))).estimatedInputTokens
        assertTrue(promptTokens in 137_000..179_000, "prompt size does not exercise the rule: $promptTokens")

        val sent = sentLimit("anthropic", "claude-sonnet-4-5", prompt = prompt)

        assertTrue(sent < 64_000 && sent >= CONFIGURED && promptTokens + sent <= 200_000, "prompt=$promptTokens sent=$sent")
    }

    private fun sentLimit(
        provider: String,
        model: String,
        maxTokens: Int? = null,
        prompt: String = "hi",
        field: String = "max_tokens",
    ): Int = runBlocking {
        var captured: String? = null
        val client = LLMClient(
            configService = config(),
            httpClientOverride = HttpClient(MockEngine { request ->
                captured = when (val body = request.body) {
                    is TextContent -> body.text
                    is OutgoingContent.ByteArrayContent -> body.bytes().decodeToString()
                    else -> error("unexpected body ${body::class}")
                }
                respond(
                    if (provider == "openai") OPENAI_OK else ANTHROPIC_OK,
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }) { install(ContentNegotiation) { gson() } },
        )
        client.complete(provider = provider, model = model, messages = listOf(LLMMessage("user", prompt)), maxTokens = maxTokens)
        (Gson().fromJson(captured!!, Map::class.java)[field] as Number).toInt()
    }

    private fun config(): ConfigService {
        val configService = mockk<ConfigService>(relaxed = true)
        every { configService.get(any(), any(), any(), any()) } returns null
        for (key in listOf(ConfigKeys.PROVIDER_ANTHROPIC_API_KEY.key, ConfigKeys.PROVIDER_OPENAI_API_KEY.key)) {
            every { configService.get(key, ConfigScope.APP, any(), any()) } returns "test-key"
        }
        every { configService.getTyped(any<ConfigKey<Any?>>(), any()) } answers { firstArg<ConfigKey<Any?>>().default }
        every { configService.getTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED, any()) } returns false
        every { configService.getTyped(ConfigKeys.MAX_OUTPUT_SIZE, any()) } returns CONFIGURED
        return configService
    }

    private companion object {
        const val CONFIGURED = 10_000
        val ANTHROPIC_OK = """
            {"id":"m1","model":"m","content":[{"type":"text","text":"ok"}],"stop_reason":"end_turn",
             "usage":{"input_tokens":1,"output_tokens":1}}
        """.trimIndent()
        val OPENAI_OK = """
            {"id":"c1","model":"m","choices":[{"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],
             "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
        """.trimIndent()
    }
}
