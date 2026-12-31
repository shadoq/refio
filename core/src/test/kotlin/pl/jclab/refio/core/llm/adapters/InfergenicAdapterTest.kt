package pl.jclab.refio.core.llm.adapters

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.content.TextContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.gson.gson
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMContentPart
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.ModelCapability
import pl.jclab.refio.core.llm.ProviderToolSupport
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.LLMRetryHandler
import pl.jclab.refio.core.tools.base.ToolSchema
import java.io.File
import java.net.ConnectException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Infergenic is the user's own local model daemon. Its OpenAI-compatible routes refuse every field
 * they do not know with a 400, report the context window only through its native API, and answer
 * failures with machine-readable codes. These tests pin what Refio sends there and how it reads
 * what comes back, against a fake HTTP engine (no daemon runs).
 *
 * Generation runs here in the `chat_completions` mode for older deployments; the default route is
 * covered by [InfergenicResponsesTest].
 */
class InfergenicAdapterTest {

    private val daemon = "http://127.0.0.1:8737"

    /** Every top-level field `/v1/chat/completions` of Infergenic accepts (its request parser). */
    private val acceptedFields = setOf(
        "model", "messages", "temperature", "top_p", "reasoning_effort", "max_completion_tokens",
        "max_tokens", "seed", "stream", "stream_options", "n", "user", "store", "metadata",
        "service_tier", "safety_identifier", "prompt_cache_key", "tools", "tool_choice",
        "parallel_tool_calls", "response_format", "logprobs", "presence_penalty", "frequency_penalty",
        "modalities", "context_tokens",
    )

    @AfterEach
    fun tearDown() {
        ProviderToolSupport.reset()
        InfergenicAdapter.forgetToolSupport()
        InfergenicAdapter.forgetContextRefusals()
    }

    @Test
    fun `request body never carries request_id stop or nonzero penalties because Infergenic refuses unknown fields`() = runTest {
        val body = captureChatBody(
            kwargs = mapOf(
                "stop" to listOf("</answer>"),
                "frequency_penalty" to 0.5,
                "presence_penalty" to 0.0,
                "top_p" to 0.9,
            )
        )

        assertFalse(body.has("request_id"), "request_id is not an OpenAI field and Infergenic refuses it")
        assertFalse(body.has("stop"), "Infergenic refuses stop")
        assertFalse(body.has("frequency_penalty"), "a penalty other than 0 is refused")
        assertEquals(0.0, body.get("presence_penalty").asDouble, "a penalty of exactly 0 is accepted and may stay")
        assertEquals(0.9, body.get("top_p").asDouble)
        val unknown = body.keySet() - acceptedFields
        assertTrue(unknown.isEmpty(), "fields Infergenic would refuse: $unknown")
    }

    @Test
    fun `a context size the user set goes with every request and an unset one leaves the window to the daemon`() = runTest {
        val set = captureChatBody(config = config(contextSize = 65536))
        assertEquals(65536, set.get("context_tokens").asInt)

        val unset = captureChatBody()
        assertFalse(unset.has("context_tokens"), "a default of Refio must not replace the daemon's own setting")
    }

    @Test
    fun `an explicit max context lowers the window asked of the daemon`() = runTest {
        val body = captureChatBody(config = config(contextSize = 65536, maxContextSize = 40000))

        assertEquals(40000, body.get("context_tokens").asInt)
    }

