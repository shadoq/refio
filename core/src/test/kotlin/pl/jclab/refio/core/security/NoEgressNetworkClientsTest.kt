package pl.jclab.refio.core.security

import com.sun.net.httpserver.HttpServer
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.modules.EmbeddingProviderFactory
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.context.ContextItem
import pl.jclab.refio.core.context.ContextProviderExtras
import pl.jclab.refio.core.context.providers.UrlContextProvider
import pl.jclab.refio.core.db.ConfigScope
import pl.jclab.refio.core.db.repositories.ConfigRepository
import pl.jclab.refio.core.llm.NoEgressViolationException
import pl.jclab.refio.core.llm.listModelsAndClose
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.DocumentFetcher
import pl.jclab.refio.core.services.OllamaEmbeddingProvider
import pl.jclab.refio.core.services.OpenAIEmbeddingProvider
import pl.jclab.refio.core.utils.ProjectIdGenerator
import pl.jclab.refio.testutil.TestDatabase
import pl.jclab.refio.testutil.testNetworkPolicy
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Paths
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * With no-egress on, no client may send anything off the machine: not the indexed project to an
 * embedding server, not a key to a model list, not a request for a page.
 *
 * Remote targets are TEST-NET addresses (203.0.113.0/24), so a missing gate cannot reach anyone.
 */
class NoEgressNetworkClientsTest {

    private lateinit var db: TestDatabase.SharedInMemoryDb

    @BeforeEach
    fun setUp() {
        db = TestDatabase.createSharedInMemory()
    }

    @AfterEach
    fun tearDown() {
        db.keepAlive.close()
    }

    // ---------- embeddings ----------

    @Test
    fun `no-egress refuses a remote Ollama embedding endpoint for single and batch calls`(): Unit = runBlocking {
        OllamaEmbeddingProvider("http://203.0.113.7:11434", testNetworkPolicy(noEgress = true)).use { provider ->
            assertFailsWith<NoEgressViolationException> { provider.generateEmbedding("code", "nomic-embed-text") }
            assertFailsWith<NoEgressViolationException> { provider.generateBatch(listOf("code"), "nomic-embed-text") }
        }
    }

    @Test
    fun `the embedding factory gates the Ollama provider it builds`(): Unit = runBlocking {
        val factory = EmbeddingProviderFactory(
            config(
                ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key to "true",
                ConfigKeys.PROVIDER_OLLAMA_ENDPOINT.key to "http://203.0.113.7:11434",
            )
        )

        factory.create("ollama/nomic-embed-text").use { provider ->
            assertFailsWith<NoEgressViolationException> { provider.generateEmbedding("code", "nomic-embed-text") }
        }
    }

    @Test
    fun `no-egress still allows a loopback Ollama embedding endpoint`(): Unit = runBlocking {
        withServer("""{"model":"m","embeddings":[[1.0,2.0]]}""") { base, hits ->
            OllamaEmbeddingProvider(base, testNetworkPolicy(noEgress = true)).use { provider ->
                assertEquals(2, provider.generateEmbedding("code", "nomic-embed-text").size)
            }
            assertEquals(1, hits.get())
        }
    }

    @Test
    fun `no-egress refuses OpenAI embeddings`(): Unit = runBlocking {
        val previous = System.getProperty("OPENAI_API_KEY")
        System.setProperty("OPENAI_API_KEY", "test-key")
        try {
            OpenAIEmbeddingProvider(testNetworkPolicy(noEgress = true)).use { provider ->
                assertFailsWith<NoEgressViolationException> {
                    provider.generateEmbedding("code", "text-embedding-3-small")
                }
            }
        } finally {
            if (previous == null) System.clearProperty("OPENAI_API_KEY") else System.setProperty("OPENAI_API_KEY", previous)
        }
    }

    // ---------- model lists ----------

    @Test
    fun `no-egress refuses the model list of every cloud provider`(): Unit = runBlocking {
        val configService = config(ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key to "true")

        listOf("openai", "anthropic", "gemini", "openrouter", "zai", "generic_openai").forEach { provider ->
            assertFailsWith<NoEgressViolationException>(provider) { listModelsAndClose(provider, configService) }
        }
    }

    @Test
    fun `no-egress refuses the model list of a remote local-type server`(): Unit = runBlocking {
        val configService = config(
            ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key to "true",
            ConfigKeys.PROVIDER_OLLAMA_ENDPOINT.key to "http://203.0.113.7:11434",
            ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT.key to "http://192.168.1.20:8737",
        )

        assertFailsWith<NoEgressViolationException> { listModelsAndClose("ollama", configService) }
        assertFailsWith<NoEgressViolationException> { listModelsAndClose("infergenic", configService) }
    }

    @Test
    fun `no-egress still lists the models of a loopback Ollama`(): Unit = runBlocking {
        withServer("""{"models":[{"name":"qwen3:4b"}]}""") { base, _ ->
            val configService = config(
                ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key to "true",
                ConfigKeys.PROVIDER_OLLAMA_ENDPOINT.key to base,
            )

            assertEquals(listOf("qwen3:4b"), listModelsAndClose("ollama", configService)?.map { it.id })
        }
    }

    // ---------- @url ----------

    @Test
    fun `no-egress refuses an @url fetch before any request`() {
        val requests = AtomicInteger(0)
        val provider = urlProvider(noEgress = true, requests = requests)

        val item = fetch(provider, "http://public.example/page")

        assertTrue(item.content.contains("No-egress mode is enabled"), item.content)
        assertEquals(0, requests.get())
    }

