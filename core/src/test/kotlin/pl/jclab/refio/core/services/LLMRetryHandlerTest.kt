package pl.jclab.refio.core.services

import io.ktor.client.network.sockets.ConnectTimeoutException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.StreamCallback
import pl.jclab.refio.core.api.StreamChunk
import pl.jclab.refio.core.errors.LLMErrorMapper
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.llm.LLMUsage
import java.net.ConnectException
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LLMRetryHandlerTest {

    private lateinit var llmClient: LLMClient
    private lateinit var retryHandler: LLMRetryHandler

    private val testMessages = listOf(LLMMessage(role = "user", content = "Hello"))

    private fun successResponse() = LLMResponse(
        content = "response",
        usage = LLMUsage(inputTokens = 10, outputTokens = 5, totalTokens = 15),
        model = "test-model",
        provider = "test",
        cost = 0.001
    )

    @BeforeEach
    fun setup() {
        llmClient = mockk()
        retryHandler = LLMRetryHandler(llmClient)
    }

    @Nested
    inner class SuccessfulCalls {

        @Test
        fun `should return response on first success`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns successResponse()

            val response = retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test"
            )

            assertEquals("response", response.content)
            coVerify(exactly = 1) { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        }
    }

    @Nested
    inner class RetryableErrors {

        @Test
        fun `should retry on rate limit error`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("rate limit exceeded") andThen successResponse()

            val response = retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1  // minimize delay in tests
            )

            assertEquals("response", response.content)
            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry on 429 error`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("HTTP 429 Too Many Requests") andThen successResponse()

            val response = retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals("response", response.content)
        }

        @Test
        fun `should retry on timeout`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Connection timed out") andThen successResponse()

            val response = retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals("response", response.content)
        }

        @Test
        fun `should retry on 502 bad gateway`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("502 bad gateway") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry on 503 service unavailable`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("503 service unavailable") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry on overloaded error`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Server is overloaded") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry on connection refused`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Connection refused") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry when Ollama stream ends before done=true`() = runTest {
            // OllamaAdapter throws this when the NDJSON channel closes without a final done chunk
            // (remote Ollama restart, idle proxy timeout, mid-generation network drop).
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Ollama stream ended before done=true final chunk (contentBytes=512, thinkingBytes=0, durationMs=29051)") andThen successResponse()

            val response = retryHandler.callWithRetry(
                provider = "ollama",
                model = "qwen3.5:122b",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals("response", response.content)
            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry on unexpected end of stream`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Unexpected end of stream") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry on bare HTTP 500 with empty body`() = runTest {
            // Anthropic returns a 500 with an empty body — the message has no "server error" prose,
            // only the status code, so the text patterns miss it. It is still transient.
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("LLM error from anthropic/claude-sonnet-4-6: Anthropic API error (HTTP 500): ") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "anthropic",
                model = "claude-sonnet-4-6",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry on Cloudflare 520 edge error`() = runTest {
            // Cloudflare fronts the Anthropic API and returns "error code: 520" on an origin hiccup.
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Anthropic API error (HTTP 520): error code: 520") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "anthropic",
                model = "claude-sonnet-4-6",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should retry on 529 overloaded status`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Anthropic API error (HTTP 529): ") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "anthropic",
                model = "claude-sonnet-4-6",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `does not retry a non-transient 4xx status`() = runTest {
            // A 400/404 is a client error a retry cannot fix — the status-code matcher must not
            // widen retryability to every HTTP code, only the transient upstream set.
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Anthropic API error (HTTP 400): invalid request")

            assertFailsWith<RuntimeException> {
                retryHandler.callWithRetry(
                    provider = "anthropic",
                    model = "claude-sonnet-4-6",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    baseDelayMs = 1
                )
            }

            assertEquals(0, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `does not retry a tool-call template parse 500, the turn falls back to the text contract instead`() = runTest {
            // Deterministic for the same request: retrying only burns the backoff before the
            // turn's own native-to-text fallback, which is what recovers the call.
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                LLMErrorMapper.fromHttpStatus(
                    "ollama", "muse-glimmer", 500,
                    """Ollama API error (HTTP 500): {"error":"parse Glimmer call to tasks: malformed ATEM parameter"}""",
                )

            assertFailsWith<RefioError.LLMError> {
                retryHandler.callWithRetry(
                    provider = "ollama",
                    model = "muse-glimmer",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    baseDelayMs = 1
                )
            }

            assertEquals(0, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `a Gemini model Google reports as overloaded fails at once instead of retrying for minutes`() = runTest {
            // Google's "high demand" 503 lasted ~13 minutes in a live IDE session; retrying through
            // the whole retry window only kept the user waiting for a turn that failed anyway.
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                LLMErrorMapper.fromHttpStatus(
                    "gemini", "gemini-3.8-flash", 503,
                    """Gemini streaming error (HTTP 503): {"error":{"code":503,"message":"This model is currently experiencing high demand. Spikes in demand are usually temporary. Please try again later.","status":"UNAVAILABLE"}}""",
                )

            assertFailsWith<RefioError.LLMError> {
                retryHandler.callWithRetry(
                    provider = "gemini",
                    model = "gemini-3.8-flash",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    retryBudgetMs = 600_000,
                )
            }

            coVerify(exactly = 1) { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        }

        @Test
        fun `a 503 from another provider is still retried`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                LLMErrorMapper.fromHttpStatus("ollama", "qwen3.5:9b", 503, "Ollama API error (HTTP 503): service unavailable") andThen
                successResponse()

            val response = retryHandler.callWithRetry(
                provider = "ollama",
                model = "qwen3.5:9b",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1,
            )

            assertEquals("response", response.content)
        }
    }

    @Nested
    inner class ConnectionFailures {

        @Test
        fun `retries a local server that refused the connection while starting up`() = runTest {
            // LLMConnectionFailed renders a user-facing hint ("Is Ollama running?") that contains
            // none of the transient text patterns, so message matching alone never retried it —
            // the original cause lives only in `cause`. A refused connection to a local server that
            // is still binding its port is the textbook transient failure and must be retried.
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RefioError.LLMConnectionFailed(
                    provider = "ollama",
                    endpoint = "http://localhost:11434",
                    originalCause = ConnectException("Connection refused")
                ) andThen successResponse()

            val response = retryHandler.callWithRetry(
                provider = "ollama",
                model = "qwen3.5:9b",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals("response", response.content)
            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `does not resend a request a local model server sat on for the whole timeout`() = runTest {
            // Ollama answered nothing for 520 s; the identical request then sat another 520 s and
            // the turn failed anyway. A local server is up and busy with this exact request, so
            // the same request gets the same outcome.
            val timeout = RefioError.LLMTimeout("ollama", "qwen4:latest", 520_000)
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                timeout andThen successResponse()

            assertFailsWith<RefioError.LLMTimeout> {
                retryHandler.callWithRetry(
                    provider = "ollama",
                    model = "qwen4:latest",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    retryBudgetMs = 300_000
                )
            }
            coVerify(exactly = 1) { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        }

        @Test
        fun `still retries a timeout from a cloud provider`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RefioError.LLMTimeout("openai", "gpt-5", 120_000) andThen successResponse()

            val response = retryHandler.callWithRetry(
                provider = "openai",
                model = "gpt-5",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals("response", response.content)
        }

        @Test
        fun `retries a connect timeout raised while a large local model loads`() = runTest {
            // The error mapper classifies a connect timeout as LLMConnectionFailed BEFORE the
            // timeout branch, so this never reached the unconditional LLMTimeout retry. A cold
            // start of a big model is the most common local failure and is worth another attempt.
            val mapped = LLMErrorMapper.fromThrowable(
                provider = "ollama",
                model = "qwen3.5:122b",
                timeoutMs = 60_000,
                throwable = ConnectTimeoutException("Connect timeout has expired [connect_timeout=30000 ms]"),
                endpoint = "http://localhost:11434"
            )
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                mapped andThen successResponse()

            val response = retryHandler.callWithRetry(
                provider = "ollama",
                model = "qwen3.5:122b",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertEquals("response", response.content)
            assertEquals(1, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `does not retry when the endpoint host name cannot be resolved`() = runTest {
            // An unresolvable host is a wrong endpoint in the configuration, not a passing outage:
            // every attempt fails identically, so retrying only delays a clear error message.
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RefioError.LLMConnectionFailed(
                    provider = "openai",
                    endpoint = "https://api.opemai.com",
                    originalCause = UnresolvedAddressException()
                )

            assertFailsWith<RefioError.LLMConnectionFailed> {
                retryHandler.callWithRetry(
                    provider = "openai",
                    model = "gpt-4o-mini",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    baseDelayMs = 1
                )
            }

            assertEquals(0, retryHandler.getStats().totalRetries)
        }
    }

    @Nested
    inner class StreamingRetryGuard {

        @Test
        fun `does not retry a streamed call once chunks were emitted to the UI`() = runTest {
            // A partial first stream already pushed deltas to the consumer; retrying would replay
            // the whole response and the UI would show duplicated/garbled output.
            val received = StringBuilder()
            coEvery {
                llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            } answers {
                val cb = args.firstOrNull { it is Function1<*, *> } as? StreamCallback
                cb?.invoke(StreamChunk(delta = "partial ", accumulated = "partial ", isComplete = false))
                throw RuntimeException("connection reset")
            }

            assertFailsWith<RuntimeException> {
                retryHandler.callWithRetry(
                    provider = "ollama",
                    model = "test-model",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    baseDelayMs = 1,
                    stream = true,
                    onChunk = { chunk -> received.append(chunk.delta) }
                )
            }

            // Streamed exactly once: no replay concatenated onto the partial output.
            assertEquals("partial ", received.toString())
            coVerify(exactly = 1) {
                llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            }
        }

        @Test
        fun `still retries a streamed call that failed before emitting any chunk`() = runTest {
            // Nothing reached the UI yet (stream ended before the first token), so a clean retry
            // from scratch is safe and must still happen.
            coEvery {
                llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            } throws RuntimeException("Ollama stream ended before done=true") andThen successResponse()

            val response = retryHandler.callWithRetry(
                provider = "ollama",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1,
                stream = true,
                onChunk = { }
            )

            assertEquals("response", response.content)
            assertEquals(1, retryHandler.getStats().totalRetries)
        }
    }

    @Nested
    inner class NonRetryableErrors {

        @Test
        fun `should not retry CancellationException`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                CancellationException("User cancelled")

            assertFailsWith<CancellationException> {
                retryHandler.callWithRetry(
                    provider = "test",
                    model = "test-model",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    baseDelayMs = 1
                )
            }

            assertEquals(0, retryHandler.getStats().totalRetries)
            assertEquals(1, retryHandler.getStats().totalFailures)
        }

        @Test
        fun `should not retry authentication error`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Invalid API key")

            assertFailsWith<RuntimeException> {
                retryHandler.callWithRetry(
                    provider = "test",
                    model = "test-model",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    baseDelayMs = 1
                )
            }

            assertEquals(0, retryHandler.getStats().totalRetries)
            assertEquals(1, retryHandler.getStats().totalFailures)
        }

        @Test
        fun `should not retry unknown errors`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("Some unknown error")

            assertFailsWith<RuntimeException> {
                retryHandler.callWithRetry(
                    provider = "test",
                    model = "test-model",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    baseDelayMs = 1
                )
            }

            assertEquals(0, retryHandler.getStats().totalRetries)
        }
    }

    @Nested
    inner class MaxRetriesAndStats {

        @Test
        fun `should throw after max retries exhausted`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("rate limit exceeded")

            assertFailsWith<RuntimeException> {
                retryHandler.callWithRetry(
                    provider = "test",
                    model = "test-model",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    maxRetries = 3,
                    baseDelayMs = 1
                )
            }

            // 2 retries (first call + 2 retries = 3 total attempts, but only 2 are "retries")
            assertEquals(2, retryHandler.getStats().totalRetries)
            assertEquals(1, retryHandler.getStats().totalFailures)
        }

        @Test
        fun `maxRetries=0 means one attempt and no retry, not zero attempts`() = runTest {
            // A user setting limits.max_retries=0 wants "call once, do not retry" — not "never call
            // the model at all". The old loop ran zero iterations and threw a synthetic error
            // without ever reaching the provider.
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("rate limit exceeded")

            val error = assertFailsWith<RuntimeException> {
                retryHandler.callWithRetry(
                    provider = "test",
                    model = "test-model",
                    messages = testMessages,
                    taskId = "task-1",
                    source = "test",
                    maxRetries = 0,
                    baseDelayMs = 1
                )
            }

            assertEquals("rate limit exceeded", error.message, "the provider error must surface, not a synthetic one")
            coVerify(exactly = 1) { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
            assertEquals(0, retryHandler.getStats().totalRetries)
        }

        @Test
        fun `should reset stats`() = runTest {
            coEvery { llmClient.complete(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
                RuntimeException("rate limit") andThen successResponse()

            retryHandler.callWithRetry(
                provider = "test",
                model = "test-model",
                messages = testMessages,
                taskId = "task-1",
                source = "test",
                baseDelayMs = 1
            )

            assertTrue(retryHandler.getStats().totalRetries > 0)

            retryHandler.resetStats()
            assertEquals(0, retryHandler.getStats().totalRetries)
            assertEquals(0, retryHandler.getStats().totalFailures)
        }
    }
}