    @Test
    fun `a daemon that does not know context_tokens is asked again without it and its own window counts`() = runTest {
        for (streaming in listOf(false, true)) {
            InfergenicAdapter.forgetContextRefusals()
            val asked = mutableListOf<Boolean>()
            val config = config(contextSize = 65536)
            val adapter = adapter(client { request ->
                val withContext = (request.body as TextContent).text.contains("context_tokens")
                asked += withContext
                when {
                    withContext -> respondJson(OLD_DAEMON_REFUSAL, HttpStatusCode.BadRequest)
                    streaming -> respondSse("""data: {"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""" + "\n\ndata: [DONE]\n\n")
                    else -> respondJson(okChat())
                }
            }, config)

            repeat(2) {
                val answer = adapter.chat(
                    messages = listOf(LLMMessage("user", "hi")),
                    systemMessages = emptyList(),
                    maxTokens = 64,
                    temperature = 0.2,
                    streaming = streaming,
                    onStreamChunk = { },
                    kwargs = emptyMap(),
                )
                assertEquals("ok", answer.content)
            }

            assertEquals(listOf(true, false, false), asked, "refused once, then never sent again (streaming=$streaming)")
            assertNull(InfergenicAdapter.requestedContextSize(config, null))
        }
    }

    @Test
    fun `a context size the daemon finds invalid is an error and is not dropped in silence`() = runTest {
        val adapter = adapter(client {
            respondJson(
                """{"error":{"message":"context_tokens must be a whole number from 256 to 1048576","type":"invalid_request_error","param":"context_tokens","code":"invalid_request"}}""",
                HttpStatusCode.BadRequest,
            )
        }, config(contextSize = 100))

        val error = assertFailsWith<RefioError.LLMError> { adapter.chatOnce() }

        assertTrue(error.message.orEmpty().contains("256"), "got: ${error.message}")
    }

    @Test
    fun `response_format is dropped when tools are sent because Infergenic runs one or the other`() = runTest {
        val body = captureChatBody(
            kwargs = mapOf(
                "native_tools" to listOf(readFileSchema()),
                "response_format" to mapOf("type" to "json_object"),
            )
        )

        assertTrue(body.has("tools"), "the tools are what AGENT mode needs")
        assertFalse(body.has("response_format"))
    }

    @Test
    fun `response_format is kept when no tools are sent`() = runTest {
        val body = captureChatBody(kwargs = mapOf("response_format" to mapOf("type" to "json_object")))

        assertEquals("json_object", body.getAsJsonObject("response_format").get("type").asString)
    }

    @Test
    fun `image parts are removed so an IDE screenshot cannot fail the turn`() = runTest {
        val message = LLMMessage(
            role = "user",
            content = "what is on the screen",
            parts = listOf(
                LLMContentPart.Text("what is on the screen"),
                LLMContentPart.Image(mediaType = "image/png", base64Data = "iVBORw0KGgo="),
            ),
        )

        val body = captureChatBody(messages = listOf(message))

        val sent = body.getAsJsonArray("messages").last().asJsonObject
        assertEquals("what is on the screen", sent.get("content").asString)
        assertFalse(body.toString().contains("image_url"), "an image part gets a 400 from Infergenic")
    }

    @Test
    fun `reasoning effort follows the thinking level and an explicit off becomes none`() = runTest {
        val thinking = captureChatBody(kwargs = mapOf("thinking" to "high"))
        assertEquals("high", thinking.get("reasoning_effort").asString)

        val unset = captureChatBody()
        assertFalse(unset.has("reasoning_effort"), "without a choice the model thinks as its template says")

        val explicitOff = captureChatBody(config = config(reasoningEffort = "OFF"))
        assertEquals("none", explicitOff.get("reasoning_effort").asString)
    }

    @Test
    fun `the strongest levels are sent as xhigh and never lowered to high`() = runTest {
        for (level in listOf("xhigh", "max")) {
            assertEquals("xhigh", captureChatBody(kwargs = mapOf("thinking" to level)).get("reasoning_effort").asString)
        }
    }

