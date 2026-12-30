package pl.jclab.refio.core.llm.adapters

import com.google.gson.JsonObject
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.errors.LLMErrorMapper
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.LLMContentPart
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.llm.LLMUsage
import pl.jclab.refio.core.llm.ModelCapability
import pl.jclab.refio.core.llm.ModelConfig
import pl.jclab.refio.core.llm.ModelDefinitions
import pl.jclab.refio.core.llm.ModelWindow
import pl.jclab.refio.core.llm.ReasoningEffort
import pl.jclab.refio.core.llm.toModelConfig
import pl.jclab.refio.core.llm.StreamChunk
import pl.jclab.refio.core.llm.ToolsNotSupportedException
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.OllamaRequestGate
import pl.jclab.refio.core.services.PromptTokenEstimator
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import pl.jclab.refio.core.tools.base.ToolSchema
import pl.jclab.refio.core.utils.GsonInstance.gson
import java.io.File
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Adapter for the Infergenic daemon (`infergenicd`), a local model server.
 *
 * Text is generated through `/v1/responses`, which reports the model's thinking apart from the
 * answer ([ResponsesRequest], [ResponsesDecoder]). `/v1/chat/completions`, with the shared handling
 * of [OpenAICompatibleAdapter], serves a daemon that lacks that route and the setting
 * [ConfigKeys.PROVIDER_INFERGENIC_API]. On both routes:
 * - the daemon refuses every request field it does not know with a 400, so the body is cut down to
 *   the fields it accepts (no `request_id`, no `stop`, no penalty other than 0, no image parts);
 * - the context window the user set goes with every request as `context_tokens` (Ollama's
 *   `num_ctx`) and wins over the daemon's own setting; with none set the daemon decides;
 * - the model list and the daemon's own window come from its native `/api/v1` routes, which need
 *   the `X-Infergenic-Client` header;
 * - failures carry a code (`context_exceeded`, `does_not_fit`, `queue_full`, ...) that is mapped to
 *   a specific error, also when it arrives as the last event of a stream;
 * - requests to one daemon go one at a time, through the same per-address gate as Ollama.
 *
 * Refio never starts or stops the daemon. When nothing answers, the error says how to start it.
 */