    @Test
    fun `no-egress still lets @url read a local address`() {
        val requests = AtomicInteger(0)
        val provider = urlProvider(noEgress = true, requests = requests)

        val item = fetch(provider, "http://internal.example/page")

        assertTrue(item.content.contains("page body"), item.content)
        assertEquals(1, requests.get())
    }

    @Test
    fun `@url reads a private address when egress is allowed`() {
        val requests = AtomicInteger(0)
        val provider = urlProvider(noEgress = false, requests = requests)

        val item = fetch(provider, "http://internal.example/admin")

        assertTrue(item.content.contains("page body"), item.content)
        assertEquals(1, requests.get())
    }

    @Test
    fun `a public page cannot redirect @url to a private address`() {
        val requests = AtomicInteger(0)
        val provider = urlProvider(noEgress = false, requests = requests, redirectTo = "http://internal.example/admin")

        val item = fetch(provider, "http://public.example/page")

        assertTrue(item.content.contains("Blocked private"), item.content)
        assertEquals(1, requests.get())
    }

    @Test
    fun `an internal page may move @url to https on its own host, but not to another port of it`() {
        val upgraded = fetch(
            urlProvider(noEgress = false, requests = AtomicInteger(0), redirectTo = "https://internal.example/moved"),
            "http://internal.example/page",
        )
        val otherService = fetch(
            urlProvider(noEgress = false, requests = AtomicInteger(0), redirectTo = "http://internal.example:9200/moved"),
            "http://internal.example/page",
        )

        assertTrue(upgraded.content.contains("page body"), upgraded.content)
        assertTrue(otherService.content.contains("Blocked private"), otherService.content)
    }

    @Test
    fun `no-egress refuses a redirect from a local page to a public address`() {
        val requests = AtomicInteger(0)
        val provider = urlProvider(noEgress = true, requests = requests, redirectTo = "http://public.example/out")

        val item = fetch(provider, "http://internal.example/page")

        assertTrue(item.content.contains("No-egress mode is enabled"), item.content)
        assertEquals(1, requests.get())
    }

    @Test
    fun `@url still returns a public page and follows a public redirect`() {
        val requests = AtomicInteger(0)
        val provider = urlProvider(noEgress = false, requests = requests, redirectTo = "/moved")

        val item = fetch(provider, "http://public.example/page")

        assertTrue(item.content.contains("page body"), item.content)
        assertEquals(2, requests.get())
    }

    // ---------- documentation indexing ----------

    @Test
    fun `no-egress refuses a documentation fetch from a public address`() {
        val fetcher = DocumentFetcher(testNetworkPolicy(noEgress = true, resolveAll = ::resolveExample), jsWaitMs = 0)

        assertFailsWith<NoEgressViolationException> { fetcher.fetch("http://public.example/guide") }
    }

    @Test
    fun `no-egress still fetches a documentation page from this machine`() {
        withServer("<html><body>docs</body></html>", "text/html") { base, _ ->
            val fetched = DocumentFetcher(testNetworkPolicy(noEgress = true), jsWaitMs = 0).fetch("$base/guide")

            assertTrue(fetched.html.contains("docs"), fetched.html)
        }
    }

    @Test
    fun `a documentation page is fetched with egress allowed`() {
        withServer("<html><body>docs</body></html>", "text/html") { base, _ ->
            val fetched = DocumentFetcher(testNetworkPolicy(noEgress = false), jsWaitMs = 0).fetch("$base/guide")

            assertTrue(fetched.html.contains("docs"), fetched.html)
        }
    }

    // ---------- per-project setting ----------

    @Test
    fun `a project that turns no-egress on closes the gate built from its path`() {
        val root = Paths.get("build", "no-egress-project").toAbsolutePath().toString()
        ConfigService(ConfigRepository(), defaultProjectId = ProjectIdGenerator.generate(Paths.get(root)))
            .setTyped(ConfigKeys.GENERAL_NO_EGRESS_ENABLED, true, ConfigScope.PROJECT)

        assertTrue(NetworkPolicy.forProject(root).isNoEgressEnabled())
    }

    private fun config(vararg overrides: Pair<String, String>) =
        ConfigService(ConfigRepository(), runConfigOverrides = mapOf(*overrides))

    private fun urlProvider(noEgress: Boolean, requests: AtomicInteger, redirectTo: String? = null): UrlContextProvider {
        val policy = testNetworkPolicy(noEgress, resolveAll = ::resolveExample)
        return UrlContextProvider(
            networkPolicyFor = { policy },
            urlPolicy = UrlPolicy(resolveAll = ::resolveExample),
            httpEngine = MockEngine { request ->
                requests.incrementAndGet()
                if (redirectTo != null && request.url.encodedPath == "/page") {
                    respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, redirectTo))
                } else {
                    respond("page body")
                }
            }
        )
    }

    private fun resolveExample(host: String): Array<InetAddress> =
        arrayOf(InetAddress.getByName(if (host == "public.example") "203.0.113.7" else "10.0.0.5"))

    private fun fetch(provider: UrlContextProvider, url: String): ContextItem =
        runBlocking { provider.getContextItems(url, ContextProviderExtras()).single() }

    private inline fun withServer(
        body: String,
        contentType: String = "application/json",
        block: (base: String, hits: AtomicInteger) -> Unit
    ) {
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            hits.incrementAndGet()
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", contentType)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}", hits)
        } finally {
            server.stop(0)
        }
    }
}