    @Test
    fun `reasoning_content is thinking even in an answer that has nothing else`() = runTest {
        val json = adapter(client {
            respondJson("""{"choices":[{"message":{"role":"assistant","content":"","reasoning_content":"hm"},"finish_reason":"length"}]}""")
        }).chatOnce()
        assertEquals("" to "hm", json.content to json.thinking)

        val chunks = mutableListOf<pl.jclab.refio.core.llm.StreamChunk>()
        val streamed = adapter(client {
            respondSse(
                """data: {"choices":[{"delta":{"reasoning_content":"h"}}]}""" + "\n\n" +
                    """data: {"choices":[{"delta":{"reasoning_content":"m"},"finish_reason":"length"}]}""" + "\n\ndata: [DONE]\n\n"
            )
        }).chat(
            messages = listOf(LLMMessage("user", "hi")), systemMessages = emptyList(), maxTokens = 64,
            temperature = 0.2, streaming = true, onStreamChunk = { chunks += it }, kwargs = emptyMap(),
        )
        assertEquals("" to "hm", streamed.content to streamed.thinking)
        assertEquals(listOf("h", "m"), chunks.mapNotNull { it.thinking })
        assertTrue(chunks.all { it.delta.isEmpty() }, "thinking is not answer text")
    }

    @Test
    fun `context_exceeded maps to context overflow with the daemon numbers`() = runTest {
        val adapter = adapter(client { respondJson(errorBody("context_exceeded",
            "the prompt takes 70000 tokens, max_tokens is 4096 and the context of this load is 65536 tokens: too long. The prompt is not shortened."),
            HttpStatusCode.BadRequest) })

        val error = assertFailsWith<RefioError.LLMContextOverflow> { adapter.chatOnce() }

        val cause = error.originalCause?.message.orEmpty()
        assertTrue(cause.contains("70000") && cause.contains("65536"), "the daemon's numbers must reach the user, got: $cause")
    }

