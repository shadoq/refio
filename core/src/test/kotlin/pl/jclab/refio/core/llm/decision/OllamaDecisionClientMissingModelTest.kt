package pl.jclab.refio.core.llm.decision

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A decision model named in the settings that Ollama does not have used to fail with an ERROR and a
 * stack trace on every judge call. It must be reported once and then skipped without a request,
 * while other failures keep reaching the server each time.
 */
class OllamaDecisionClientMissingModelTest {

    private val questions = mapOf("missing" to YesNoQuestion("Is a deliverable missing?"))

    // The set of missing models lives for the whole process, so every test uses its own endpoint.
    private val endpoint = "http://decision-${UUID.randomUUID()}.test:11434"

    private fun client(status: HttpStatusCode, body: String, calls: AtomicInteger) = OllamaDecisionClient(
        endpoint = endpoint,
        keepAliveSeconds = null,
        networkPolicy = null,
        httpClient = HttpClient(MockEngine { _ ->
            calls.incrementAndGet()
            respond(body, status)
        })
    )

    @Test
    fun `a missing model is reported once and the second call sends no request`() = runTest {
        val calls = AtomicInteger()
        val client = client(HttpStatusCode.NotFound, """{"error":"model 'absent:4b' not found"}""", calls)

        val first = assertFailsWith<DecisionModelMissingException> {
            client.askYesNo("absent:4b", "state", questions, taskId = null, source = "test")
        }
        val second = assertFailsWith<DecisionModelMissingException> {
            client.askYesNo("absent:4b", "state", questions, taskId = null, source = "test")
        }

        assertTrue(first.firstReport)
        assertFalse(second.firstReport)
        assertEquals(1, calls.get(), "the second call must not reach Ollama")
        assertTrue(first.message!!.contains("ollama pull absent:4b"))
        assertTrue(first.message!!.contains("default_model.decision"))
    }

    @Test
    fun `a server error stays an ordinary failure and is retried on the next call`() = runTest {
        val calls = AtomicInteger()
        val client = client(HttpStatusCode.InternalServerError, """{"error":"boom"}""", calls)

        repeat(2) {
            val e = assertFailsWith<DecisionCallException> {
                client.askYesNo("present:4b", "state", questions, taskId = null, source = "test")
            }
            assertFalse(e is DecisionModelMissingException)
            assertEquals(500, e.httpStatus)
        }
        assertEquals(2, calls.get())
    }

    @Test
    fun `a 404 without a model-not-found error is not taken for a missing model`() {
        assertFalse(OllamaDecisionClient.isModelNotFound(404, "404 page not found"))
        assertTrue(OllamaDecisionClient.isModelNotFound(404, """{"error":"model 'tev1:4b' not found"}"""))
        assertFalse(OllamaDecisionClient.isModelNotFound(500, """{"error":"model 'tev1:4b' not found"}"""))
    }
}
