package pl.jclab.refio.core.llm.adapters

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.ktor.utils.io.ByteReadChannel
import kotlinx.serialization.json.Json
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.LLMUsage
import pl.jclab.refio.core.llm.NativeToolCall
import pl.jclab.refio.core.llm.NativeToolCallDelta
import pl.jclab.refio.core.llm.StreamFinishReason
import pl.jclab.refio.core.llm.ToolSchemaSanitizer
import pl.jclab.refio.core.tools.base.ToolSchema
import java.util.TreeMap

/**
 * Request parts of the OpenAI Responses protocol for a server that stores nothing: every request
 * carries the whole conversation, with tool calls and their results as items of their own.
 */
internal object ResponsesRequest {

    /**
     * The `input` items of a conversation, in its order. Thinking of earlier turns is left out.
     *
     * A tool result whose call is not part of the history any more (cut off by context management)
     * would be refused as an item, so its text goes as a user message.
     */
    fun input(systemMessages: List<String>, messages: List<LLMMessage>): List<Map<String, Any>> = buildList {
        val system = systemMessages.filter { it.isNotBlank() }
        system.forEach { add(message("system", it)) }
        val unanswered = mutableSetOf<String>()
        for (msg in messages) {
            val text = msg.textOnlyContent()
            val answered = msg.toolCallId?.takeIf { unanswered.remove(it) }
            when {
                answered != null ->
                    add(mapOf("type" to "function_call_output", "call_id" to answered, "output" to text))
                msg.role == "system" || msg.role == "developer" ->
                    if (text.isNotBlank() && text !in system) add(message(msg.role, text))
                else -> {
                    if (text.isNotBlank()) add(message(if (msg.role == "assistant") "assistant" else "user", text))
                    msg.toolCalls.forEach { call ->
                        unanswered += call.id
                        add(
                            mapOf(
                                "type" to "function_call",
                                "call_id" to call.id,
                                "name" to call.name,
                                "arguments" to call.argumentsJson,
                            )
                        )
                    }
                }
            }
        }
    }

    private fun message(role: String, text: String): Map<String, Any> = mapOf("role" to role, "content" to text)

    fun tools(tools: List<ToolSchema>): List<Map<String, Any>> = tools.map { raw ->
        val sanitized = ToolSchemaSanitizer.forOpenAI(raw)
        mapOf(
            "type" to "function",
            "name" to sanitized.tool.name,
            "description" to sanitized.tool.description,
            "parameters" to sanitized.tool.parametersJsonSchema,
            "strict" to sanitized.strict,
        )
    }

    /** Chat Completions names the function in a nested object, Responses next to the type. */
    fun toolChoice(choice: Any): Any {
        val name = ((choice as? Map<*, *>)?.get("function") as? Map<*, *>)?.get("name") ?: return choice
        return mapOf("type" to "function", "name" to name)
    }

    /**
     * `text.format` for a Chat Completions `response_format`; null for plain text.
     *
     * @throws IllegalArgumentException for a format this route cannot keep, instead of dropping it
     */
    fun textFormat(responseFormat: Any): Map<String, Any>? {
        val format = responseFormat as? Map<*, *>
        return when (val type = format?.get("type")) {
            "text" -> null
            "json_object" -> mapOf("type" to "json_object")
            "json_schema" -> {
                val spec = format["json_schema"] as? Map<*, *> ?: format
                val schema = requireNotNull(spec["schema"]) { "response_format json_schema has no schema" }
                buildMap {
                    put("type", "json_schema")
                    put("name", spec["name"] ?: "response")
                    put("schema", schema)
                    spec["strict"]?.let { put("strict", it) }
                }
            }
            else -> throw IllegalArgumentException("response_format of type '$type' is not supported")
        }
    }
}

/** The server's data breaks the protocol, so nothing in it can be trusted. Never carries model text. */
internal class ResponsesProtocolException(message: String) : IllegalStateException(message)

/** The server reported that the response failed. */
internal class ResponsesFailedException(val code: String?, val detail: String) : IllegalStateException(detail)

