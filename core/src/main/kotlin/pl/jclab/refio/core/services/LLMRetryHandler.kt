package pl.jclab.refio.core.services

import kotlinx.coroutines.delay
import pl.jclab.refio.core.api.StreamCallback
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private val logger = dualLogger("LLMRetryHandler")

/**
 * Handles LLM API calls with retry logic and exponential backoff.
 *
 * Retries on transient errors:
 * - Rate limits (429)
 * - Timeouts
 * - 502/503 errors
 * - Overloaded messages
 *
 * Does NOT retry on:
 * - CancellationException (user cancelled)
 * - Authentication errors
 * - Invalid requests
 */
class LLMRetryHandler(
    private val llmClient: LLMClient,
    /** Milliseconds on a clock that only moves forward; measures how long a server has been failing. */
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    // Track retry statistics (thread-safe)
    private val totalRetries = AtomicInteger(0)
    private val totalFailures = AtomicInteger(0)

    /**
     * Call LLM with automatic retry on transient errors.
     *
     * @param provider LLM provider name
     * @param model Model name
     * @param messages Conversation messages
     * @param systemPrompt Optional system prompt
     * @param taskId Task ID for tracking
     * @param source Source identifier for logging
     * @param maxRetries Maximum attempts in total (not retries on top of a first call); values
     *   below 1 mean "call once, never retry" and still make that one call
     * @param baseDelayMs Base delay for exponential backoff (ms)
     * @param responseFormat Optional response format (e.g., JSON mode)
     * @param stream Whether to stream response
     * @param onChunk Optional streaming callback
     * @param retryBudgetMs When above 0, replaces [maxRetries] and [baseDelayMs]: retries go on with
     *   pauses of 2, 4, 8, 16 and then 30 seconds (or what the server asked for in a rate-limit answer)
     *   for as long as the server has been failing for less than this many milliseconds
     * @return LLM response
     */
    suspend fun callWithRetry(
        provider: String,
        model: String,
        messages: List<LLMMessage>,
        systemPrompt: String? = null,
        taskId: String,
        source: String,
        maxRetries: Int = 3,
        baseDelayMs: Long = 1000,
        temperature: Double = 0.7,
        responseFormat: Map<String, Any>? = null,
        thinking: Boolean = false,
        reasoningEffort: String? = null,
        noEgressEnabled: Boolean = false,
        stream: Boolean = false,
        onChunk: StreamCallback? = null,
        kwargs: Map<String, Any> = emptyMap(),
        retryBudgetMs: Long? = null,
    ): LLMResponse {
        var lastException: Exception? = null

        // Track whether any chunk has already been pushed to the live consumer. A streamed
        // call that partially streamed before failing must NOT be retried: consumers append
        // deltas with no reset semantics, so a second full stream would be concatenated onto
        // the partial first one (duplicated/garbled output to the UI).
        val streamedToUi = AtomicBoolean(false)
        val guardedOnChunk: StreamCallback? = onChunk?.let { delegate ->
            { chunk ->
                streamedToUi.set(true)
                delegate(chunk)
            }
        }

        val call: suspend () -> LLMResponse = {
            llmClient.complete(
                provider = provider,
                model = model,
                messages = messages,
                systemPrompt = systemPrompt,
                taskId = taskId,
                source = source,
                temperature = temperature,
                responseFormat = responseFormat,
                thinking = thinking,
                reasoningEffort = reasoningEffort,
                noEgressEnabled = noEgressEnabled,
                stream = stream,
                onChunk = guardedOnChunk,
                kwargs = kwargs
            )
        }

        if (retryBudgetMs != null && retryBudgetMs > 0) {
            return callWithinBudget(call, retryBudgetMs, stream, streamedToUi)
        }

        // "No retries" still owes the caller one call. Guarding here keeps a configured
        // limits.max_retries=0 from short-circuiting into a synthetic failure that never
        // reached the provider.
        val maxAttempts = maxRetries.coerceAtLeast(1)

        repeat(maxAttempts) { attempt ->
            try {
                return call()
            } catch (e: Exception) {
                lastException = e

                giveUpUnlessRetryable(e, stream, streamedToUi)

                if (attempt < maxAttempts - 1) {
                    val delayMs = baseDelayMs * (1 shl attempt)  // Exponential: 1s, 2s, 4s
                    totalRetries.incrementAndGet()

                    logger.warn {
                        "[RETRY] Attempt ${attempt + 1}/$maxAttempts failed: ${e.message}. " +
                        "Retrying in ${delayMs}ms..."
                    }

                    delay(delayMs)
                } else {
                    totalFailures.incrementAndGet()
                    logger.error(e) { "[RETRY] All $maxAttempts attempts failed" }
                }
            }
        }

        throw lastException ?: RuntimeException("LLM call failed after $maxAttempts attempts")
    }

    /**
     * Retries for as long as the server has been failing for less than [budgetMs], so a model
     * server that restarts or reloads a model during a long task costs a pause instead of the
     * round. The clock starts at the first failure, not at the first call: a long answer cut off
     * at the end still gets the whole window. Failed attempts count too, so a server that hangs
     * until each call times out is given up on after a few attempts, not after dozens.
     */
    private suspend fun callWithinBudget(
        call: suspend () -> LLMResponse,
        budgetMs: Long,
        stream: Boolean,
        streamedToUi: AtomicBoolean,
    ): LLMResponse {
        var firstFailureAt: Long? = null
        var retries = 0
        while (true) {
            try {
                return call()
            } catch (e: Exception) {
                giveUpUnlessRetryable(e, stream, streamedToUi)

                val now = nowMs()
                val failingForMs = now - (firstFailureAt ?: now.also { firstFailureAt = it })
                val pauseMs = (e as? RefioError.LLMRateLimit)?.retryAfterMs?.takeIf { it > 0 }
                    ?: BUDGET_PAUSES_MS.getOrElse(retries) { BUDGET_PAUSES_MS.last() }
                if (failingForMs + pauseMs > budgetMs) {
                    totalFailures.incrementAndGet()
                    logger.error(e) {
                        "[RETRY] Giving up after ${retries + 1} attempts: the server has been failing for " +
                            "${failingForMs / 1000}s and the next try would be past the ${budgetMs / 1000}s limit"
                    }
                    throw e
                }

                retries++
                totalRetries.incrementAndGet()
                logger.warn {
                    "[RETRY] Attempt $retries failed: ${e.message}. Retrying in ${pauseMs}ms " +
                        "(failing for ${failingForMs}ms of ${budgetMs}ms)"
                }
                pauseUnlessStopped(pauseMs)
            }
        }
    }

    /**
     * Waits in short slices so that Stop, which may only raise the shared cancel flag instead of
     * cancelling this coroutine, does not have to sit out a pause of up to half a minute.
     */
    private suspend fun pauseUnlessStopped(pauseMs: Long) {
        var leftMs = pauseMs
        while (leftMs > 0) {
            if (GlobalMetrics.isCancelled()) {
                throw CancellationException(CANCELLED_MESSAGE)
            }
            val sliceMs = minOf(leftMs, STOP_CHECK_MS)
            delay(sliceMs)
            leftMs -= sliceMs
        }
        if (GlobalMetrics.isCancelled()) {
            throw CancellationException(CANCELLED_MESSAGE)
        }
    }

    /** Throws [e] when another attempt cannot help. */
    private fun giveUpUnlessRetryable(e: Exception, stream: Boolean, streamedToUi: AtomicBoolean) {
        if (!shouldRetryException(e)) {
            logger.error(e) { "[RETRY] Non-retryable error, giving up: ${e.message}" }
            totalFailures.incrementAndGet()
            throw e
        }

        if (stream && streamedToUi.get()) {
            logger.error(e) {
                "[RETRY] Streamed call already emitted chunks to the UI; not retrying " +
                "to avoid duplicated output: ${e.message}"
            }
            totalFailures.incrementAndGet()
            throw e
        }
    }

    /**
     * Determine if an exception should trigger a retry.
     *
     * Uses typed RefioError subclasses first, then falls back to message matching
     * only for non-RefioError exceptions (e.g. raw Ktor/IO exceptions).
     *
     * @param e Exception to check
     * @return True if exception is retryable
     */
    private fun shouldRetryException(e: Exception): Boolean {
        // Never retry cancellation
        if (e is CancellationException) return false

        // Never retry authentication errors
        if (e is RefioError.LLMAuthentication) return false
        if (e is RefioError.ProviderNotConfigured) return false

        // The server had started on the answer: another attempt would be a second generation.
        if (e is RefioError.LLMGenerationFailed) return false

        // A tool-template parse failure is a 500, and a plain 500 is retryable - but this one is
        // deterministic for the same request, so every attempt reproduces it. Three retries with
        // backoff buy nothing and delay the turn's own fallback onto the text contract, which is
        // what actually recovers the call.
        if (pl.jclab.refio.core.errors.NativeToolTemplateError.matches(e)) return false

        if (pl.jclab.refio.core.errors.TransientErrorClassifier.isGeminiOverloaded(e)) return false

        // Always retry rate limits and timeouts (typed)
        if (e is RefioError.LLMRateLimit) return true
        // Except a local model server: it is up and was busy with this very request for the whole
        // timeout, so sending it again costs another full timeout for the same outcome.
        if (e is RefioError.LLMTimeout) return e.provider.lowercase() !in LOCAL_PROVIDERS

        // Connection failures carry the original cause only in `cause`: their message is a
        // user-facing hint ("Is Ollama running?") that matches none of the transient patterns.
        // Decide on the type, never on that rendered text.
        if (e is RefioError.LLMConnectionFailed) return isTransientConnectionFailure(e)

        // For generic LLM errors, check the underlying cause
        if (e is RefioError.LLMError) {
            return shouldRetryByMessage(e)
        }

        // For non-RefioError exceptions (raw IO/network), check message
        return shouldRetryByMessage(e)
    }

    /**
     * A failure to reach the LLM server is transient by default: the server is restarting, a
     * local model server has not finished binding its port, or the connect attempt timed out
     * while a large model loads. All of those succeed on the next attempt.
     *
     * The exception is a host name that does not resolve. That is a wrong endpoint in the
     * configuration, not a passing outage - every attempt would fail identically, so it fails
     * fast and shows the user the real problem instead of stalling for the whole backoff.
     */
    private fun isTransientConnectionFailure(e: RefioError.LLMConnectionFailed): Boolean {
        val causes = generateSequence(e.originalCause) { it.cause }
        return causes.none { it is UnresolvedAddressException }
    }

    /**
     * Fallback: check exception message for retryable patterns.
     * Used for non-typed exceptions (Ktor, IO, etc).
     */
    private fun shouldRetryByMessage(e: Exception): Boolean {
        val message = e.message?.lowercase() ?: return false
        return when {
            message.contains("rate limit") || message.contains("too many requests") -> true
            message.contains("timeout") || message.contains("timed out") -> true
            message.contains("service unavailable") || message.contains("bad gateway") -> true
            message.contains("overloaded") || message.contains("server is busy") -> true
            message.contains("connection refused") || message.contains("connection reset") -> true
            // Streaming NDJSON cut off mid-flight (Ollama remote, flaky proxy, server restart).
            // The server closed the channel before sending the final done=true chunk — transient,
            // safe to retry from scratch since no tool side-effects ran on this turn yet.
            message.contains("stream ended before") -> true
            message.contains("unexpected end of stream") -> true
            // Bare upstream status codes the text patterns above miss: a plain "HTTP 500" (empty
            // body), Anthropic's 529 overloaded, or a Cloudflare edge error ("error code: 520").
            // These are server-side and transient, so a bounded backoff-retry is correct instead of
            // aborting the whole turn. Without this a single 500/520 hiccup killed a long session.
            pl.jclab.refio.core.errors.TransientErrorClassifier.hasTransientHttpStatus(message) -> true
            else -> false
        }
    }

    /**
     * Get retry statistics.
     */
    fun getStats(): RetryStats = RetryStats(
        totalRetries = totalRetries.get(),
        totalFailures = totalFailures.get()
    )

    /**
     * Reset statistics.
     */
    fun resetStats() {
        totalRetries.set(0)
        totalFailures.set(0)
        logger.info { "[RETRY] Statistics reset" }
    }
}

/**
 * Retry statistics.
 */
data class RetryStats(
    val totalRetries: Int,
    val totalFailures: Int
)

/** Pauses between attempts in time-limited mode; the last one repeats. */
private val BUDGET_PAUSES_MS = listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L)

/** Providers that run the model on the user's own machine. */
internal val LOCAL_PROVIDERS = setOf("ollama", "lmstudio", "infergenic")

/** How often a pause looks at the Stop flag. */
private const val STOP_CHECK_MS = 1_000L

private const val CANCELLED_MESSAGE = "Operation cancelled by user"
