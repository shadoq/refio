package pl.jclab.refio.core.llm.adapters

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.errors.LLMErrorMapper
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.BaseLLMAdapter
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.llm.LLMUsage
import pl.jclab.refio.core.llm.ModelDefinitions
import pl.jclab.refio.core.llm.ReasoningEffort
import pl.jclab.refio.core.llm.ModelConfig
import pl.jclab.refio.core.llm.NativeToolCall
import pl.jclab.refio.core.llm.NativeToolCallDelta
import pl.jclab.refio.core.llm.StreamChunk
import pl.jclab.refio.core.llm.ToolSchemaSanitizer
import pl.jclab.refio.core.llm.ToolsNotSupportedException
import pl.jclab.refio.core.llm.toModelConfig
import pl.jclab.refio.core.llm.ReasoningLevels
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.security.SecureLogger
import pl.jclab.refio.core.tools.base.ToolSchema
import pl.jclab.refio.core.utils.GsonInstance.gson
import java.util.*

/**
 * Adapter for Google Gemini models (generateContent API).
 */
class GeminiAdapter(
    model: String = "gemini-2.5-flash",
    private val configService: pl.jclab.refio.core.services.ConfigService? = null,
    private val taskId: String? = null,
    private val subtaskId: String? = null,
    private val source: String? = null,
    private val baseUrlOverride: String? = null,
    private val httpClientOverride: HttpClient? = null
) : BaseLLMAdapter(model, "gemini") {

    private val logger = dualLogger("GeminiAdapter")

    companion object {
        private const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val GENERATE_PATH = "/models/%s:generateContent"
        private const val STREAM_PATH = "/models/%s:streamGenerateContent?alt=sse"
        private const val MODELS_PATH = "/models"

        /** Models before Gemini 3, which know only a thinking token budget. */
        private val BUDGET_MODEL = Regex("^gemini-[12]\\b")
    }

    private val timeoutMs: Long
        get() = configService?.getTyped(ConfigKeys.API_CALL_TIMEOUT, taskId)?.toLong()?.times(1000L)
            ?: ConfigKeys.API_CALL_TIMEOUT.default.toLong() * 1000L

    private val baseUrl: String
        get() = baseUrlOverride ?: DEFAULT_BASE_URL

    private val ownsHttpClient = httpClientOverride == null

    private val client = httpClientOverride ?: run {
        val socketTimeoutMs = configService?.getTyped(ConfigKeys.API_CALL_TIMEOUT, taskId)?.toLong()?.times(1000L)
            ?: ConfigKeys.API_CALL_TIMEOUT.default.toLong() * 1000L
        LLMKtorClientFactory.create(socketTimeoutMs, logger)
    }

    override suspend fun chat(
        messages: List<LLMMessage>,
        systemMessages: List<String>,
        maxTokens: Int?,
        temperature: Double,
        streaming: Boolean,
        onStreamChunk: ((StreamChunk) -> Unit)?,
        kwargs: Map<String, Any>
    ): LLMResponse {
        val apiKey = configService?.get(
            key = ConfigKeys.PROVIDER_GEMINI_API_KEY.key,
            scope = pl.jclab.refio.core.db.ConfigScope.APP
        )
            ?: System.getProperty("GEMINI_API_KEY")
            ?: System.getenv("GEMINI_API_KEY")
            ?: throw LLMErrorMapper.missingConfig(provider, "api_key")

        logger.info { "[GEMINI] Sending ${if (streaming) "streaming" else "standard"} chat request: model=$model, messages=${messages.size}, systemMessages=${systemMessages.size}" }

        val requestBody = buildRequestBody(messages, systemMessages, maxTokens, temperature, kwargs)
        val requestJson = gson.toJson(requestBody)
        val requestId = UUID.randomUUID().toString()
        val logPrefix = "[GEMINI][$requestId]"
        logger.debug { "$logPrefix Request: ${SecureLogger.redactAndTruncate(requestJson)}" }

        val startTime = System.currentTimeMillis()
        return try {
            if (streaming && onStreamChunk != null) {
                executeStreaming(apiKey, requestBody, requestJson, startTime, onStreamChunk, logPrefix)
            } else {
                executeStandard(apiKey, requestBody, requestJson, startTime, logPrefix)
            }
        } catch (e: CancellationException) {
            // Stream aborted by a guardrail (see core/llm/streaming/) - must propagate
            // so the caller can see StreamAbortedException instead of RefioError.LLMError.
            throw e
        } catch (e: ToolsNotSupportedException) {
            throw e
        } catch (e: Exception) {
            throw LLMErrorMapper.fromThrowable(provider, model, timeoutMs, e)
        }
    }

    private fun buildRequestBody(
        messages: List<LLMMessage>,
        systemMessages: List<String>,
        maxTokens: Int?,
        temperature: Double,
        kwargs: Map<String, Any>
    ): Map<String, Any> {
        // Filter out any system messages from conversation messages (they should be in systemMessages parameter)
        val nonSystemMessages = messages.filter { it.role != "system" }

        // Combine all system messages from systemMessages parameter
        val combinedSystem = systemMessages
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
            .takeIf { it.isNotBlank() }

        val contents = nonSystemMessages.map { msg ->
            // Gemini only allows "user"/"model". Tool results (role="tool" from LLMMessageMapper)
            // map to "model" so they stay attributed to the assistant turn — same as the previous
            // behavior where the mapper produced role="assistant" directly.
            val role = when (msg.role.lowercase()) {
                "assistant", "model", "tool" -> "model"
                else -> "user"
            }
            mapOf(
                "role" to role,
                "parts" to toGeminiParts(msg)
            )
        }.ifEmpty {
            // Gemini requires at least one content; fallback to placeholder if only system prompt provided
            listOf(
                mapOf(
                    "role" to "user",
                    "parts" to listOf(mapOf("text" to ""))
                )
            )
        }

        val generationConfig = mutableMapOf<String, Any>()

        val maxOutputLimit = configService?.getTyped(ConfigKeys.MAX_OUTPUT_SIZE, taskId)
            ?: ConfigKeys.MAX_OUTPUT_SIZE.default
        // An explicit caller request (e.g. advance_code_editing) is honored up to the MODEL's hard
        // limit; the configured MAX_OUTPUT_SIZE is only the default when no value is passed, and the
        // safety ceiling when the model's real limit is unknown.
        val requestedMax = if (maxTokens != null && maxTokens > 0) maxTokens else maxOutputLimit
        val modelLimit = pl.jclab.refio.core.llm.ModelDefinitions
            .getDefinition("gemini", model)
            ?.maxOutputTokens
        val effectiveMax = when {
            modelLimit != null && modelLimit > 0 -> {
                if (requestedMax > modelLimit) {
                    logger.warn {
                        "[GEMINI] Requested maxOutputTokens=$requestedMax exceeds model limit ($modelLimit) for $model - clamping to safe value"
                    }
                }
                minOf(requestedMax, modelLimit)
            }
            else -> minOf(requestedMax, maxOutputLimit)
        }
        generationConfig["maxOutputTokens"] = effectiveMax
        generationConfig["temperature"] = temperature

        // An explicit effort level scales the thinking budget (values stay within the Gemini 2.5
        // family's documented caps); OFF pins the budget to 0; a bare "on" (Boolean true, no
        // magnitude) leaves Gemini's own dynamic-thinking default in place.
        val thinkingRaw = kwargs["thinking"]
        val explicitEffort = ReasoningEffort.fromEffortString(thinkingRaw as? String)
        val thinkingOn = thinkingRaw == true || (thinkingRaw is String && thinkingRaw.isNotBlank())
        val definition = ModelDefinitions.getDefinition("gemini", model)
        when {
            // Gemini 3 and later take a level name; the older ones reject it and take a token budget.
            definition?.reasoningLevels != null || (definition == null && !BUDGET_MODEL.containsMatchIn(model)) -> {
                // bare on: keep the model's own default
                if (explicitEffort != null || !thinkingOn) {
                    val level = ReasoningLevels.resolve(explicitEffort ?: ReasoningEffort.OFF, definition?.reasoningLevels)
                    generationConfig["thinkingConfig"] = mapOf("thinkingLevel" to level.uppercase())
                }
            }
            explicitEffort != null -> {
                val budget = when (explicitEffort) {
                    ReasoningEffort.HIGH, ReasoningEffort.XHIGH, ReasoningEffort.MAX -> 24576
                    ReasoningEffort.MEDIUM -> 8192
                    else -> 2048
                }
                generationConfig["thinkingConfig"] = mapOf("thinkingBudget" to budget)
            }
            thinkingOn -> { /* bare on: keep Gemini's dynamic default (no thinkingConfig) */ }
            definition?.reasoningMandatory == true -> generationConfig["thinkingConfig"] = mapOf("thinkingBudget" to 2048)
            else -> generationConfig["thinkingConfig"] = mapOf("thinkingBudget" to 0)
        }

        // Optional extras
        (kwargs["top_p"] as? Number)?.let { generationConfig["topP"] = it }
        (kwargs["top_k"] as? Number)?.let { generationConfig["topK"] = it }

        val body = mutableMapOf<String, Any>(
            "model" to model,
            "contents" to contents
        )

        combinedSystem?.let {
            body["system_instruction"] = mapOf(
                "parts" to listOf(mapOf("text" to it))
            )
        }

        if (generationConfig.isNotEmpty()) {
            body["generationConfig"] = generationConfig
        }

        @Suppress("UNCHECKED_CAST")
        val nativeTools = kwargs["native_tools"] as? List<ToolSchema>
        if (!nativeTools.isNullOrEmpty()) {
            body["tools"] = listOf(
                mapOf(
                    "functionDeclarations" to nativeTools.map { rawTool ->
                        val tool = ToolSchemaSanitizer.forGemini(rawTool)
                        mapOf(
                            "name" to tool.name,
                            "description" to tool.description,
                            "parameters" to tool.parametersJsonSchema,
                        )
                    }
                )
            )
            logger.info { "[GEMINI][NATIVE_TOOLS] Sending ${nativeTools.size} tool schemas" }
        }

        return body
    }

    /**
     * Gemini rejects top-level `oneOf/allOf/anyOf` and JSON-Schema meta keys like `$schema`
     * on function parameter schemas. Strip them conservatively and log a warning so the
     * authors can encode constraints in field descriptions.
     */
    private fun sanitizeSchemaForGemini(toolName: String, schema: Map<String, Any>): Map<String, Any> {
        @Suppress("UNCHECKED_CAST")
        return sanitizeGeminiNode(schema, toolName) as Map<String, Any>
    }

    private fun sanitizeGeminiNode(node: Any?, toolName: String): Any? {
        val forbidden = setOf("oneOf", "allOf", "anyOf", "\$schema", "additionalProperties", "default")
        return when (node) {
            is Map<*, *> -> {
                val result = LinkedHashMap<String, Any?>()
                for ((k, v) in node) {
                    val key = k as? String ?: continue
                    if (key in forbidden) continue
                    val sanitizedValue = if (key == "type" && v is List<*>) {
                        val firstString = v.firstOrNull { it is String && it != "null" } as? String
                            ?: (v.firstOrNull { it is String } as? String)
                            ?: "string"
                        logger.warn {
                            "[GEMINI][NATIVE_TOOLS] Tool '$toolName' has type=$v (array) — coercing to '$firstString'. Gemini accepts only single types."
                        }
                        firstString
                    } else {
                        sanitizeGeminiNode(v, toolName)
                    }
                    result[key] = sanitizedValue
                }
                result
            }
            is List<*> -> node.map { sanitizeGeminiNode(it, toolName) }
            else -> node
        }
    }

    private suspend fun executeStandard(
        apiKey: String,
        requestBody: Map<String, Any>,
        requestJson: String,
        startTime: Long,
        logPrefix: String
    ): LLMResponse {
        var httpStatus: Int? = null
        // Set once the error answer has been written to the API log, so the catch-all below does not log it again.
        var httpErrorLogged = false
        val url = "$baseUrl${GENERATE_PATH.format(model)}"
        try {
            logger.info { "$logPrefix Request start: endpoint=$url, body=${SecureLogger.redactAndTruncate(requestJson)}" }
            val httpResponse = client.post(url) {
                contentType(ContentType.Application.Json)
                header("x-goog-api-key", apiKey)
                setBody(requestBody)
            }
            httpStatus = httpResponse.status.value

            val responseJson = httpResponse.body<String>()
            logger.debug { "$logPrefix Response: ${SecureLogger.redactAndTruncate(responseJson)}" }
            logger.info {
                "$logPrefix Response received: status=$httpStatus, durationMs=${System.currentTimeMillis() - startTime}, " +
                    "bodySize=${responseJson.length}"
            }

            if (httpStatus !in 200..299) {
                val latencyMs = (System.currentTimeMillis() - startTime).toInt()
                val errorMessage = "Gemini API error (HTTP $httpStatus): $responseJson"
                logger.apiError(
                    provider = provider,
                    model = model,
                    endpoint = url,
                    requestJson = requestJson,
                    httpStatus = httpStatus,
                    error = Exception(errorMessage),
                    latencyMs = latencyMs,
                    taskId = taskId,
                    subtaskId = subtaskId,
                    source = source
                )
                httpErrorLogged = true
                if ((requestBody["tools"] as? List<*>)?.isNotEmpty() == true &&
                    isToolsNotSupportedError(httpStatus, errorMessage)
                ) {
                    throw ToolsNotSupportedException(errorMessage)
                }
                throw LLMErrorMapper.fromHttpStatus(provider, model, httpStatus, errorMessage)
            }

            @Suppress("UNCHECKED_CAST")
            val rawResponse: Map<String, Any?> = gson.fromJson(responseJson, Map::class.java) as? Map<String, Any?>
                ?: throw RefioError.MalformedResponse(provider, model, "Expected JSON object in Gemini response", responseJson)

            if (rawResponse["candidates"] !is List<*>) {
                throw RefioError.MalformedResponse(
                    provider = provider,
                    model = model,
                    reason = "Missing or non-list 'candidates' in Gemini response",
                    bodyPreview = gson.toJson(rawResponse)
                )
            }
            val usage = extractUsage(rawResponse)
            val cost = estimateCost(usage)
            val content = extractContent(rawResponse)
            val toolsWereRequested = (requestBody["tools"] as? List<*>)?.isNotEmpty() == true
            val parts = extractParts(rawResponse)
            val nativeToolCalls: List<NativeToolCall>? = if (toolsWereRequested) {
                parseNativeGeminiToolCalls(parts).also { calls ->
                    logger.info { "$logPrefix [NATIVE_TOOLS_RESPONSE] calls=${calls.size}" }
                }
            } else null
            val normalizedToolCallsJson = if (nativeToolCalls == null && content.isBlank()) {
                ToolCallContentNormalizer.fromGeminiParts(parts)
            } else {
                null
            }
            val finalContent = normalizedToolCallsJson ?: content
            if (normalizedToolCallsJson != null) {
                logger.info { "$logPrefix [TOOL_CALLS_NORMALIZED] Converted Gemini functionCall parts to canonical JSON content" }
            }
            val finishReason = extractFinishReason(rawResponse)

            val latencyMs = (System.currentTimeMillis() - startTime).toInt()
            logger.apiResponse(
                provider = provider,
                model = model,
                endpoint = url,
                requestJson = requestJson,
                responseJson = responseJson,
                httpStatus = httpStatus,
                inputTokens = usage.inputTokens,
                outputTokens = usage.outputTokens,
                costUsd = cost,
                latencyMs = latencyMs,
                taskId = taskId,
                subtaskId = subtaskId,
                source = source
            )

            return LLMResponse(
                content = finalContent,
                usage = usage,
                model = model,
                provider = provider,
                cost = cost,
                finishReason = finishReason,
                rawResponse = rawResponse,
                nativeToolCalls = nativeToolCalls
            )
        } catch (e: ToolsNotSupportedException) {
            throw e
        } catch (e: Exception) {
            if (!httpErrorLogged) {
                val latencyMs = (System.currentTimeMillis() - startTime).toInt()
                logger.apiError(
                    provider = provider,
                    model = model,
                    endpoint = url,
                    requestJson = requestJson,
                    httpStatus = httpStatus,
                    error = e,
                    latencyMs = latencyMs,
                    taskId = taskId,
                    subtaskId = subtaskId,
                    source = source
                )
            }
            throw LLMErrorMapper.fromThrowable(provider, model, timeoutMs, e)
        }
    }

    private fun parseNativeGeminiToolCalls(parts: List<Map<String, Any?>>): List<NativeToolCall> {
        return parts.mapNotNull { part ->
            @Suppress("UNCHECKED_CAST")
            val functionCall = part["functionCall"] as? Map<String, Any?> ?: return@mapNotNull null
            val name = functionCall["name"] as? String ?: return@mapNotNull null
            val args = functionCall["args"]
            val argumentsJson = when (args) {
                null -> "{}"
                is Map<*, *> -> gson.toJson(args)
                is String -> args.ifBlank { "{}" }
                else -> gson.toJson(args)
            }
            NativeToolCall(
                id = java.util.UUID.randomUUID().toString(),
                name = ToolCallContentNormalizer.normalizeToolName(name),
                argumentsJson = argumentsJson
            )
        }
    }

    private suspend fun executeStreaming(
        apiKey: String,
        requestBody: Map<String, Any>,
        requestJson: String,
        startTime: Long,
        onStreamChunk: (StreamChunk) -> Unit,
        logPrefix: String
    ): LLMResponse {
        val url = "$baseUrl${STREAM_PATH.format(model)}"
        val contentBuilder = StringBuilder()
        val functionCallParts = mutableListOf<Map<String, Any?>>()
        var httpStatus: Int? = null
        // Set once the error answer has been written to the API log, so the catch-all below does not log it again.
        var httpErrorLogged = false
        var finalFinishReason: String? = null
        var finalUsage: LLMUsage? = null

        try {
            logger.info { "$logPrefix Request start: endpoint=$url, body=${SecureLogger.redactAndTruncate(requestJson)}" }
            client.preparePost(url) {
                contentType(ContentType.Application.Json)
                header("x-goog-api-key", apiKey)
                setBody(requestBody)
            }.execute { response ->
                httpStatus = response.status.value

                if (httpStatus !in 200..299) {
                    val errorBody = response.body<String>()
                    val latencyMs = (System.currentTimeMillis() - startTime).toInt()
                    logger.apiError(
                        provider = provider,
                        model = model,
                        endpoint = url,
                        requestJson = requestJson,
                        httpStatus = httpStatus,
                        error = Exception("Gemini streaming error: $errorBody"),
                        latencyMs = latencyMs,
                        taskId = taskId,
                        subtaskId = subtaskId,
                        source = source
                    )
                    httpErrorLogged = true
                    val errorMessage = "Gemini streaming error (HTTP $httpStatus): $errorBody"
                    if ((requestBody["tools"] as? List<*>)?.isNotEmpty() == true &&
                        isToolsNotSupportedError(httpStatus ?: 500, errorMessage)
                    ) {
                        throw ToolsNotSupportedException(errorMessage)
                    }
                    throw LLMErrorMapper.fromHttpStatus(
                        provider,
                        model,
                        httpStatus ?: 500,
                        errorMessage
                    )
                }

                val channel: ByteReadChannel = response.body()
                while (!channel.isClosedForRead) {
                    val line = channel.readUTF8Line(limit = Int.MAX_VALUE) ?: continue
                    if (line.isBlank() || !line.startsWith("data:")) continue

                    val payload = line.removePrefix("data:").trim()
                    if (payload == "[DONE]") break

                    val chunkMap = try {
                        @Suppress("UNCHECKED_CAST")
                        gson.fromJson(payload, Map::class.java) as Map<String, Any?>
                    } catch (e: CancellationException) {
                        // Let stream abort (guardrail trip) propagate out of the loop.
                        throw e
                    } catch (e: Exception) {
                        logger.warn { "[GEMINI] Failed to parse stream chunk: ${e.message}" }
                        continue
                    }

                    val delta = extractContent(chunkMap)
                    if (delta.isNotEmpty()) {
                        contentBuilder.append(delta)
                        onStreamChunk(
                            StreamChunk(
                                delta = delta,
                                finishReason = null
                            )
                        )
                    }
                    val parts = extractParts(chunkMap)
                    if (parts.isNotEmpty()) {
                        val fnParts = parts.filter { it["functionCall"] != null }
                        val baseIndex = functionCallParts.size
                        functionCallParts.addAll(fnParts)
                        // Gemini delivers each functionCall whole in a part (no per-arg streaming),
                        // so surface one progress snapshot per call.
                        fnParts.forEachIndexed { idx, part ->
                            @Suppress("UNCHECKED_CAST")
                            val fc = part["functionCall"] as? Map<String, Any?> ?: return@forEachIndexed
                            onStreamChunk(
                                StreamChunk(
                                    delta = "",
                                    toolCallDelta = NativeToolCallDelta(
                                        index = baseIndex + idx,
                                        nameDelta = fc["name"] as? String,
                                        argumentsDelta = fc["args"]?.let { gson.toJson(it) },
                                    ),
                                )
                            )
                        }
                    }

                    finalFinishReason = extractFinishReason(chunkMap) ?: finalFinishReason
                    finalUsage = extractUsageSafe(chunkMap) ?: finalUsage
                }
            }

            val usage = finalUsage ?: LLMUsage(0, 0, 0)
            val cost = estimateCost(usage)
            val latencyMs = (System.currentTimeMillis() - startTime).toInt()
            val responseJson = gson.toJson(
                mapOf(
                    "content" to contentBuilder.toString(),
                    "finishReason" to finalFinishReason,
                    "usage" to mapOf(
                        "inputTokens" to usage.inputTokens,
                        "outputTokens" to usage.outputTokens,
                        "totalTokens" to usage.totalTokens
                    )
                )
            )
            logger.info {
                "$logPrefix Response received: status=${httpStatus ?: 200}, durationMs=${System.currentTimeMillis() - startTime}, " +
                    "bodySize=${responseJson.length}"
            }

            onStreamChunk(
                StreamChunk(
                    delta = "",
                    finishReason = finalFinishReason,
                    usage = usage
                )
            )

            logger.apiResponse(
                provider = provider,
                model = model,
                endpoint = url,
                requestJson = requestJson,
                responseJson = "{\"stream\":true}",
                httpStatus = httpStatus ?: 200,
                inputTokens = usage.inputTokens,
                outputTokens = usage.outputTokens,
                costUsd = cost,
                latencyMs = latencyMs,
                taskId = taskId,
                subtaskId = subtaskId,
                source = source
            )

            val toolsWereRequested = (requestBody["tools"] as? List<*>)?.isNotEmpty() == true
            val streamNativeToolCalls: List<NativeToolCall>? = if (toolsWereRequested) {
                parseNativeGeminiToolCalls(functionCallParts).also { calls ->
                    logger.info { "$logPrefix [NATIVE_TOOLS_RESPONSE] (stream) calls=${calls.size}" }
                }
            } else null

            if (streamNativeToolCalls == null && contentBuilder.isEmpty()) {
                val normalizedToolCallsJson = ToolCallContentNormalizer.fromGeminiParts(functionCallParts)
                if (normalizedToolCallsJson != null) {
                    contentBuilder.append(normalizedToolCallsJson)
                    logger.info { "$logPrefix [TOOL_CALLS_NORMALIZED] Converted streamed Gemini functionCall parts to canonical JSON content" }
                }
            }

            return LLMResponse(
                content = contentBuilder.toString(),
                usage = usage,
                model = model,
                provider = provider,
                cost = cost,
                finishReason = finalFinishReason,
                nativeToolCalls = streamNativeToolCalls
            )
        } catch (e: ToolsNotSupportedException) {
            throw e
        } catch (e: CancellationException) {
            // Guardrail-triggered abort — log and rethrow as-is, do NOT wrap.
            val latencyMs = (System.currentTimeMillis() - startTime).toInt()
            logger.apiError(
                provider = provider,
                model = model,
                endpoint = url,
                requestJson = requestJson,
                httpStatus = httpStatus,
                error = e,
                latencyMs = latencyMs,
                taskId = taskId,
                subtaskId = subtaskId,
                source = source
            )
            throw e
        } catch (e: Exception) {
            if (!httpErrorLogged) {
                val latencyMs = (System.currentTimeMillis() - startTime).toInt()
                logger.apiError(
                    provider = provider,
                    model = model,
                    endpoint = url,
                    requestJson = requestJson,
                    httpStatus = httpStatus,
                    error = e,
                    latencyMs = latencyMs,
                    taskId = taskId,
                    subtaskId = subtaskId,
                    source = source
                )
            }
            throw LLMErrorMapper.fromThrowable(provider, model, timeoutMs, e)
        }
    }

    private fun extractContent(response: Map<String, Any?>): String {
        val parts = extractParts(response)
        // Gemini 2.5+ returns reasoning parts tagged with `thought: true` before the actual answer.
        // Skip thought parts so the real answer is never discarded in favor of thinking prose.
        val answerText = parts
            .filter { it["thought"] != true }
            .mapNotNull { it["text"] as? String }
            .joinToString("")
        return answerText
    }

    private fun extractParts(response: Map<String, Any?>): List<Map<String, Any?>> {
        @Suppress("UNCHECKED_CAST")
        val candidates = response["candidates"] as? List<Map<String, Any?>> ?: return emptyList()
        val candidate = candidates.firstOrNull() ?: return emptyList()
        val content = candidate["content"] as? Map<*, *> ?: return emptyList()
        @Suppress("UNCHECKED_CAST")
        return content["parts"] as? List<Map<String, Any?>> ?: emptyList()
    }

    private fun extractFinishReason(response: Map<String, Any?>): String? {
        @Suppress("UNCHECKED_CAST")
        val candidates = response["candidates"] as? List<Map<String, Any?>> ?: emptyList()
        val candidate = candidates.firstOrNull() ?: return null
        return candidate["finishReason"] as? String
    }

    private fun extractUsage(response: Map<String, Any?>): LLMUsage {
        val usage = extractUsageSafe(response)
        if (usage != null) return usage
        return LLMUsage(0, 0, 0)
    }

    private fun extractUsageSafe(response: Map<String, Any?>): LLMUsage? {
        @Suppress("UNCHECKED_CAST")
        val usageMetadata = response["usageMetadata"] as? Map<String, Any?> ?: return null
        val promptTokens = (usageMetadata["promptTokenCount"] as? Number)?.toInt() ?: 0
        val candidateTokens = (usageMetadata["candidatesTokenCount"] as? Number)?.toInt() ?: 0
        // Gemini 2.5 thinking models bill `thoughtsTokenCount` separately from
        // `candidatesTokenCount`. Fold it into outputTokens so cost/stats reflect reality.
        val thoughtsTokens = (usageMetadata["thoughtsTokenCount"] as? Number)?.toInt() ?: 0
        val outputTokens = candidateTokens + thoughtsTokens
        val totalTokens = (usageMetadata["totalTokenCount"] as? Number)?.toInt()
            ?: (promptTokens + outputTokens)
        if (thoughtsTokens > 0) {
            logger.info { "[GEMINI] usage: prompt=$promptTokens, candidates=$candidateTokens, thoughts=$thoughtsTokens (folded into output)" }
        }
        // promptTokenCount already includes the cached content; cachedContentTokenCount is the
        // discounted subset served from a cached context.
        val cachedTokens = (usageMetadata["cachedContentTokenCount"] as? Number)?.toInt() ?: 0
        return LLMUsage(
            inputTokens = promptTokens,
            outputTokens = outputTokens,
            totalTokens = totalTokens,
            cachedInputTokens = cachedTokens
        )
    }

    /**
     * Lists available Gemini models.
     */
    suspend fun listModels(): List<ModelConfig> = withContext(Dispatchers.IO) {
        val apiKey = configService?.get(
            key = ConfigKeys.PROVIDER_GEMINI_API_KEY.key,
            scope = pl.jclab.refio.core.db.ConfigScope.APP
        )
            ?: System.getProperty("GEMINI_API_KEY")
            ?: System.getenv("GEMINI_API_KEY")
            ?: return@withContext emptyList()

        try {
            val response: Map<String, Any?> = client.get("$baseUrl$MODELS_PATH") {
                header("x-goog-api-key", apiKey)
            }.body()

            @Suppress("UNCHECKED_CAST")
            val models = response["models"] as? List<Map<String, Any?>> ?: emptyList()
            models.mapNotNull { modelMap ->
                val modelId = modelMap["name"] as? String ?: return@mapNotNull null
                val shortId = modelId.substringAfterLast("/")

                if (!pl.jclab.refio.core.llm.SupportedModels.isSupported("gemini", shortId)) {
                    return@mapNotNull null
                }

                val definition = pl.jclab.refio.core.llm.ModelDefinitions.getDefinition("gemini", shortId)
                    ?: run {
                        logger.warn {
                            "[GEMINI] Model $shortId not in registry — using synthetic definition with defaults"
                        }
                        pl.jclab.refio.core.llm.ModelDefinitions.syntheticDefinitionFor("gemini", shortId)
                    }
                definition.toModelConfig()
            }
        } catch (e: Exception) {
            logger.error(e) { "[GEMINI] Failed to fetch models: ${e.message}" }
            throw LLMErrorMapper.listModelsFailure(provider, e)
        }
    }

    override fun estimateCost(usage: LLMUsage): Double {
        return pl.jclab.refio.core.llm.calculateCost(
            provider = provider,
            model = model,
            inputTokens = usage.inputTokens,
            outputTokens = usage.outputTokens,
            cachedInputTokens = usage.cachedInputTokens,
            cacheWriteInputTokens = usage.cacheWriteInputTokens
        )
    }

    private fun isToolsNotSupportedError(httpStatus: Int, errorMessage: String): Boolean {
        if (httpStatus != 400 && httpStatus != 422) return false
        val lower = errorMessage.lowercase()
        val mentionsTooling =
            lower.contains("tools") ||
                lower.contains("functiondeclarations") ||
                lower.contains("function declarations") ||
                lower.contains("function calling") ||
                lower.contains("parameters") ||
                lower.contains("schema")
        val unsupportedShape =
            lower.contains("not supported") ||
                lower.contains("unsupported") ||
                lower.contains("unknown field") ||
                lower.contains("unknown name") ||
                lower.contains("unexpected") ||
                lower.contains("invalid argument") ||
                lower.contains("invalid value") ||
                lower.contains("invalid schema")
        return mentionsTooling && unsupportedShape
    }

    override suspend fun close() {
        if (ownsHttpClient) {
            client.close()
        }
    }
}