/** Where the thinking of a response came from; the two are never mixed for one thought. */
internal enum class ThinkingSource { REASONING_TEXT, SUMMARY }

internal class DecodedResponse(
    val text: String,
    val thinking: String?,
    val thinkingSources: Set<ThinkingSource>,
    /** Complete calls of a completed response; empty for any other. */
    val calls: List<NativeToolCall>,
    val finishReason: String,
    /** Null when the server reported none. */
    val usage: LLMUsage?,
)

/**
 * Reads one Responses answer, from its stream of events or as one object.
 *
 * What the deltas said is checked against the `*.done` events and the final object, which repeat it:
 * a part that was missed is filled in, the rest is not taken twice, and a contradiction ends the
 * response. A call counts only when the response was completed.
 */
internal class ResponsesDecoder(
    private val onText: (String) -> Unit = {},
    private val onThinking: (String) -> Unit = {},
    private val onToolCall: (NativeToolCallDelta) -> Unit = {},
) {
    private class Item(val index: Int, val type: String) {
        var id: String? = null
        var callId: String? = null
        var name: String? = null
        var status: String? = null
        var complete = false
        var callNumber = -1
        val arguments = StringBuilder()
        val text = TreeMap<Int, StringBuilder>()
        val reasoning = TreeMap<Int, StringBuilder>()
        val summary = TreeMap<Int, StringBuilder>()

        /** The representation shown live; the other one of the same thought is not shown as well. */
        var shown: ThinkingSource? = null

        val thinkingSource: ThinkingSource?
            get() = when {
                reasoning.values.any { it.isNotBlank() } -> ThinkingSource.REASONING_TEXT
                summary.values.any { it.isNotBlank() } -> ThinkingSource.SUMMARY
                else -> null
            }
    }

    private val items = TreeMap<Int, Item>()
    private val emittedText = StringBuilder()
    private var responseId: String? = null
    private var lastSequence = -1L
    private var callCount = 0

    /** Reads one event. The result is there after the last one, null before. */
    fun event(name: String?, data: String): DecodedResponse? {
        val event = parseObject(data)
        event.longField("sequence_number")?.let { sequence ->
            // An event that was already read, sent again.
            if (sequence <= lastSequence) return null
            lastSequence = sequence
        }
        when (val type = event.stringField("type") ?: name) {
            "response.created", "response.in_progress", "response.queued" ->
                checkResponseId(event.objectField("response"))
            "response.output_item.added" -> item(event, complete = false)
            "response.output_item.done" -> item(event, complete = true)
            "response.content_part.done" -> contentPart(event)
            "response.output_text.delta" -> addText(target(event, MESSAGE), event.contentIndex(), event.required("delta"))
            "response.output_text.done" -> completeText(target(event, MESSAGE), event.contentIndex(), event.required("text"))
            "response.reasoning_text.delta" ->
                addThinking(target(event, REASONING), ThinkingSource.REASONING_TEXT, event.contentIndex(), event.required("delta"))
            "response.reasoning_text.done" ->
                completeThinking(target(event, REASONING), ThinkingSource.REASONING_TEXT, event.contentIndex(), event.required("text"))
            "response.reasoning_summary_text.delta" ->
                addThinking(target(event, REASONING), ThinkingSource.SUMMARY, event.intField("summary_index") ?: 0, event.required("delta"))
            "response.reasoning_summary_text.done" ->
                completeThinking(target(event, REASONING), ThinkingSource.SUMMARY, event.intField("summary_index") ?: 0, event.required("text"))
            "response.function_call_arguments.delta" -> addArguments(target(event, CALL), event.required("delta"))
            "response.function_call_arguments.done" -> {
                val call = target(event, CALL)
                identify(call, name = event.stringField("name"))
                completeArguments(call, event.required("arguments"))
            }
            "response.completed", "response.incomplete", "response.failed", "response.cancelled" ->
                return response(
                    event.objectField("response") ?: throw ResponsesProtocolException("$type has no response"),
                    type.orEmpty().removePrefix("response."),
                )
            "error", "response.error" -> throw failure(event.objectField("error") ?: event)
        }
        return null
    }

    /** Reads the response object: the whole answer without a stream, the last word with one. */
    fun response(response: JsonObject, defaultStatus: String? = null): DecodedResponse {
        checkResponseId(response)
        val status = response.stringField("status") ?: defaultStatus
        if (status == "failed" || status == "cancelled") {
            throw failure(response.objectField("error") ?: JsonObject().apply { addProperty("code", status) })
        }
        if (status != "completed" && status != "incomplete" || defaultStatus != null && status != defaultStatus) {
            throw ResponsesProtocolException("the response ended with the status '$status'")
        }
        val output = response.arrayField("output")
        if (output != null && !output.isEmpty) {
            if (items.isNotEmpty() && items.lastKey() >= output.size()) {
                throw ResponsesProtocolException("the final response lacks an item of the stream")
            }
            output.forEachIndexed { index, element ->
                val item = element as? JsonObject ?: throw ResponsesProtocolException("an output item is not an object")
                readItem(index, item, complete = true)
            }
        }
        val calls = if (status == "completed") completeCalls() else emptyList()
        val finishReason = when {
            status == "completed" -> if (calls.isEmpty()) "stop" else "tool_calls"
            response.objectField("incomplete_details").stringField("reason") in OUTPUT_LIMIT -> "length"
            else -> StreamFinishReason.TRUNCATED
        }
        return result(calls, finishReason, usage(response.objectField("usage")))
    }

    /** What arrived until the user stopped the answer. No call of it may run. */
    fun cancelled(): DecodedResponse = result(emptyList(), "cancelled", null)

    private fun result(calls: List<NativeToolCall>, finishReason: String, usage: LLMUsage?): DecodedResponse {
        val text = items.values.joinToString("") { it.text.joined() }
        // The caller has shown the pieces in the order they came; a part filled in too late would
        // leave the shown answer different from this one.
        if (!emittedText.contentEquals(text)) {
            throw ResponsesProtocolException("the text of the answer arrived out of order")
        }
        val thoughts = items.values.mapNotNull { item ->
            when (item.thinkingSource) {
                ThinkingSource.REASONING_TEXT -> item.reasoning.joined()
                ThinkingSource.SUMMARY -> item.summary.values.joinToString("\n\n")
                null -> null
            }
        }
        return DecodedResponse(
            text = text,
            thinking = thoughts.joinToString("\n\n").takeIf { it.isNotBlank() },
            thinkingSources = items.values.mapNotNull { it.thinkingSource }.toSet(),
            calls = calls,
            finishReason = finishReason,
            usage = usage,
        )
    }

    // ---- items ----

    private fun item(event: JsonObject, complete: Boolean) {
        val index = event.intField("output_index") ?: throw ResponsesProtocolException("an item has no output_index")
        readItem(index, event.objectField("item") ?: throw ResponsesProtocolException("an item event has no item"), complete)
    }

    private fun readItem(index: Int, json: JsonObject, complete: Boolean) {
        val type = json.stringField("type") ?: throw ResponsesProtocolException("an output item has no type")
        val item = items.getOrPut(index) { Item(index, type) }
        if (item.type != type) throw ResponsesProtocolException("output item $index changed its type")
        identify(item, json.stringField("id"), json.stringField("call_id"), json.stringField("name"))
        json.stringField("status")?.let { item.status = it }
        if (type == CALL && item.callNumber < 0) announce(item)
        // An item that is only announced may still be empty; its content is read once it is whole.
        if (!complete) return
        when (type) {
            MESSAGE -> json.arrayField("content")?.let { content ->
                if (item.text.keys.any { it >= content.size() }) {
                    throw ResponsesProtocolException("the final message lacks text of the stream")
                }
                content.forEachTyped("output_text") { at, text -> completeText(item, at, text) }
            }
            REASONING -> {
                json.arrayField("content")
                    ?.forEachTyped("reasoning_text") { at, text -> completeThinking(item, ThinkingSource.REASONING_TEXT, at, text) }
                json.arrayField("summary")
                    ?.forEachTyped("summary_text") { at, text -> completeThinking(item, ThinkingSource.SUMMARY, at, text) }
            }
            CALL -> completeArguments(item, json.required("arguments"))
        }
        item.complete = true
    }

    private fun contentPart(event: JsonObject) {
        val part = event.objectField("part") ?: return
        val text = part.stringField("text") ?: return
        when (part.stringField("type")) {
            "output_text" -> completeText(target(event, MESSAGE), event.contentIndex(), text)
            "reasoning_text" -> completeThinking(target(event, REASONING), ThinkingSource.REASONING_TEXT, event.contentIndex(), text)
        }
    }

    /**
     * The item an event belongs to. `item_id` decides: the first thinking after answer text can come
     * with the index of the item before it. An id may be used again for a later item, so the newest
     * one counts.
     */
    private fun target(event: JsonObject, type: String): Item {
        val index = event.intField("output_index")
        val id = event.stringField("item_id")
        val atIndex = index?.let { items[it] }
        val item = when {
            atIndex != null && (id == null || atIndex.id == null || atIndex.id == id) -> atIndex
            id != null && items.values.any { it.id == id } -> items.values.last { it.id == id }
            index != null && atIndex == null -> Item(index, type).also { items[index] = it }
            else -> throw ResponsesProtocolException("an event names an unknown output item")
        }
        if (item.type != type) throw ResponsesProtocolException("an event does not fit the type of its output item")
        identify(item, id)
        return item
    }

    private fun identify(item: Item, id: String? = null, callId: String? = null, name: String? = null) {
        fun same(known: String?, given: String?, what: String): String? {
            if (known != null && given != null && known != given) {
                throw ResponsesProtocolException("output item ${item.index} changed its $what")
            }
            return known ?: given
        }
        item.id = same(item.id, id, "id")
        item.callId = same(item.callId, callId, "call_id")
        item.name = same(item.name, name, "name")
    }

    private fun checkResponseId(response: JsonObject?) {
        val id = response.stringField("id") ?: return
        if (responseId != null && responseId != id) throw ResponsesProtocolException("the response changed its id")
        responseId = id
    }

    // ---- content ----

    private fun addText(item: Item, at: Int, delta: String) {
        if (delta.isEmpty()) return
        item.text.getOrPut(at) { StringBuilder() }.append(delta)
        emittedText.append(delta)
        onText(delta)
    }

    private fun completeText(item: Item, at: Int, whole: String) =
        addText(item, at, missing(item.text[at], whole, "text"))

    private fun addThinking(item: Item, source: ThinkingSource, at: Int, delta: String) {
        if (delta.isEmpty()) return
        val parts = if (source == ThinkingSource.SUMMARY) item.summary else item.reasoning
        parts.getOrPut(at) { StringBuilder() }.append(delta)
        if (item.shown == null) item.shown = source
        if (item.shown == source) onThinking(delta)
    }

    private fun completeThinking(item: Item, source: ThinkingSource, at: Int, whole: String) {
        val parts = if (source == ThinkingSource.SUMMARY) item.summary else item.reasoning
        val known = parts[at]?.toString().orEmpty()
        // Thinking filled in once the answer is on screen is kept but not announced any more.
        if (whole.startsWith(known) && emittedText.isEmpty()) {
            addThinking(item, source, at, whole.substring(known.length))
        } else {
            parts[at] = StringBuilder(whole)
        }
    }

    private fun addArguments(item: Item, delta: String) {
        if (item.callNumber < 0) announce(item)
        if (delta.isEmpty()) return
        item.arguments.append(delta)
        onToolCall(NativeToolCallDelta(index = item.callNumber, argumentsDelta = delta))
    }

    private fun completeArguments(item: Item, whole: String) =
        addArguments(item, missing(item.arguments, whole, "arguments"))

    private fun announce(item: Item) {
        item.callNumber = callCount++
        onToolCall(NativeToolCallDelta(index = item.callNumber, idDelta = item.callId, nameDelta = item.name))
    }

    /** The part of [whole] the deltas did not bring. */
    private fun missing(known: CharSequence?, whole: String, what: String): String {
        val start = known?.toString().orEmpty()
        if (!whole.startsWith(start)) throw ResponsesProtocolException("the final $what differs from the streamed one")
        return whole.substring(start.length)
    }

    private fun completeCalls(): List<NativeToolCall> {
        val calls = items.values.filter { it.type == CALL }.map { item ->
            val callId = item.callId?.takeIf { it.isNotBlank() } ?: throw ResponsesProtocolException("a tool call has no call_id")
            val name = item.name?.takeIf { it.isNotBlank() } ?: throw ResponsesProtocolException("a tool call has no name")
            if (!item.complete || item.status != null && item.status != "completed") {
                throw ResponsesProtocolException("a tool call is not complete")
            }
            val arguments = item.arguments.toString().ifBlank { "{}" }
            if (runCatching { Json.parseToJsonElement(arguments) }.getOrNull() !is kotlinx.serialization.json.JsonObject) {
                throw ResponsesProtocolException("the arguments of a tool call are not a JSON object")
            }
            NativeToolCall(callId, ToolCallContentNormalizer.normalizeToolName(name), arguments)
        }
        if (calls.distinctBy { it.id }.size != calls.size) throw ResponsesProtocolException("two tool calls have the same call_id")
        return calls
    }

    private fun usage(usage: JsonObject?): LLMUsage? {
        val input = usage.intField("input_tokens") ?: return null
        val output = usage.intField("output_tokens") ?: 0
        return LLMUsage(
            inputTokens = input,
            outputTokens = output,
            totalTokens = usage.intField("total_tokens") ?: (input + output),
            cachedInputTokens = usage.objectField("input_tokens_details").intField("cached_tokens") ?: 0,
        )
    }

    private fun failure(error: JsonObject): ResponsesFailedException {
        val code = error.stringField("code")
        return ResponsesFailedException(code, error.stringField("message") ?: code ?: "no reason given")
    }

    private fun TreeMap<Int, StringBuilder>.joined(): String = values.joinToString("")

    private fun JsonObject.contentIndex(): Int = intField("content_index") ?: 0

    private inline fun JsonArray.forEachTyped(type: String, use: (Int, String) -> Unit) = forEachIndexed { at, element ->
        val part = element as? JsonObject
        if (part.stringField("type") == type) use(at, part.stringField("text").orEmpty())
    }

    companion object {
        private const val MESSAGE = "message"
        private const val REASONING = "reasoning"
        private const val CALL = "function_call"
        private val OUTPUT_LIMIT = setOf("max_output_tokens", "max_tokens")

        fun parseObject(json: String): JsonObject =
            runCatching { JsonParser.parseString(json) as? JsonObject }.getOrNull()
                ?: throw ResponsesProtocolException("the data is not a JSON object")

        private fun JsonObject.required(name: String): String =
            stringField(name) ?: throw ResponsesProtocolException("an event has no '$name'")

        private fun JsonObject?.objectField(name: String): JsonObject? = this?.get(name) as? JsonObject

        private fun JsonObject.arrayField(name: String): JsonArray? = get(name) as? JsonArray

        private fun JsonObject.longField(name: String): Long? =
            get(name)?.takeIf(JsonElement::isJsonPrimitive)?.asJsonPrimitive?.takeIf { it.isNumber }?.asLong
    }
}

/**
 * Reads server-sent events until [onEvent] returns false or the stream ends. An event may have
 * several `data` lines; comments and other fields are skipped.
 */
internal suspend fun readServerSentEvents(channel: ByteReadChannel, onEvent: (name: String?, data: String) -> Boolean) {
    var name: String? = null
    val data = mutableListOf<String>()
    while (true) {
        val line = channel.readUTF8Line(Int.MAX_VALUE)
        if (line.isNullOrEmpty()) {
            if (data.isNotEmpty() && !onEvent(name, data.joinToString("\n"))) return
            if (line == null) return
            name = null
            data.clear()
            continue
        }
        val value = line.substringAfter(':', "").removePrefix(" ")
        when (line.substringBefore(':')) {
            "event" -> name = value
            "data" -> data += value
        }
    }
}