class InfergenicAdapter(
    model: String = "infergenic",
    configService: ConfigService? = null,
    taskId: String? = null,
    subtaskId: String? = null,
    source: String? = null,
    httpClientOverride: HttpClient? = null,
    private val endpointOverride: String? = null,
    private val env: (String) -> String? = System::getenv,
    private val homeDir: String? = System.getProperty("user.home"),
) : OpenAICompatibleAdapter(
    model = model,
    providerName = PROVIDER,
    configService = configService,
    taskId = taskId,
    subtaskId = subtaskId,
    source = source,
    httpClientOverride = httpClientOverride,
) {

    companion object {
        const val PROVIDER = "infergenic"
        const val DEFAULT_ENDPOINT = "http://127.0.0.1:8737"
        const val CLIENT_HEADER = "X-Infergenic-Client"
        private const val CLIENT_NAME = "refio"
        private const val COMPATIBLE_PATH = "/v1"
        private const val NATIVE_PATH = "/api/v1"
        private const val ADDRESS_FILE = "daemon.addr"
        private const val CONVERSATION_TASK = "conversation"
        private const val RESPONSES_PATH = "/responses"
        private const val CHAT_COMPLETIONS_API = "chat_completions"
        private const val EFFORT_NONE = "none"

        /** The context window in tokens: a setting of the daemon and a field of a chat request. */
        private const val CONTEXT_FIELD = "context_tokens"

        /** Top-level fields of `/v1/chat/completions` this adapter may send; the daemon refuses any other. */
        private val ACCEPTED_FIELDS = setOf(
            "model", "messages", "temperature", "top_p", "max_tokens", "stream", "stream_options",
            "tools", "tool_choice", "response_format", "reasoning_effort", CONTEXT_FIELD,
        )

        /** Accepted only when exactly 0. */
        private val PENALTY_FIELDS = setOf("frequency_penalty", "presence_penalty")

        /** Daemons without `/v1/responses`; each new model list asks them again. */
        private val withoutResponses: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** What the model list said about tool calls, per daemon address and model. */
        private val toolSupport = ConcurrentHashMap<String, Boolean>()

        private fun toolKey(endpoint: String, model: String) = "$endpoint|$model"

        /** Daemons too old for `context_tokens` in a request; each new model list asks them again. */
        private val contextRefused: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /**
         * The window every chat request asks the daemon for: the size the user set, lowered by an
         * explicit [ConfigKeys.MAX_CONTEXT_SIZE]. Null when none is set or when the daemon is too
         * old to take it from a request; its own window then counts.
         */
        fun requestedContextSize(configService: ConfigService, taskId: String?): Int? {
            configService.get(ConfigKeys.PROVIDER_INFERGENIC_CONTEXT_SIZE.key, taskId = taskId)?.toIntOrNull()
                ?: return null
            if (endpoint(configService, taskId) in contextRefused) return null
            return ModelWindow.resolveProvider(PROVIDER, configService, taskId)
        }

        /** Test-only: ask every daemon for the user's window again. */
        fun forgetContextRefusals() {
            contextRefused.clear()
        }

        /** Test-only: ask every daemon for `/v1/responses` again. */
        fun forgetMissingResponses() {
            withoutResponses.clear()
        }

        /**
         * The daemon's address, without `/v1`, as Infergenic's own clients find it: the configured
         * value, else `INFERGENIC_ADDR`, else the `daemon.addr` file the running daemon writes into
         * its root (`INFERGENIC_ROOT`, default `~/.infergenic`), else `http://127.0.0.1:8737`.
         * A wildcard address (`0.0.0.0`, `::`) is reached on `127.0.0.1`, the host the daemon accepts.
         */
        fun resolveEndpoint(
            configured: String?,
            env: (String) -> String? = System::getenv,
            homeDir: String? = System.getProperty("user.home"),
        ): String {
            val raw = configured?.takeIf { it.isNotBlank() }
                ?: env("INFERGENIC_ADDR")?.takeIf { it.isNotBlank() }
                ?: announcedAddress(env, homeDir)
                ?: return DEFAULT_ENDPOINT
            return normalize(raw)
        }

        /**
         * Whether Infergenic is in use here, so the model list should ask its daemon: an address is
         * configured ([configured] or `INFERGENIC_ADDR`), the daemon has run on this machine (its
         * `daemon.addr` file exists), or one of [modelSettings] names an Infergenic model. Otherwise
         * a probe of the default address only costs its timeout and a connection error.
         */
        fun isInUse(
            configured: String?,
            modelSettings: List<String?>,
            env: (String) -> String? = System::getenv,
            homeDir: String? = System.getProperty("user.home"),
        ): Boolean =
            !configured.isNullOrBlank() ||
                !env("INFERGENIC_ADDR").isNullOrBlank() ||
                announcedAddress(env, homeDir) != null ||
                modelSettings.any { it?.lowercase()?.contains(PROVIDER) == true }

        /** [isInUse] for [configService]'s settings: the endpoint and every model slot. */
        fun isInUse(configService: ConfigService?): Boolean {
            val modelKeys = listOf(
                ConfigKeys.UI_SELECTED_MODEL, ConfigKeys.DEFAULT_MODEL_CHAT, ConfigKeys.DEFAULT_MODEL_PLAN,
                ConfigKeys.DEFAULT_MODEL_AGENT, ConfigKeys.WEAK_MODEL, ConfigKeys.STRONG_MODEL,
                ConfigKeys.DECISION_MODEL, ConfigKeys.EMBEDDING_MODEL,
            )
            val models = modelKeys.map { key -> runCatching { configService?.getTyped(key) }.getOrNull() }
            val configured = runCatching { configService?.getTyped(ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT) }.getOrNull()
            return isInUse(configured, models)
        }

        /** The daemon address for [configService]'s settings and this process's environment. */
        fun endpoint(configService: ConfigService?, taskId: String? = null): String =
            resolveEndpoint(configService?.getTyped(ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT, taskId))

        /** Base URL of the OpenAI-compatible routes of the daemon at [endpoint]. */
        fun compatibleBaseUrl(endpoint: String): String = endpoint + COMPATIBLE_PATH

        /**
         * Whether [model] at [endpoint] can be given tools, as the last model list said
         * (`tool_template` or a known `tool_format`); null when the list never named it.
         */
        fun cachedToolSupport(endpoint: String, model: String): Boolean? = toolSupport[toolKey(endpoint, model)]

        /** Test-only: forget what the model lists said. */
        fun forgetToolSupport() {
            toolSupport.clear()
        }

        /**
         * A readable reason for an error body of the daemon's `/v1/embeddings`, or null when there is
         * nothing to add to its own message.
         */
        fun explainEmbeddingError(rawBody: String): String? {
            val code = runCatching {
                (gson.fromJson(rawBody, Map::class.java)?.get("error") as? Map<*, *>)?.get("code")?.toString()
            }.getOrNull()
            return when (code) {
                "wrong_task" -> "Infergenic: this model is not an embedding model (it is a conversation or image " +
                    "model). Choose an embedding model, for example infergenic/nomic-embed-text:latest."
                else -> null
            }
        }

        private fun announcedAddress(env: (String) -> String?, homeDir: String?): String? {
            val root = env("INFERGENIC_ROOT")?.takeIf { it.isNotBlank() }
                ?: homeDir?.let { File(it, ".infergenic").path }
                ?: return null
            val file = File(root, ADDRESS_FILE)
            if (!file.isFile) return null
            return runCatching { file.readText().trim() }.getOrNull()?.takeIf { it.isNotBlank() }
        }

        private fun normalize(raw: String): String {
            var url = raw.trim().trimEnd('/')
            if (!url.contains("://")) url = "http://$url"
            url = url.removeSuffix(COMPATIBLE_PATH).trimEnd('/')
            val host = runCatching { URI(url).host }.getOrNull()
            return if (host == "0.0.0.0" || host == "[::]") url.replaceFirst(host, "127.0.0.1") else url
        }
    }

    /** The daemon address this adapter talks to. */
    fun endpoint(): String = endpointOverride?.let { resolveEndpoint(it, env, homeDir) }
        ?: resolveEndpoint(configService?.getTyped(ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT, taskId), env, homeDir)

    override fun resolveBaseUrl(): String = compatibleBaseUrl(endpoint())

    override fun resolveApiKey(): String? =
        configService?.getTyped(ConfigKeys.PROVIDER_INFERGENIC_API_KEY, taskId)?.takeIf { it.isNotBlank() }

    /**
     * One request at a time per daemon, as for Ollama: the native engine computes one job per model
     * and a surplus request would only wait in the daemon's queue against Refio's timeout.
     */
    override suspend fun <T> withProviderRateLimit(endpoint: String, block: suspend () -> T): T {
        val daemon = endpoint()
        return OllamaRequestGate.withPermit(daemon) { explainUnreachable(daemon) { block() } }
    }

    override fun buildRequestBody(
        requestMessages: List<Map<String, Any>>,
        effectiveMaxTokens: Int,
        temperature: Double,
        streaming: Boolean,
        kwargs: Map<String, Any>,
        requestId: String,
    ): Map<String, Any> {
        val full = super.buildRequestBody(
            requestMessages = textOnly(requestMessages, requestId),
            effectiveMaxTokens = effectiveMaxTokens,
            temperature = temperature,
            streaming = streaming,
            kwargs = kwargs,
            requestId = requestId,
        )
        val body = LinkedHashMap<String, Any>()
        configService?.let { requestedContextSize(it, taskId) }?.let { body[CONTEXT_FIELD] = it }
        val dropped = mutableListOf<String>()
        full.forEach { (key, value) ->
            when {
                key in PENALTY_FIELDS -> if ((value as? Number)?.toDouble() == 0.0) body[key] = value else dropped += key
                key in ACCEPTED_FIELDS -> body[key] = value
                key != "request_id" -> dropped += key
            }
        }
        (body["max_tokens"] as? Number)?.let { if (it.toInt() <= 0) body.remove("max_tokens") }
        if (body.containsKey("tools") && body.remove("response_format") != null) {
            dropped += "response_format (sent with tools)"
        }
        reasoningEffort(kwargs)?.let { effort ->
            if (effort != EFFORT_NONE && body.containsKey("response_format")) {
                dropped += "reasoning_effort (sent with response_format)"
            } else {
                body["reasoning_effort"] = effort
            }
        }
        if (dropped.isNotEmpty()) {
            logger.info { "[$providerTag][$requestId] Not sent, Infergenic does not accept: ${dropped.joinToString(", ")}" }
        }
        return body
    }

    /** Legacy route: `reasoning_content` is thinking, also in an answer that has nothing else. */
    override val reasoningIsThinking: Boolean = true

    override suspend fun chat(
        messages: List<LLMMessage>,
        systemMessages: List<String>,
        maxTokens: Int?,
        temperature: Double,
        streaming: Boolean,
        onStreamChunk: ((StreamChunk) -> Unit)?,
        kwargs: Map<String, Any>,
    ): LLMResponse {
        val daemon = endpoint()
        val legacy = daemon in withoutResponses ||
            configService?.getTyped(ConfigKeys.PROVIDER_INFERGENIC_API, taskId) == CHAT_COMPLETIONS_API
        if (!legacy) {
            try {
                val body = responsesBody(messages, systemMessages, maxTokens, temperature, streaming, kwargs)
                return withoutRefusedContext(body, gson.toJson(body)) { sent, json ->
                    respond(sent, json, onStreamChunk.takeIf { streaming })
                }
            } catch (_: ResponsesRouteMissing) {
                // Nothing was generated: the daemon does not have the route at all.
                withoutResponses += daemon
                logger.warn { "[$providerTag] $daemon has no $COMPATIBLE_PATH$RESPONSES_PATH; using Chat Completions. Update Infergenic." }
            }
        }
        return super.chat(messages, systemMessages, maxTokens, temperature, streaming, onStreamChunk, kwargs)
    }

    /** The body of `/v1/responses`. Only fields named here are ever sent; the daemon refuses any other. */
    private fun responsesBody(
        messages: List<LLMMessage>,
        systemMessages: List<String>,
        maxTokens: Int?,
        temperature: Double,
        streaming: Boolean,
        kwargs: Map<String, Any>,
    ): Map<String, Any> {
        val images = messages.sumOf { message -> message.parts.count { it is LLMContentPart.Image } }
        if (images > 0) logger.warn { "[$providerTag] Removed $images image part(s): Infergenic takes text only" }

        @Suppress("UNCHECKED_CAST")
        val tools = (kwargs["native_tools"] as? List<ToolSchema>).orEmpty()
        val effort = reasoningEffort(kwargs)
        val format = try {
            kwargs["response_format"]?.let(ResponsesRequest::textFormat)
        } catch (e: IllegalArgumentException) {
            throw RefioError.LLMError(providerName, model, e)
        }
        // The daemon runs one or the other. Leaving one out here would break what the caller asked for.
        if (format != null && (tools.isNotEmpty() || effort != null && effort != EFFORT_NONE)) {
            val other = if (tools.isNotEmpty()) "tools" else "reasoning '$effort'"
            throw RefioError.LLMError(
                providerName, model,
                IllegalStateException("Infergenic cannot bind the answer to a format and use $other in one request"),
            )
        }
        return buildMap {
            put("model", model)
            put("input", ResponsesRequest.input(systemMessages, messages))
            put("store", false)
            put("stream", streaming)
            effectiveMaxTokens(maxTokens).takeIf { it > 0 }?.let { put("max_output_tokens", it) }
            put("temperature", temperature)
            (kwargs["top_p"] as? Number)?.let { put("top_p", it) }
            effort?.let { put("reasoning", mapOf("effort" to it)) }
            format?.let { put("text", mapOf("format" to it)) }
            if (tools.isNotEmpty()) {
                put("tools", ResponsesRequest.tools(tools))
                put("tool_choice", ResponsesRequest.toolChoice(kwargs["tool_choice"] ?: "auto"))
            }
            configService?.let { requestedContextSize(it, taskId) }?.let { put(CONTEXT_FIELD, it) }
        }
    }

    /** Sends one request to `/v1/responses` and reads the answer, live when [onStreamChunk] is given. */
    private suspend fun respond(
        requestBody: Map<String, Any>,
        requestJson: String,
        onStreamChunk: ((StreamChunk) -> Unit)?,
    ): LLMResponse {
        val endpoint = resolveBaseUrl() + RESPONSES_PATH
        val apiKey = resolveApiKey()
        val startTime = System.currentTimeMillis()
        var httpStatus: Int? = null
        fun latencyMs() = (System.currentTimeMillis() - startTime).toInt()
        try {
            // The shape only: prompts, tool arguments and thinking stay out of the log file.
            logger.info {
                "[$providerTag] Request start: endpoint=$endpoint, stream=${onStreamChunk != null}, " +
                    "items=${(requestBody["input"] as List<*>).size}, fields=${requestBody.keys}, chars=${requestJson.length}"
            }
            val decoder = ResponsesDecoder(
                onText = { onStreamChunk?.invoke(StreamChunk(delta = it)) },
                onThinking = { onStreamChunk?.invoke(StreamChunk(delta = "", thinking = it)) },
                onToolCall = { onStreamChunk?.invoke(StreamChunk(delta = "", toolCallDelta = it)) },
            )
            val answer = withProviderRateLimit(endpoint) {
                client.preparePost(endpoint) {
                    apiKey?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                    setBody(TextContent(requestJson, ContentType.Application.Json))
                }.execute { response ->
                    val status = response.status.value.also { httpStatus = it }
                    when {
                        status !in 200..299 -> throw refusal(status, response.body<String>(), requestBody)
                        response.contentType()?.match(ContentType.Text.EventStream) == true -> decodeStream(response, decoder)
                        else -> decoder.response(ResponsesDecoder.parseObject(response.body<String>()))
                    }
                }
            }
            val usage = answer.usage ?: estimatedUsage(requestJson, answer)
            onStreamChunk?.invoke(StreamChunk(delta = "", finishReason = answer.finishReason, usage = usage))
            logger.info {
                "[$providerTag] Response received: finish=${answer.finishReason}, calls=${answer.calls.size}, " +
                    "thinking=${answer.thinkingSources}, durationMs=${latencyMs()}"
            }
            logger.apiResponse(
                provider = provider,
                model = model,
                endpoint = endpoint,
                requestJson = requestJson,
                responseJson = gson.toJson(
                    mapOf(
                        "content" to answer.text,
                        "finish_reason" to answer.finishReason,
                        "tool_calls" to answer.calls.map { mapOf("call_id" to it.id, "name" to it.name) },
                    )
                ),
                httpStatus = httpStatus ?: 200,
                inputTokens = usage.inputTokens,
                outputTokens = usage.outputTokens,
                costUsd = estimateCost(usage),
                latencyMs = latencyMs(),
                taskId = taskId,
                subtaskId = subtaskId,
                source = source,
            )
            return LLMResponse(
                content = answer.text,
                usage = usage,
                model = model,
                provider = provider,
                cost = estimateCost(usage),
                finishReason = answer.finishReason,
                thinking = answer.thinking,
                nativeToolCalls = answer.calls.takeIf { "tools" in requestBody },
                thinkingIsDisplayOnly = true,
            )
        } catch (e: ResponsesRouteMissing) {
            throw e
        } catch (e: ToolsNotSupportedException) {
            throw e
        } catch (e: Exception) {
            val error = if (e is CancellationException) e else responsesError(e)
            logger.apiError(
                provider = provider,
                model = model,
                endpoint = endpoint,
                requestJson = requestJson,
                httpStatus = httpStatus,
                error = error,
                latencyMs = latencyMs(),
                taskId = taskId,
                subtaskId = subtaskId,
                source = source,
            )
            throw error
        }
    }

    private suspend fun decodeStream(response: HttpResponse, decoder: ResponsesDecoder): DecodedResponse {
        var answer: DecodedResponse? = null
        readServerSentEvents(response.body()) { name, data ->
            // The Stop flag is looked at between events, as on the other streaming routes.
            answer = if (GlobalMetrics.isCancelled()) decoder.cancelled() else decoder.event(name, data)
            answer == null
        }
        return answer ?: throw RefioError.LLMGenerationFailed(
            providerName, model, "the connection closed before the answer was complete",
        )
    }

    /** The daemon answered `/v1/responses` with "no such route". */
    private class ResponsesRouteMissing : Exception()

    /** The error for an answer other than 2xx, given before anything was generated unless it is a 5xx. */
    private fun refusal(status: Int, rawBody: String, requestBody: Map<String, Any>): Exception {
        if (isMissingRoute(status, rawBody)) return ResponsesRouteMissing()
        if ("tools" in requestBody && isToolsNotSupportedError(status, rawBody)) {
            return ToolsNotSupportedException("$providerTag API error (HTTP $status): ${parseProviderError(rawBody).message}")
        }
        val error = runCatching { gson.fromJson(rawBody, Map::class.java)?.get("error") as? Map<*, *> }.getOrNull()
        val effort = (requestBody["reasoning"] as? Map<*, *>)?.get("effort")
        if (effort != null && error?.get("param") == "reasoning.effort") {
            return RefioError.LLMError(
                providerName, model,
                IllegalStateException(
                    "this Infergenic server does not support the reasoning level '$effort' for this model. Choose " +
                        "another level or update Infergenic. Infergenic says: ${error["message"]}"
                ),
            )
        }
        val mapped = mapHttpError(status, rawBody)
        return if (status >= 500) notReplayable(mapped) else mapped
    }

    /**
     * Whether the route itself is unknown. A model that is missing is a 404 too, and an unclear 404
     * (a proxy's page) proves nothing, so only an empty body or the daemon's own wording counts.
     */
    private fun isMissingRoute(status: Int, rawBody: String): Boolean {
        if (status != 404 && status != 405) return false
        if (rawBody.isBlank()) return true
        val error = parseProviderError(rawBody)
        return error.code != "model_not_found" && error.message.orEmpty().contains("no such route", ignoreCase = true)
    }

    private fun responsesError(e: Exception): RefioError = when (e) {
        is RefioError -> e
        is ResponsesFailedException ->
            notReplayable(mapHttpError(0, gson.toJson(mapOf("error" to mapOf("code" to e.code, "message" to e.detail)))))
        is ResponsesProtocolException ->
            RefioError.LLMGenerationFailed(providerName, model, "Infergenic sent an invalid answer: ${e.message}", e)
        else -> if (generateSequence<Throwable>(e) { it.cause }.any { it is HttpRequestTimeoutException || it is SocketTimeoutException }) {
            val timeoutMs = configService?.getTyped(ConfigKeys.API_CALL_TIMEOUT, taskId)?.times(1000L) ?: 0L
            RefioError.LLMTimeout(providerName, model, timeoutMs, e)
        } else {
            RefioError.LLMGenerationFailed(providerName, model, "the connection to Infergenic broke: ${e.message}", e)
        }
    }

    /** A failure of a job that may have run: kept when its type says what to do, else never sent again. */
    private fun notReplayable(error: RefioError): RefioError = when (error) {
        is RefioError.LLMError ->
            RefioError.LLMGenerationFailed(providerName, model, error.originalCause?.message ?: "unknown error", error.originalCause)
        is RefioError.LLMRateLimit ->
            RefioError.LLMGenerationFailed(providerName, model, error.originalCause?.message ?: "the daemon is busy", error)
        else -> error
    }

    private fun estimatedUsage(requestJson: String, answer: DecodedResponse): LLMUsage {
        val input = PromptTokenEstimator.estimateTokensForChars(requestJson.length)
        val output = PromptTokenEstimator.estimateBase(answer.text + answer.thinking.orEmpty())
        return LLMUsage(inputTokens = input, outputTokens = output, totalTokens = input + output)
    }

    override suspend fun executeStandard(
        baseUrl: String,
        apiKey: String?,
        requestBody: Map<String, Any>,
        requestJson: String,
        startTime: Long,
        logPrefix: String,
    ): LLMResponse = withoutRefusedContext(requestBody, requestJson) { body, json ->
        super.executeStandard(baseUrl, apiKey, body, json, startTime, logPrefix)
    }

    override suspend fun executeStreaming(
        baseUrl: String,
        apiKey: String?,
        requestBody: Map<String, Any>,
        requestJson: String,
        startTime: Long,
        onStreamChunk: (StreamChunk) -> Unit,
        logPrefix: String,
    ): LLMResponse = withoutRefusedContext(requestBody, requestJson) { body, json ->
        super.executeStreaming(baseUrl, apiKey, body, json, startTime, onStreamChunk, logPrefix)
    }

    /**
     * Sends a request, and once more without `context_tokens` when the daemon is too old to know
     * the field. It refuses the request before any work, so nothing was answered or streamed yet.
     */
    private suspend fun withoutRefusedContext(
        requestBody: Map<String, Any>,
        requestJson: String,
        send: suspend (Map<String, Any>, String) -> LLMResponse,
    ): LLMResponse = try {
        send(requestBody, requestJson)
    } catch (e: RefioError.LLMError) {
        if (e.originalCause !is ContextFieldUnknown || CONTEXT_FIELD !in requestBody) throw e
        val daemon = endpoint()
        contextRefused += daemon
        logger.warn {
            "[$providerTag] $daemon is too old to take the context window from a request, so its own setting " +
                "decides. Update Infergenic, or set it there: infergenic config set $CONTEXT_FIELD=${requestBody[CONTEXT_FIELD]}"
        }
        val body = requestBody - CONTEXT_FIELD
        send(body, gson.toJson(body))
    }

    /** The daemon does not know the field `context_tokens` of a request. */
    private class ContextFieldUnknown(message: String) : IllegalStateException(message)

    private fun refusesContextField(rawBody: String): Boolean = runCatching {
        val error = gson.fromJson(rawBody, Map::class.java)?.get("error") as? Map<*, *>
        error?.get("param") == CONTEXT_FIELD && error["message"].toString().contains("not supported")
    }.getOrDefault(false)

    /**
     * The requested reasoning level, or `none` when reasoning was switched off explicitly. Without
     * either the field is left out and the model thinks as its chat template says. A level is never
     * lowered here: a daemon that lacks it says so. `xhigh` is the strongest one Infergenic has.
     */
    private fun reasoningEffort(kwargs: Map<String, Any>): String? {
        val requested = kwargs["thinking"]
        if ((requested as? String)?.trim()?.lowercase() in setOf("off", EFFORT_NONE)) return EFFORT_NONE
        val level = ReasoningEffort.fromThinkingKwarg(requested)
        if (level.isOn) return if (level == ReasoningEffort.MAX) "xhigh" else level.toEffortString()
        val explicit = configService?.get(ConfigKeys.GENERAL_REASONING_EFFORT.key, taskId = taskId)
            ?.let(ReasoningEffort::parse)
        return if (explicit == ReasoningEffort.OFF) EFFORT_NONE else null
    }

    /** Removes image parts, which the daemon refuses. The user is told by `ConversationImages.visionNotice`. */
    private fun textOnly(messages: List<Map<String, Any>>, requestId: String): List<Map<String, Any>> {
        var removed = 0
        val result = messages.map { message ->
            val parts = message["content"] as? List<*> ?: return@map message
            val texts = parts.mapNotNull { part ->
                val map = part as? Map<*, *>
                if (map?.get("type") == "text") map["text"] as? String else null
            }
            removed += parts.size - texts.size
            val content: Any = when (texts.size) {
                0 -> ""
                1 -> texts.single()
                else -> texts.map { mapOf("type" to "text", "text" to it) }
            }
            message + ("content" to content)
        }
        if (removed > 0) {
            logger.warn { "[$providerTag][$requestId] Removed $removed image part(s): Infergenic takes text only" }
        }
        return result
    }

    override fun mapHttpError(httpStatus: Int, rawBody: String): RefioError {
        val parsed = parseProviderError(rawBody)
        val message = parsed.message ?: rawBody
        if (refusesContextField(rawBody)) {
            return RefioError.LLMError(providerName, model, ContextFieldUnknown(message))
        }
        return when (parsed.code) {
            "context_exceeded" -> RefioError.LLMContextOverflow(providerName, model, IllegalStateException(message))
            "does_not_fit" -> RefioError.LLMError(
                providerName, model,
                IllegalStateException(
                    "the model does not fit in memory. Free another model in Infergenic or raise its memory " +
                        "budget there. Infergenic says: $message"
                ),
            )
            "queue_full" -> RefioError.LLMRateLimit(providerName, null, IllegalStateException(message))
            "model_not_found" -> RefioError.LLMModelNotFound(providerName, model, IllegalStateException(message))
            "model_load_failed", "engine_unavailable" -> RefioError.LLMError(
                providerName, model, IllegalStateException("Infergenic could not run the model: $message"),
            )
            else -> super.mapHttpError(httpStatus, rawBody)
        }
    }

    override fun isToolsNotSupportedError(httpStatus: Int, body: String): Boolean =
        super.isToolsNotSupportedError(httpStatus, body) || parseProviderError(body).code == "tools_unsupported"

    /** A failure the daemon reports mid-stream comes as the last event, with no `[DONE]` after it. */
    override fun onStreamRawChunk(chunk: JsonObject) {
        if (chunk.get("error") !is JsonObject) return
        throw mapHttpError(0, chunk.toString())
    }

    /**
     * Conversation models from the native list, each with the daemon's context window and whether
     * its chat template takes tools. A daemon without the native list (an older version) is read
     * through `/v1/models`, with the configured fallback window and no tool information.
     */
    override suspend fun listModels(): List<ModelConfig> = withContext(Dispatchers.IO) {
        val daemon = endpoint()
        contextRefused -= daemon
        withoutResponses -= daemon
        try {
            val native = explainUnreachable(daemon) { fetchNative(daemon, "/models") }
                ?.let { gson.fromJson(it, List::class.java) }
            if (native == null) {
                logger.warn { "[$providerTag] $daemon has no native model list; reading /v1/models" }
                return@withContext compatibleModels(daemon)
            }
            val window = explainUnreachable(daemon) { daemonContextTokens(daemon) } ?: fallbackContextSize()
            native.mapNotNull { item ->
                val info = item as? Map<*, *> ?: return@mapNotNull null
                val name = info["name"] as? String ?: return@mapNotNull null
                if (info["task"] != CONVERSATION_TASK) return@mapNotNull null
                val tools = info["tool_template"] == true || (info["tool_format"] as? String) != null
                toolSupport[toolKey(daemon, name)] = tools
                modelConfig(name, window, tools)
            }
        } catch (e: RefioError) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(e) { "[$providerTag] Failed to list models at $daemon: ${e.message}" }
            throw LLMErrorMapper.listModelsFailure(provider, e)
        }
    }

    private fun modelConfig(name: String, window: Int, tools: Boolean): ModelConfig {
        val capabilities = buildList {
            add(ModelCapability.CHAT_COMPLETION)
            if (tools) add(ModelCapability.TOOL_USE)
        }
        return ModelDefinitions.syntheticDefinitionFor(PROVIDER, name, window)
            .copy(capabilities = capabilities, supportsFunctionCalling = tools)
            .toModelConfig()
    }

    private fun fallbackContextSize(): Int =
        configService?.getTyped(ConfigKeys.PROVIDER_INFERGENIC_CONTEXT_SIZE, taskId)
            ?: ConfigKeys.PROVIDER_INFERGENIC_CONTEXT_SIZE.default

    /** The body of a native GET, or null when the route is missing or fails (an older daemon). */
    private suspend fun fetchNative(daemon: String, path: String): String? {
        val response: HttpResponse = client.get("$daemon$NATIVE_PATH$path") {
            header(CLIENT_HEADER, CLIENT_NAME)
            resolveApiKey()?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        }
        val status = response.status.value
        val body = response.body<String>()
        if (status == 401 || status == 403) throw mapHttpError(status, body)
        if (status !in 200..299) {
            logger.warn { "[$providerTag] GET $NATIVE_PATH$path answered $status" }
            return null
        }
        return body
    }

    /** The daemon's `context_tokens` setting, the context of a load no request asked another for. */
    private suspend fun daemonContextTokens(daemon: String): Int? {
        val body = fetchNative(daemon, "/config") ?: return null
        val settings = runCatching { gson.fromJson(body, Map::class.java)?.get("settings") as? List<*> }.getOrNull()
        val value = settings.orEmpty()
            .mapNotNull { it as? Map<*, *> }
            .firstOrNull { it["key"] == CONTEXT_FIELD }
            ?.get("value")
        val tokens = when (value) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            else -> null
        }
        return tokens?.takeIf { it > 0 }
    }

    private suspend fun compatibleModels(daemon: String): List<ModelConfig> {
        val response = explainUnreachable(daemon) {
            client.get("${compatibleBaseUrl(daemon)}$MODELS_ENDPOINT") {
                resolveApiKey()?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            }
        }
        val body = response.body<String>()
        if (response.status.value !in 200..299) throw mapHttpError(response.status.value, body)
        val window = fallbackContextSize()
        val data = (gson.fromJson(body, Map::class.java)?.get("data") as? List<*>).orEmpty()
        return data.mapNotNull { item ->
            val id = (item as? Map<*, *>)?.get("id") as? String ?: return@mapNotNull null
            ModelDefinitions.syntheticDefinitionFor(PROVIDER, id, window).toModelConfig()
        }
    }

    /** Turns "nothing listens at the daemon's address" into the message that says how to start it. */
    private suspend fun <T> explainUnreachable(daemon: String, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: RefioError) {
        throw e
    } catch (e: HttpRequestTimeoutException) {
        throw e
    } catch (e: Exception) {
        val mapped = LLMErrorMapper.fromThrowable(provider, model, 0L, e, daemon)
        throw if (mapped is RefioError.LLMConnectionFailed) mapped else e
    }
}
