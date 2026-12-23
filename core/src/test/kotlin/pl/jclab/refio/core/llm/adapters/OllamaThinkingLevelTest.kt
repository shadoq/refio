package pl.jclab.refio.core.llm.adapters

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.gson.gson
import kotlinx.coroutines.test.runTest
import pl.jclab.refio.core.llm.LLMMessage
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The reasoning level chosen in Settings has to reach the model, but only under a name the model
 * knows: Ollama refuses or ignores the others.
 */
class OllamaThinkingLevelTest {

    private var showCalls = 0

    @BeforeTest
    fun forgetAnswers() = OllamaAdapter.resetThinkingValues()

    /** Runs one chat per effort against a server that describes the model with [show]; returns the sent `think` values. */
    private suspend fun sentThink(show: String?, vararg efforts: Any?): List<Any> {
        val sent = mutableListOf<Any>()
        val engine = MockEngine { request ->
            val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            if (request.url.encodedPath == OllamaAdapter.SHOW_ENDPOINT) {
                showCalls++
                if (show == null) respond("""{"error":"not found"}""", HttpStatusCode.NotFound, json) else respond(show, headers = json)
            } else {
                val body: JsonObject = JsonParser.parseString(String(request.body.toByteArray())).asJsonObject
                val think = body.getAsJsonPrimitive("think")
                sent += if (think.isBoolean) think.asBoolean else think.asString
                respond("""{"model":"m","message":{"role":"assistant","content":"ok"},"done":true,"done_reason":"stop"}""", headers = json)
            }
        }
        val adapter = OllamaAdapter(
            model = "m",
            baseUrlOverride = "http://ollama.test",
            httpClientOverride = HttpClient(engine) { install(ContentNegotiation) { gson() } },
        )
        for (effort in efforts) {
            adapter.chat(
                messages = listOf(LLMMessage(role = "user", content = "hi")),
                systemMessages = emptyList(),
                maxTokens = 100,
                temperature = 0.7,
                streaming = false,
                onStreamChunk = null,
                kwargs = if (effort == null) emptyMap() else mapOf("thinking" to effort),
            )
        }
        return sent
    }

    private fun show(values: String) = """{"capabilities":["completion","thinking"],"thinking":{"values":$values}}"""

    @Test
    fun `the chosen level is sent by name to a model that has levels, and asked about once`() = runTest {
        assertEquals(
            listOf<Any>("low", "medium", "high"),
            sentThink(show("""["low","medium","high"]"""), "low", "medium", "high"),
        )
        assertEquals(1, showCalls)
    }

    @Test
    fun `a level the model does not have becomes the next stronger one, or its strongest`() = runTest {
        // Qwen 4 has no medium.
        assertEquals(listOf<Any>("low", "high", "high"), sentThink(show("""[false,"low","high","xhigh"]"""), "low", "medium", "high"))
        OllamaAdapter.resetThinkingValues()
        assertEquals(listOf<Any>("medium"), sentThink(show("""["low","medium"]"""), "high"))
    }

    @Test
    fun `a model with a plain switch, or a server that does not describe thinking, gets true`() = runTest {
        assertEquals(listOf<Any>(true), sentThink(show("[false,true]"), "high"))
        OllamaAdapter.resetThinkingValues()
        assertEquals(listOf<Any>(true), sentThink("""{"capabilities":["completion","thinking"]}""", "high"))
        OllamaAdapter.resetThinkingValues()
        assertEquals(listOf<Any>(true), sentThink(null, "high"))
    }

    @Test
    fun `thinking off stays false and does not ask the server`() = runTest {
        assertEquals(listOf<Any>(false), sentThink(show("""["low","high"]"""), null))
        assertEquals(0, showCalls)
    }
}