    @Test
    fun `does_not_fit is not retried`() = runTest {
        val adapter = adapter(client { respondJson(errorBody("does_not_fit",
            "qwen3:30b needs 21.4 GiB and the budget leaves 12.0 GiB"), HttpStatusCode.BadRequest) })
        val mapped = assertFailsWith<RefioError> { adapter.chatOnce() }
        assertTrue(mapped.message.orEmpty().contains("does not fit"), "the user must read why, got: ${mapped.message}")

        val llmClient = mockk<LLMClient>()
        coEvery {
            llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } throws mapped
        assertFailsWith<RefioError> {
            LLMRetryHandler(llmClient).callWithRetry(
                provider = "infergenic",
                model = "qwen3:30b",
                messages = listOf(LLMMessage("user", "hi")),
                taskId = "task-1",
                source = "test",
                maxRetries = 3,
                baseDelayMs = 1,
            )
        }

        coVerify(exactly = 1) {
            llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `queue_full maps to rate limit`() = runTest {
        val adapter = adapter(client { respondJson(errorBody("queue_full",
            "the queue holds 32 jobs, the most it takes; try again when one has started"), HttpStatusCode.TooManyRequests) })

        assertFailsWith<RefioError.LLMRateLimit> { adapter.chatOnce() }
    }

    @Test
    fun `model_not_found tells the user to add the model in Infergenic`() = runTest {
        val adapter = adapter(client { respondJson(errorBody("model_not_found", "The model `qwen3:4b` does not exist."), HttpStatusCode.NotFound) })

        val error = assertFailsWith<RefioError.LLMModelNotFound> { adapter.chatOnce() }

        assertTrue(error.message.orEmpty().contains("Infergenic"), "got: ${error.message}")
    }

    @Test
    fun `tools_unsupported switches the turn to the text tool protocol`() = runTest {
        val adapter = adapter(client { respondJson(errorBody("tools_unsupported",
            "the chat template of the model qwen3:4b does not name `tools`: it cannot be given tools"), HttpStatusCode.BadRequest) })

        assertFailsWith<pl.jclab.refio.core.llm.ToolsNotSupportedException> {
            adapter.chatOnce(kwargs = mapOf("native_tools" to listOf(readFileSchema())))
        }
    }

    @Test
    fun `error as last stream event ends the turn as a failure not an empty answer`() = runTest {
        val adapter = adapter(client {
            respondSse(
                """data: {"choices":[{"delta":{"content":"par"}}]}""" + "\n\n" +
                    """data: {"error":{"message":"the engine stopped: out of memory","type":"server_error","param":null,"code":"model_load_failed"}}""" + "\n\n"
            )
        })

        val error = assertFailsWith<RefioError> {
            adapter.chat(
                messages = listOf(LLMMessage("user", "hi")),
                systemMessages = emptyList(),
                maxTokens = 64,
                temperature = 0.2,
                streaming = true,
                onStreamChunk = { },
                kwargs = emptyMap(),
            )
        }

        assertTrue(error.message.orEmpty().contains("out of memory"), "the daemon's reason must be shown, got: ${error.message}")
    }

    @Test
    fun `models list keeps conversation models and takes the window from daemon context_tokens`() = runTest {
        val adapter = adapter(nativeDaemon(
            models = """[
                {"id":"m1","name":"qwen3:4b","task":"conversation","state":"unloaded","tool_template":true},
                {"id":"m2","name":"nomic-embed-text:latest","task":"embedding","state":"unloaded","tool_template":false},
                {"id":"m3","name":"sdxl","task":"image","state":"unloaded","tool_template":false}
            ]""",
            config = """{"revision":3,"settings":[{"key":"addr","value":"127.0.0.1:8737","origin":"default"},{"key":"context_tokens","value":"65536","origin":"file"}]}""",
        ))

        val models = adapter.listModels()

        assertEquals(listOf("qwen3:4b"), models.map { it.id })
        assertEquals(65536, models.single().maxContext)
        assertEquals("infergenic", models.single().provider)
    }

    @Test
    fun `without the daemon's context_tokens the fallback size is the window`() = runTest {
        val adapter = adapter(
            nativeDaemon(
                models = """[{"id":"m1","name":"qwen3:4b","task":"conversation","state":"ready","tool_template":true}]""",
                config = null,
            ),
            config = config(fallbackContextSize = 16384),
        )

        assertEquals(16384, adapter.listModels().single().maxContext)
    }

    @Test
    fun `tool support comes from tool_template or tool_format`() = runTest {
        val configService = config()
        val adapter = adapter(nativeDaemon(
            models = """[
                {"id":"a","name":"templated","task":"conversation","state":"unloaded","tool_template":true},
                {"id":"b","name":"formatted","task":"conversation","state":"unloaded","tool_template":false,"tool_format":"qwen3"},
                {"id":"c","name":"plain","task":"conversation","state":"unloaded","tool_template":false}
            ]""",
            config = null,
        ), configService)

        val models = adapter.listModels().associateBy { it.id }

        assertEquals(true, ProviderToolSupport.cached("infergenic", "templated", configService))
        assertEquals(true, ProviderToolSupport.cached("infergenic", "formatted", configService))
        assertEquals(false, ProviderToolSupport.cached("infergenic", "plain", configService))
        assertTrue(ModelCapability.TOOL_USE.name in models.getValue("templated").capabilities)
        assertFalse(ModelCapability.TOOL_USE.name in models.getValue("plain").capabilities)
    }

    @Test
    fun `native api requests carry the client header`() = runTest {
        val headersByPath = mutableMapOf<String, String?>()
        val adapter = adapter(client { request ->
            headersByPath[request.url.encodedPath] = request.headers["X-Infergenic-Client"]
            when (request.url.encodedPath) {
                "/api/v1/models" -> respondJson("""[{"id":"m1","name":"qwen3:4b","task":"conversation","state":"ready","tool_template":true}]""")
                "/api/v1/config" -> respondJson("""{"revision":1,"settings":[{"key":"context_tokens","value":"32768","origin":"default"}]}""")
                else -> respondJson(okChat())
            }
        })

        adapter.listModels()
        adapter.chatOnce()

        assertTrue(!headersByPath["/api/v1/models"].isNullOrBlank(), "the daemon answers 403 to /api/v1 without it")
        assertTrue(!headersByPath["/api/v1/config"].isNullOrBlank())
        assertNull(headersByPath["/v1/chat/completions"], "the compatible routes do not need it")
    }

    @Test
    fun `an old daemon without the native model list falls back to the compatible list`() = runTest {
        val adapter = adapter(
            client { request ->
                when (request.url.encodedPath) {
                    "/v1/models" -> respondJson("""{"object":"list","data":[{"id":"qwen3:4b","object":"model","created":1,"owned_by":"infergenic"}]}""")
                    else -> respondJson("""{"error":{"code":"not_found","message":"There is no such route."}}""", HttpStatusCode.NotFound)
                }
            },
            config = config(fallbackContextSize = 24576),
        )

        val models = adapter.listModels()

        assertEquals(listOf("qwen3:4b"), models.map { it.id })
        assertEquals(24576, models.single().maxContext)
    }

    @Test
    fun `connection refused gives the start-the-daemon message`() = runTest {
        val adapter = adapter(client { throw ConnectException("Connection refused") })

        val chatError = assertFailsWith<RefioError.LLMConnectionFailed> { adapter.chatOnce() }
        val listError = assertFailsWith<RefioError.LLMConnectionFailed> { adapter.listModels() }

        for (error in listOf(chatError, listError)) {
            val message = error.message.orEmpty()
            assertTrue(message.contains("infergenic start"), "the user must learn how to start it, got: $message")
            assertTrue(message.contains(daemon), "the user must see which address was tried, got: $message")
        }
    }

    @Test
    fun `endpoint falls back to INFERGENIC_ADDR then daemon addr then the default`(@TempDir home: File) {
        val env = mutableMapOf<String, String>()
        fun resolve(configured: String? = null) =
            InfergenicAdapter.resolveEndpoint(configured, env = { env[it] }, homeDir = home.path)

        assertEquals("http://127.0.0.1:8737", resolve(), "nothing set: the daemon's default address")

        File(home, ".infergenic").mkdirs()
        File(home, ".infergenic/daemon.addr").writeText("127.0.0.1:9200\n")
        assertEquals("http://127.0.0.1:9200", resolve(), "the running daemon announces its address")

        env["INFERGENIC_ADDR"] = "127.0.0.1:9100"
        assertEquals("http://127.0.0.1:9100", resolve(), "the variable wins over the file")

        assertEquals("http://10.0.0.5:9000", resolve("http://10.0.0.5:9000/"), "the setting wins over both")
    }

    @Test
    fun `daemon addr is read from INFERGENIC_ROOT when that is set`(@TempDir home: File, @TempDir root: File) {
        File(root, "daemon.addr").writeText("127.0.0.1:9300")

        val endpoint = InfergenicAdapter.resolveEndpoint(null, env = { if (it == "INFERGENIC_ROOT") root.path else null }, homeDir = home.path)

        assertEquals("http://127.0.0.1:9300", endpoint)
    }

    @Test
    fun `an announced wildcard address is reached on loopback`(@TempDir home: File) {
        File(home, ".infergenic").mkdirs()
        File(home, ".infergenic/daemon.addr").writeText("0.0.0.0:8737")
        assertEquals("http://127.0.0.1:8737", InfergenicAdapter.resolveEndpoint(null, env = { null }, homeDir = home.path))

        File(home, ".infergenic/daemon.addr").writeText("[::]:8737")
        assertEquals("http://127.0.0.1:8737", InfergenicAdapter.resolveEndpoint(null, env = { null }, homeDir = home.path))
    }

    // ---- helpers ----

    private suspend fun InfergenicAdapter.chatOnce(kwargs: Map<String, Any> = emptyMap()) = chat(
        messages = listOf(LLMMessage("user", "hi")),
        systemMessages = listOf("be brief"),
        maxTokens = 64,
        temperature = 0.2,
        streaming = false,
        onStreamChunk = null,
        kwargs = kwargs,
    )

    private suspend fun captureChatBody(
        kwargs: Map<String, Any> = emptyMap(),
        messages: List<LLMMessage> = listOf(LLMMessage("user", "hi")),
        config: ConfigService = config(),
    ): JsonObject {
        var captured: String? = null
        val adapter = adapter(client { request ->
            captured = (request.body as TextContent).text
            respondJson(okChat())
        }, config)
        adapter.chat(
            messages = messages,
            systemMessages = listOf("be brief"),
            maxTokens = 64,
            temperature = 0.2,
            streaming = false,
            onStreamChunk = null,
            kwargs = kwargs,
        )
        return JsonParser.parseString(captured ?: error("the adapter sent no body")).asJsonObject
    }

    private fun adapter(client: HttpClient, config: ConfigService = config()) = InfergenicAdapter(
        model = "qwen3:4b",
        configService = config,
        httpClientOverride = client,
        env = { null },
        homeDir = null,
    )

    private fun config(
        fallbackContextSize: Int = ConfigKeys.PROVIDER_INFERGENIC_CONTEXT_SIZE.default,
        reasoningEffort: String? = null,
        contextSize: Int? = null,
        maxContextSize: Int? = null,
    ): ConfigService {
        val config = mockk<ConfigService>()
        every { config.get(any(), any(), any(), any()) } returns null
        every { config.get(ConfigKeys.GENERAL_REASONING_EFFORT.key, any(), any(), any()) } returns reasoningEffort
        every { config.getTyped(ConfigKeys.API_CALL_TIMEOUT, any()) } returns ConfigKeys.API_CALL_TIMEOUT.default
        every { config.getTyped(ConfigKeys.MAX_OUTPUT_SIZE, any()) } returns ConfigKeys.MAX_OUTPUT_SIZE.default
        every { config.getTyped(ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT, any()) } returns daemon
        every { config.getTyped(ConfigKeys.PROVIDER_INFERGENIC_API_KEY, any()) } returns null
        every { config.getTyped(ConfigKeys.PROVIDER_INFERGENIC_API, any()) } returns "chat_completions"
        every { config.getTyped(ConfigKeys.PROVIDER_INFERGENIC_CONTEXT_SIZE, any()) } returns (contextSize ?: fallbackContextSize)
        every { config.get(ConfigKeys.PROVIDER_INFERGENIC_CONTEXT_SIZE.key, any(), any(), any()) } returns contextSize?.toString()
        every { config.get(ConfigKeys.MAX_CONTEXT_SIZE.key, any(), any(), any()) } returns maxContextSize?.toString()
        return config
    }

    private fun nativeDaemon(models: String, config: String?): HttpClient = client { request ->
        when (request.url.encodedPath) {
            "/api/v1/models" -> respondJson(models)
            "/api/v1/config" -> if (config != null) {
                respondJson(config)
            } else {
                respondJson("""{"error":{"code":"internal","message":"no settings"}}""", HttpStatusCode.InternalServerError)
            }
            else -> respondJson(okChat())
        }
    }

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): HttpClient =
        HttpClient(MockEngine(handler)) { install(ContentNegotiation) { gson { serializeNulls() } } }

    private fun MockRequestHandleScope.respondJson(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    private fun MockRequestHandleScope.respondSse(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType("text", "event-stream").toString()))

    private fun okChat() =
        """{"id":"chatcmpl-1","choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],"usage":{"prompt_tokens":5,"completion_tokens":1,"total_tokens":6}}"""

    private fun errorBody(code: String, message: String) =
        """{"error":{"message":"$message","type":"invalid_request_error","param":null,"code":"$code"}}"""

    private fun readFileSchema() = ToolSchema(
        name = "read_file",
        description = "Read a file",
        parametersJsonSchema = mapOf("type" to "object", "properties" to mapOf("path" to mapOf("type" to "string"))),
    )

    private companion object {
        /** What a daemon from before the field answers, word for word. */
        const val OLD_DAEMON_REFUSAL =
            """{"error":{"message":"context_tokens are not supported by this version","type":"invalid_request_error","param":"context_tokens","code":"invalid_request"}}"""
    }
}
