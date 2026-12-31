package pl.jclab.refio.core.api.modules

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.gson.gson
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import pl.jclab.refio.core.llm.NoEgressViolationException
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.services.OllamaEmbeddingProvider
import pl.jclab.refio.core.services.OpenAICompatibleEmbeddingProvider
import pl.jclab.refio.core.services.OpenAIEmbeddingProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * `models.embedding_model` decides where the indexed project content is sent, so getting this
 * mapping wrong is a data-egress problem, not a configuration inconvenience.
 *
 * Regression: an unrecognized provider id used to log a warning and fall through to OpenAI, so
 * `lmstudio/jina-v5` silently uploaded the project to api.openai.com whenever a key was present.
 */
class EmbeddingProviderFactoryTest {

    @Test
    fun `an unrecognized provider fails instead of quietly sending the project to OpenAI`() {
        val factory = EmbeddingProviderFactory(config())

        val error = assertFailsWith<RefioError.ProviderNotConfigured> {
            factory.create("lmstudio/jina-embeddings-v5")
        }

        assertTrue(
            error.message!!.contains("lmstudio"),
            "the error has to name the provider the user actually configured"
        )
    }

    @Test
    fun `unprefixed unknown embedding model is refused instead of sent to OpenAI`() {
        val factory = EmbeddingProviderFactory(config())

        val error = assertFailsWith<RefioError.ProviderNotConfigured> {
            factory.create("jina-embeddings-v5")
        }

        val message = error.message!!
        assertTrue(message.contains("ollama/jina-embeddings-v5"), "the error has to show how to write the name, got: $message")
        assertTrue(message.contains("openai_compatible/jina-embeddings-v5"), "the error has to show how to write the name, got: $message")
        assertFailsWith<RefioError.ProviderNotConfigured>("resolve is what startup uses to pick the provider") {
            factory.resolve("jina-embeddings-v5")
        }
    }

    @Test
    fun `a self-hosted embeddings endpoint is used when configured`() {
        val factory = EmbeddingProviderFactory(config(embeddingsBaseUrl = "http://localhost:8081/v1"))

        val provider = factory.create("openai_compatible/jina-embeddings-v5")

        assertTrue(provider is OpenAICompatibleEmbeddingProvider)
    }

    @Test
    fun `selecting the self-hosted endpoint without a base URL names the missing key`() {
        val factory = EmbeddingProviderFactory(config())

        val error = assertFailsWith<RefioError.ProviderNotConfigured> {
            factory.create("openai_compatible/jina-embeddings-v5")
        }

        assertTrue(
            error.message!!.contains(ConfigKeys.PROVIDER_EMBEDDINGS_BASE_URL.key),
            "an actionable error has to say which key to set, got: ${error.message}"
        )
    }

    @Test
    fun `the built-in providers still resolve as before`() {
        val factory = EmbeddingProviderFactory(config())

        assertTrue(factory.create("ollama/nomic-embed-text") is OllamaEmbeddingProvider)
        assertTrue(factory.create("openai/text-embedding-3-small") is OpenAIEmbeddingProvider)
        assertTrue(factory.create("nomic-embed-text") is OllamaEmbeddingProvider, "bare Ollama model name")
        assertTrue(factory.create("text-embedding-3-small") is OpenAIEmbeddingProvider, "bare OpenAI model name")
    }

    @Test
    fun `resolve splits the provider prefix from the model name`() {
        val factory = EmbeddingProviderFactory(config())

        assertEquals("openai_compatible" to "jina-embeddings-v5", factory.resolve("openai_compatible/jina-embeddings-v5"))
        assertEquals("ollama" to "nomic-embed-text", factory.resolve("ollama/nomic-embed-text"))
    }

    // The factories below are built before runTest: the first mockk() of ConfigService in the test JVM
    // takes several seconds, and inside runTest that counts against its 10 s limit.

    @Test
    fun `infergenic embedding provider posts to the daemon v1 embeddings`() {
        var requestUrl: String? = null
        val factory = EmbeddingProviderFactory(
            infergenicConfig(endpoint = "http://127.0.0.1:18737"),
            httpClientOverride = embeddingClient { url -> requestUrl = url },
        )

        runTest {
            val vector = factory.create("infergenic/nomic-embed-text:latest").generateEmbedding("hello", "nomic-embed-text:latest")

            assertEquals("http://127.0.0.1:18737/v1/embeddings", requestUrl)
            assertEquals(2, vector.size)
        }
    }

    @Test
    fun `infergenic embeddings on a LAN address are blocked under no-egress`() {
        // A LAN address passes no-egress for Ollama, but an Infergenic daemon off loopback runs on
        // another machine, and the indexed project must not go there.
        var called = false
        val factory = EmbeddingProviderFactory(
            infergenicConfig(endpoint = "http://192.168.1.20:8737", noEgress = true),
            httpClientOverride = embeddingClient { called = true },
        )

        runTest {
            assertFailsWith<NoEgressViolationException> {
                factory.create("infergenic/nomic-embed-text:latest").generateEmbedding("hello", "nomic-embed-text:latest")
            }
            assertFalse(called, "nothing may be sent before the gate decides")
        }
    }

    @Test
    fun `wrong_task explains that the model is a conversation model`() {
        val client = HttpClient(MockEngine {
            respond(
                content = """{"error":{"message":"model qwen3:4b has the task conversation; this route serves embedding","type":"invalid_request_error","param":"model","code":"wrong_task"}}""",
                status = HttpStatusCode.BadRequest,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }) { install(ContentNegotiation) { gson() } }
        val factory = EmbeddingProviderFactory(infergenicConfig(endpoint = "http://127.0.0.1:18738"), httpClientOverride = client)

        // The first HTTP call in the test JVM also loads the client classes, which can take over 10 s.
        runTest(timeout = 60.seconds) {
            val error = assertFailsWith<Exception> {
                factory.create("infergenic/qwen3:4b").generateEmbedding("hello", "qwen3:4b")
            }

            assertTrue(
                error.message.orEmpty().contains("not an embedding model"),
                "the user must learn the model is the wrong kind, got: ${error.message}"
            )
        }
    }

    private fun embeddingClient(onRequest: (String) -> Unit) = HttpClient(MockEngine { request ->
        onRequest(request.url.toString())
        respond(
            content = """{"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.25,-0.5]}],"model":"nomic-embed-text:latest","usage":{"prompt_tokens":1,"total_tokens":1}}""",
            status = HttpStatusCode.OK,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
    }) { install(ContentNegotiation) { gson() } }

    private fun infergenicConfig(endpoint: String, noEgress: Boolean = false) =
        mockk<pl.jclab.refio.core.services.ConfigService>().also {
            every { it.getTyped(ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT, any()) } returns endpoint
            every { it.getTyped(ConfigKeys.PROVIDER_INFERGENIC_API_KEY, any()) } returns null
            every { it.getTyped<Boolean>(ConfigKeys.GENERAL_NO_EGRESS_ENABLED, any()) } returns noEgress
        }

    private fun config(embeddingsBaseUrl: String? = null) = mockk<pl.jclab.refio.core.services.ConfigService>().also {
        every { it.getTyped(ConfigKeys.PROVIDER_OLLAMA_ENDPOINT) } returns "http://localhost:11434"
        every { it.getTyped(ConfigKeys.PROVIDER_EMBEDDINGS_BASE_URL) } returns embeddingsBaseUrl
        every { it.getTyped(ConfigKeys.PROVIDER_EMBEDDINGS_API_KEY) } returns null
    }
}
