package pl.jclab.refio.core.llm.adapters

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.config.ConfigKey
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.llm.LLMContentPart
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.LLMResponse
import pl.jclab.refio.core.llm.LLMToolCall
import pl.jclab.refio.core.llm.StreamChunk
import pl.jclab.refio.core.llm.ToolsNotSupportedException
import pl.jclab.refio.core.logging.LogSink
import pl.jclab.refio.core.logging.LogSinkRegistry
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.LLMRetryHandler
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import pl.jclab.refio.core.session.SessionStateManager
import pl.jclab.refio.core.tools.base.ToolSchema
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Generation through `/v1/responses` of an Infergenic daemon, played by a temporary HTTP server on
 * loopback and called with the real HTTP client. All texts are synthetic.
 */
class InfergenicResponsesTest {

    private class Request(val method: String, val path: String, val headers: Map<String, String>, val body: JsonObject)

    private val gson = Gson()
    private val requests = CopyOnWriteArrayList<Request>()
    private val executor = Executors.newCachedThreadPool()
    private lateinit var server: HttpServer
    private var answer: (HttpExchange, Request) -> Unit = { _, _ -> error("no answer prepared") }

    private val address get() = "http://127.0.0.1:${server.address.port}"

    @BeforeEach
    fun start() {
        forget()
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.executor = executor
        server.createContext("/") { exchange ->
            val text = exchange.requestBody.readBytes().decodeToString()
            val request = Request(
                exchange.requestMethod,
                exchange.requestURI.path,
                exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() },
                if (text.isBlank()) JsonObject() else JsonParser.parseString(text).asJsonObject,
            )
            requests += request
            try {
                answer(exchange, request)
            } catch (_: java.io.IOException) {
                // The client went away.
            } finally {
                exchange.close()
            }
        }
        server.start()
    }

    @AfterEach
    fun stop() {
        server.stop(0)
        executor.shutdownNow()
        GlobalMetrics.resetCancellation()
        LogSinkRegistry.clear()
        forget()
    }

    private fun forget() {
        InfergenicAdapter.forgetMissingResponses()
        InfergenicAdapter.forgetContextRefusals()
        InfergenicAdapter.forgetToolSupport()
    }

    // ---- request ----

    @Test
    fun `the request has exactly the fields of the Responses route`() = test {
        answerJson(completed(message("ok")))

        call(systemMessages = listOf("be brief"), kwargs = mapOf("thinking" to "low", "top_p" to 0.9, "stop" to listOf("x"), "frequency_penalty" to 0.5))

        val request = requests.single()
        assertEquals("POST" to "/v1/responses", request.method to request.path)
        assertEquals(
            JsonParser.parseString(
                """{"model":"qwen4:35b-a3b","input":[{"role":"system","content":"be brief"},{"role":"user","content":"hi"}],
                "store":false,"stream":false,"max_output_tokens":64,"temperature":0.2,"top_p":0.9,"reasoning":{"effort":"low"}}"""
            ),
            request.body,
        )
        assertNull(request.headers["authorization"], "a server without a key gets no Authorization")
    }

    @Test
    fun `every effort level is mapped and an unset one is left out`() = test {
        val expected = mapOf("off" to "none", "low" to "low", "medium" to "medium", "high" to "high", "xhigh" to "xhigh", "max" to "xhigh")
        for (streaming in listOf(false, true)) {
            if (streaming) answerStream(textStream("ok")) else answerJson(completed(message("ok")))
            for ((level, effort) in expected) {
                requests.clear()
                call(kwargs = mapOf("thinking" to level), streaming = streaming)
                assertEquals(effort, requests.single().body.getAsJsonObject("reasoning").get("effort").asString, "$level, streaming=$streaming")
                assertEquals(streaming, requests.single().body.get("stream").asBoolean)
            }
            requests.clear()
            call(streaming = streaming)
            assertFalse(requests.single().body.has("reasoning"), "no choice made")
            requests.clear()
            call(streaming = streaming, config = config(effort = "OFF"))
            assertEquals("none", requests.single().body.getAsJsonObject("reasoning").get("effort").asString, "switched off in the settings")
            requests.clear()
            call(streaming = streaming, config = config(effort = "OFF"), kwargs = mapOf("thinking" to "high"))
            assertEquals("high", requests.single().body.getAsJsonObject("reasoning").get("effort").asString, "the request wins")
        }
    }

    @Test
    fun `an effort the server does not have is an error that names it and is not asked again`() = test {
        answerError(400, "invalid_request", "reasoning.effort must be one of none, low, medium, high", param = "reasoning.effort")

        val error = assertFailsWith<RefioError.LLMError> { call(kwargs = mapOf("thinking" to "xhigh")) }

        assertTrue(error.message.orEmpty().contains("'xhigh'"), "got: ${error.message}")
        assertEquals(1, requests.size)
    }

    @Test
    fun `the history keeps its order and pairs calls with results by call_id`() = test {
        answerJson(completed(message("done")))
        val escaped = """{"path":"a \"b\"\\c.kt","text":"line\nżółw"}"""

        call(
            messages = listOf(
                LLMMessage("user", "look"),
                LLMMessage(
                    "assistant", "reading",
                    toolCalls = listOf(LLMToolCall("c1", "read_file", escaped), LLMToolCall("c2", "read_file", "{}")),
                    toolThinking = "SECRET THOUGHT",
                ),
                LLMMessage("tool", "second", toolName = "read_file", toolCallId = "c2"),
                LLMMessage("tool", "first", toolName = "read_file", toolCallId = "c1"),
                LLMMessage("tool", "cut off", toolName = "read_file", toolCallId = "gone"),
                LLMMessage("user", "go on"),
            )
        )

        val input = requests.single().body.getAsJsonArray("input")
        val expected = gson.toJsonTree(
            listOf(
                mapOf("role" to "user", "content" to "look"),
                mapOf("role" to "assistant", "content" to "reading"),
                mapOf("type" to "function_call", "call_id" to "c1", "name" to "read_file", "arguments" to escaped),
                mapOf("type" to "function_call", "call_id" to "c2", "name" to "read_file", "arguments" to "{}"),
                mapOf("type" to "function_call_output", "call_id" to "c2", "output" to "second"),
                mapOf("type" to "function_call_output", "call_id" to "c1", "output" to "first"),
                mapOf("role" to "user", "content" to "cut off"),
                mapOf("role" to "user", "content" to "go on"),
            )
        )
        assertEquals(expected, input)
        assertFalse(input.toString().contains("SECRET"), "thinking is never sent back")
    }

    @Test
    fun `tools are flat and a chosen tool is named the Responses way`() = test {
        answerJson(completed(message("ok")))

        call(
            kwargs = mapOf(
                "native_tools" to listOf(readFile()),
                "tool_choice" to mapOf("type" to "function", "function" to mapOf("name" to "read_file")),
                "parallel_tool_calls" to false,
            )
        )

        val body = requests.single().body
        val tool = body.getAsJsonArray("tools").single().asJsonObject
        assertEquals(setOf("type", "name", "description", "parameters", "strict"), tool.keySet())
        assertEquals("read_file", tool.get("name").asString)
        assertEquals(JsonParser.parseString("""{"type":"function","name":"read_file"}"""), body.get("tool_choice"))
        assertFalse(body.has("parallel_tool_calls"))
    }

    @Test
    fun `a bound answer goes as text format and is never dropped in silence`() = test {
        answerJson(completed(message("{}")))
        val schema = mapOf("type" to "object", "properties" to mapOf("a" to mapOf("type" to "string")), "required" to listOf("a"))

        call(kwargs = mapOf("response_format" to mapOf("type" to "json_object")))
        call(kwargs = mapOf("response_format" to mapOf("type" to "json_schema", "json_schema" to mapOf("name" to "out", "schema" to schema, "strict" to true))))

        assertEquals("""{"format":{"type":"json_object"}}""", requests[0].body.get("text").toString())
        assertEquals(
            gson.toJsonTree(mapOf("format" to mapOf("type" to "json_schema", "name" to "out", "schema" to schema, "strict" to true))),
            requests[1].body.get("text"),
        )

        val format = "response_format" to mapOf("type" to "json_object")
        for (other in listOf("native_tools" to listOf(readFile()), "thinking" to "high")) {
            assertFailsWith<RefioError.LLMError>("$other cannot go with a bound answer") { call(kwargs = mapOf(format, other)) }
        }
        assertFailsWith<RefioError.LLMError>("a schema is required") { call(kwargs = mapOf("response_format" to mapOf("type" to "json_schema"))) }
        assertEquals(2, requests.size, "what cannot be kept is not sent")
    }

    @Test
    fun `images are left out because the daemon takes text only`() = test {
        answerJson(completed(message("ok")))

        call(messages = listOf(LLMMessage("user", "look", parts = listOf(LLMContentPart.Text("look"), LLMContentPart.Image("image/png", "iVBORw0KGgo=")))))

        assertEquals("""[{"role":"user","content":"look"}]""", requests.single().body.get("input").toString())
    }

    @Test
    fun `the address is taken with or without v1 and a slash`() = test {
        answerJson(completed(message("ok")))

        for (suffix in listOf("", "/", "/v1", "/v1/")) call(config = config(endpoint = address + suffix))

        assertEquals(listOf("/v1/responses"), requests.map { it.path }.distinct())
        assertEquals(4, requests.size)
    }

    @Test
    fun `a key is sent to the daemon and never to another address`() = test {
        answerJson(completed(message("ok")))
        call(config = config(key = "synthetic-key"))
        assertEquals("Bearer synthetic-key", requests.single().headers["authorization"])

        val strangerSaw = CopyOnWriteArrayList<String>()
        val stranger = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        stranger.createContext("/") { strangerSaw += it.requestURI.path; it.sendResponseHeaders(500, -1); it.close() }
        stranger.start()
        try {
            answer = { exchange, _ ->
                exchange.responseHeaders.add("Location", "http://127.0.0.1:${stranger.address.port}/v1/responses")
                exchange.sendResponseHeaders(307, -1)
            }
            assertFailsWith<RefioError> { call(config = config(key = "synthetic-key")) }
            assertTrue(strangerSaw.isEmpty(), "a redirect of a generation is not followed")
        } finally {
            stranger.stop(0)
        }
    }

    @Test
    fun `a daemon that refuses the context window in a request is asked once more without it`() = test {
        answer = { exchange, request ->
            if (request.body.has("context_tokens")) {
                exchange.json(400, error("invalid_request", "context_tokens are not supported by this version", "context_tokens"))
            } else {
                exchange.json(200, completed(message("ok")))
            }
        }
        val config = config(contextSize = 65536)

        repeat(2) { assertEquals("ok", call(config = config).content) }

        assertEquals(listOf(true, false, false), requests.map { it.body.has("context_tokens") })
    }

    // ---- thinking ----

    @Test
    fun `each enabled level gives a live preview and the thinking of the final answer in both forms`() = test {
        val levels = listOf("low", "medium", "high", "xhigh")
        var previews = 0
        var finals = 0
        for (level in levels) {
            answerStream(thinkingStream("a thought", "answer"))
            val chunks = mutableListOf<StreamChunk>()
            val streamed = call(kwargs = mapOf("thinking" to level), streaming = true, onChunk = { chunks += it })
            val firstText = chunks.indexOfFirst { it.delta.isNotEmpty() }
            if (chunks.take(firstText).mapNotNull { it.thinking }.joinToString("") == "a thought") previews++
            if (streamed.thinking == "a thought" && streamed.content == "answer") finals++
            assertEquals("answer", chunks.joinToString("") { it.delta })

            answerJson(completed(reasoning("a thought"), message("answer")))
            val whole = call(kwargs = mapOf("thinking" to level))
            if (whole.thinking == "a thought" && whole.content == "answer") finals++
        }
        assertEquals(4 to 8, previews to finals)
    }

    @Test
    fun `an answer without thinking has none`() = test {
        answerStream(textStream("plain"))
        val chunks = mutableListOf<StreamChunk>()
        val response = call(kwargs = mapOf("thinking" to "off"), streaming = true, onChunk = { chunks += it })

        assertEquals("plain", response.content)
        assertNull(response.thinking)
        assertTrue(chunks.none { it.thinking != null })
        assertEquals("stop", response.finishReason)
    }

    @Test
    fun `thinking alone is not an answer`() = test {
        answerJson(incomplete("max_output_tokens", reasoning("still thinking")))
        val response = call()

        assertEquals("" to "still thinking", response.content to response.thinking)
        assertEquals("length", response.finishReason)
        assertTrue(response.thinkingIsDisplayOnly)
    }

    @Test
    fun `a summary counts only where the thinking itself is missing`() = test {
        answerJson(completed(item("reasoning", "rs", "summary" to listOf(mapOf("type" to "summary_text", "text" to "short"))), message("a")))
        assertEquals("short", call().thinking)

        val both = item(
            "reasoning", "rs",
            "summary" to listOf(mapOf("type" to "summary_text", "text" to "short")),
            "content" to listOf(mapOf("type" to "reasoning_text", "text" to "the long one")),
        )
        answerJson(completed(both, message("a")))
        assertEquals("the long one", call().thinking)

        val events = Events()
        events.add("response.output_item.added", "output_index" to 0, "item" to item("reasoning", "rs", "summary" to emptyList<Any>()))
        events.add("response.reasoning_summary_text.delta", "item_id" to "rs", "output_index" to 0, "summary_index" to 0, "delta" to "short")
        events.add("response.output_item.done", "output_index" to 0, "item" to item("reasoning", "rs", "summary" to listOf(mapOf("type" to "summary_text", "text" to "short"))))
        events.message(1, "a")
        events.end(completed(item("reasoning", "rs", "summary" to listOf(mapOf("type" to "summary_text", "text" to "short"))), message("a")))
        answerStream(events.text())
        val chunks = mutableListOf<StreamChunk>()
        assertEquals("short", call(streaming = true, onChunk = { chunks += it }).thinking)
        assertEquals("short", chunks.mapNotNull { it.thinking }.joinToString(""))
    }

    @Test
    fun `items are read in their order whatever comes first and repeated ids stay apart`() = test {
        val output = arrayOf(
            message("one ", "msg_j"), reasoning("t1", "rs_j"), call("c1", """{"path":"a"}"""),
            reasoning("t2", "rs_j"), message("two", "msg_j"),
        )
        answerJson(completed(*output))
        val whole = call(kwargs = mapOf("native_tools" to listOf(readFile())))

        val events = Events()
        events.message(0, "one ", "msg_j")
        events.reasoning(1, "t1", "rs_j")
        events.call(2, "c1", """{"path":"a"}""")
        events.reasoning(3, "t2", "rs_j")
        events.message(4, "two", "msg_j")
        events.end(completed(*output))
        answerStream(events.text())
        val streamed = call(streaming = true, kwargs = mapOf("native_tools" to listOf(readFile())))

        for (response in listOf(whole, streamed)) {
            assertEquals("one two", response.content)
            assertEquals("t1\n\nt2", response.thinking)
            assertEquals(listOf("c1"), response.nativeToolCalls?.map { it.id })
        }
    }

    // ---- decoding ----

    @Test
    fun `missing deltas are filled in from the final object without doubling anything`() = test {
        val whole = completed(reasoning("thought"), message("full answer"), call("c1", """{"path":"a"}"""))
        val onlyEnd = Events().apply { end(whole) }
        val half = Events().apply {
            add("response.reasoning_text.delta", "item_id" to "rs", "output_index" to 0, "content_index" to 0, "delta" to "thou")
            add("response.output_text.delta", "item_id" to "msg", "output_index" to 1, "content_index" to 0, "delta" to "full")
            end(whole)
        }
        for (events in listOf(onlyEnd, half)) {
            answerStream(events.text())
            val chunks = mutableListOf<StreamChunk>()
            val response = call(streaming = true, onChunk = { chunks += it }, kwargs = mapOf("native_tools" to listOf(readFile())))

            assertEquals("full answer", response.content)
            assertEquals("full answer", chunks.joinToString("") { it.delta })
            assertEquals("thought", response.thinking)
            assertEquals(1, response.nativeToolCalls?.size)
            assertEquals(listOf(7, 3, 5, 12), response.usage.run { listOf(inputTokens, cachedInputTokens, outputTokens, totalTokens) })
            assertEquals(1, chunks.count { it.usage != null }, "usage is reported once")
        }
    }

    @Test
    fun `bytes cut anywhere, CRLF, comments and data in several lines give the same text`() = test {
        val text = "zażółć 🐢 jaźń"
        val crlf = textStream(text).replace("\n", "\r\n")
        val split = Events().apply { message(0, text); end(completed(message(text))) }.text()
            .lines().joinToString("\n") { line ->
                // The data of an event may go on in another line; a line break is white space to JSON.
                if (line.startsWith("data:")) line.replaceFirst(",\"", ",\ndata: \"") else line
            }
        for (stream in listOf(crlf, split)) {
            answer = { exchange, _ ->
                exchange.responseHeaders.add("Content-Type", "text/event-stream")
                exchange.sendResponseHeaders(200, 0)
                (": keep-alive\n\n$stream").toByteArray().forEach {
                    exchange.responseBody.write(it.toInt())
                    exchange.responseBody.flush()
                }
            }
            assertEquals(text, call(streaming = true).content)
        }
    }

    @Test
    fun `an event sent twice counts once`() = test {
        val once = Events().apply { message(0, "abc") }.text()
        val end = Events(100).apply { end(completed(message("abc"))) }.text()
        answerStream(once + once + end)

        assertEquals("abc", call(streaming = true).content)
    }

    @Test
    fun `fragmented calls are put together per item and keep their call_id`() = test {
        val first = """{"path":"a \"q\" \\ żó.kt"}"""
        val second = """{"path":"b"}"""
        val events = Events()
        events.add("response.output_item.added", "output_index" to 0, "item" to call("c1", "", "fc_1", "in_progress"))
        events.add("response.output_item.added", "output_index" to 1, "item" to call("c2", "", "fc_2", "in_progress"))
        for (i in 0 until maxOf(first.length, second.length)) {
            first.getOrNull(i)?.let { events.add("response.function_call_arguments.delta", "item_id" to "fc_1", "output_index" to 0, "delta" to "$it") }
            second.getOrNull(i)?.let { events.add("response.function_call_arguments.delta", "item_id" to "fc_2", "output_index" to 1, "delta" to "$it") }
        }
        events.add("response.function_call_arguments.done", "item_id" to "fc_1", "output_index" to 0, "name" to "read_file", "arguments" to first)
        events.add("response.output_item.done", "output_index" to 0, "item" to call("c1", first, "fc_1"))
        events.add("response.output_item.done", "output_index" to 1, "item" to call("c2", second, "fc_2"))
        events.end(completed(call("c1", first, "fc_1"), call("c2", second, "fc_2")))
        answerStream(events.text())
        val chunks = mutableListOf<StreamChunk>()

        val response = call(streaming = true, onChunk = { chunks += it }, kwargs = mapOf("native_tools" to listOf(readFile())))

        assertEquals("", response.content)
        assertEquals("tool_calls", response.finishReason)
        assertEquals(listOf("c1" to first, "c2" to second), response.nativeToolCalls?.map { it.id to it.argumentsJson })
        val streamed = chunks.mapNotNull { it.toolCallDelta }.groupBy { it.index }
        assertEquals(first, streamed.getValue(0).mapNotNull { it.argumentsDelta }.joinToString(""))
        assertEquals("c2", streamed.getValue(1).firstNotNullOf { it.idDelta })
    }

    @Test
    fun `no call of an answer that is not complete is ever returned`() = test {
        answerJson(incomplete("max_output_tokens", call("c1", """{"path":"a"}"""), call("c2", """{"pa""", status = "incomplete")))
        val cutOff = call(kwargs = mapOf("native_tools" to listOf(readFile())))
        assertEquals("length", cutOff.finishReason)
        assertEquals(emptyList(), cutOff.nativeToolCalls)

        val invalid = mapOf(
            "arguments that are not JSON" to completed(call("c1", """{"path":""")),
            "arguments that are not an object" to completed(call("c1", "[1]")),
            "the same call_id twice" to completed(call("c1", "{}", "f1"), call("c1", "{}", "f2")),
            "no call_id" to completed(item("function_call", "f1", "name" to "read_file", "arguments" to "{}")),
            "an unfinished call" to completed(call("c1", "{}", status = "in_progress")),
        )
        for ((what, body) in invalid) {
            answerJson(body)
            assertFailsWith<RefioError.LLMGenerationFailed>(what) { call(kwargs = mapOf("native_tools" to listOf(readFile()))) }
        }
    }

    @Test
    fun `data that contradicts itself ends the answer`() = test {
        val streams = mapOf(
            "another call_id" to Events().apply {
                add("response.output_item.added", "output_index" to 0, "item" to call("c1", "", "f1", "in_progress"))
                end(completed(call("c2", "{}", "f1")))
            },
            "another text" to Events().apply { message(0, "abc"); end(completed(message("xyz"))) },
            "an item that is gone" to Events().apply { message(0, "a"); message(1, "b", "msg_2"); end(completed(message("a"))) },
            "another response" to Events().apply {
                add("response.created", "response" to mapOf("id" to "resp_other", "status" to "in_progress"))
                end(completed(message("a")))
            },
        )
        for ((what, events) in streams) {
            answerStream(events.text())
            assertFailsWith<RefioError.LLMGenerationFailed>(what) { call(streaming = true) }
        }
        answerStream("data: {not json\n\n")
        assertFailsWith<RefioError.LLMGenerationFailed>("not JSON") { call(streaming = true) }
        answerJson("""{"id":"r","output":[]}""")
        assertFailsWith<RefioError.LLMGenerationFailed>("no status") { call() }
    }

    // ---- failures ----

    @Test
    fun `a refusal keeps its meaning and is never followed by another generation`() = test {
        val refusals = listOf(
            Triple(400, "invalid_request", RefioError.LLMError::class),
            Triple(400, "context_exceeded", RefioError.LLMContextOverflow::class),
            Triple(401, "invalid_api_key", RefioError.LLMAuthentication::class),
            Triple(404, "model_not_found", RefioError.LLMModelNotFound::class),
            Triple(429, "queue_full", RefioError.LLMRateLimit::class),
            Triple(500, "internal", RefioError.LLMGenerationFailed::class),
            Triple(503, "engine_unavailable", RefioError.LLMGenerationFailed::class),
        )
        for (streaming in listOf(false, true)) for ((status, code, type) in refusals) {
            requests.clear()
            answerError(status, code, "synthetic reason")
            val error = assertFailsWith<RefioError>("$status $code") { call(streaming = streaming) }
            assertTrue(type.isInstance(error), "$status $code gave ${error::class.simpleName}")
            assertEquals(listOf("/v1/responses"), requests.map { it.path }, "$status $code")
        }
        answerError(403, "forbidden", "synthetic reason")
        requests.clear()
        assertFailsWith<RefioError> { call() }
        assertEquals(1, requests.size)

        answerError(400, "tools_unsupported", "the chat template does not name tools")
        assertFailsWith<ToolsNotSupportedException> { call(kwargs = mapOf("native_tools" to listOf(readFile()))) }
    }

    @Test
    fun `a failed response, an error event and a cut stream are errors that are not replayed`() = test {
        val failed = mapOf(
            "id" to "resp_1", "object" to "response", "status" to "failed", "output" to emptyList<Any>(),
            "error" to mapOf("code" to "model_load_failed", "message" to "out of memory"),
        )
        val endings = mapOf(
            "out of memory" to Events().apply { message(0, "par"); add("response.failed", "response" to failed) },
            "engine stopped" to Events().apply { message(0, "par"); add("error", "code" to "server_error", "message" to "engine stopped") },
            "connection" to Events().apply { message(0, "par") },
        )
        for ((reason, events) in endings) {
            answerStream(events.text())
            // Without a listener the retry handler has no sign of progress, so the type alone must stop it.
            val error = assertFailsWith<RefioError.LLMGenerationFailed>(reason) { retrying(onChunk = null) }
            assertTrue(error.message.orEmpty().contains(reason), "got: ${error.message}")
            assertEquals(1, requests.size, reason)

            requests.clear()
            assertFailsWith<RefioError.LLMGenerationFailed>(reason) { retrying(onChunk = { }) }
            assertEquals(1, requests.size, reason)
            requests.clear()
        }
        answerJson(gson.toJson(failed))
        assertFailsWith<RefioError.LLMGenerationFailed> { call() }
    }

    @Test
    fun `an event cut in the middle by a lost connection is an error`() = test {
        answer = { exchange, _ ->
            val start = Events().apply { message(0, "par") }.text() + "data: {\"type\":\"response.comp"
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, start.length + 1000L)
            exchange.responseBody.write(start.toByteArray())
            exchange.responseBody.flush()
        }
        assertFailsWith<RefioError.LLMGenerationFailed> { retrying(onChunk = null) }
        assertEquals(1, requests.size)
    }

    @Test
    fun `cancelling closes the connection and frees the daemon for the next request`() = test {
        val clientGone = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        answer = { exchange, _ ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write(Events().apply { message(0, "par") }.text().toByteArray())
            exchange.responseBody.flush()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
            try {
                while (System.nanoTime() < deadline) {
                    exchange.responseBody.write(": keep-alive\n\n".toByteArray())
                    exchange.responseBody.flush()
                    Thread.sleep(20)
                }
            } catch (e: java.io.IOException) {
                clientGone.complete(Unit)
            }
        }
        val job = async(Dispatchers.Default) { call(streaming = true, onChunk = { if (it.delta.isNotEmpty()) started.complete(Unit) }) }
        started.await()
        job.cancelAndJoin()
        clientGone.await()
        assertEquals(1, requests.size)

        answerJson(completed(message("next")))
        assertEquals("next", call().content)
    }

    @Test
    fun `the stop button keeps the text so far and runs no call`() = test {
        val events = Events().apply {
            message(0, "par")
            call(1, "c1", "{}")
            end(completed(message("par"), call("c1", "{}")))
        }
        answerStream(events.text())

        val response = call(
            streaming = true,
            onChunk = { if (it.delta.isNotEmpty()) GlobalMetrics.requestCancellation() },
            kwargs = mapOf("native_tools" to listOf(readFile())),
        )

        assertEquals("cancelled", response.finishReason)
        assertEquals("par", response.content)
        assertEquals(emptyList(), response.nativeToolCalls)
    }

    // ---- older daemons ----

    @Test
    fun `only a missing route leads to Chat Completions and it is remembered`() = test {
        answer = { exchange, request ->
            when (request.path) {
                "/v1/responses" -> exchange.json(404, error("not_found", "There is no such route."))
                else -> exchange.json(200, """{"choices":[{"message":{"role":"assistant","content":"old","reasoning_content":"hm"},"finish_reason":"stop"}]}""")
            }
        }

        repeat(2) {
            val response = call()
            assertEquals("old" to "hm", response.content to response.thinking)
        }
        assertEquals(listOf("/v1/responses", "/v1/chat/completions", "/v1/chat/completions"), requests.map { it.path })
    }

    @Test
    fun `a 404 that does not say the route is missing is an error`() = test {
        answer = { exchange, _ -> exchange.json(404, "<html>proxy: not found</html>") }

        assertFailsWith<RefioError> { call() }

        assertEquals(listOf("/v1/responses"), requests.map { it.path })
    }

    @Test
    fun `the legacy mode asks Chat Completions only`() = test {
        answerJson("""{"choices":[{"message":{"role":"assistant","content":"old"},"finish_reason":"stop"}]}""")

        assertEquals("old", call(config = config(api = "chat_completions")).content)

        assertEquals(listOf("/v1/chat/completions"), requests.map { it.path })
    }

    // ---- through the client ----

    @Test
    fun `thinking is shown live in the session, then hidden, and is in no log`() = test {
        val logged = StringBuffer()
        LogSinkRegistry.register(object : LogSink {
            override fun debug(component: String, message: String) { logged.append(message) }
            override fun info(component: String, message: String) { logged.append(message) }
            override fun warn(component: String, message: String) { logged.append(message) }
            override fun error(component: String, message: String, throwable: Throwable?) { logged.append(message).append(throwable) }
        })
        val sawPreview = CompletableDeferred<Unit>()
        answer = { exchange, _ ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            val stream = thinkingStream("SECRET THOUGHT", "answer")
            val cut = stream.indexOf("event: response.output_item.done")
            exchange.responseBody.write(stream.substring(0, cut).toByteArray())
            exchange.responseBody.flush()
            // The rest is sent only once the preview is on screen: it must not wait for the end.
            runBlocking { withTimeout(15_000) { sawPreview.await() } }
            exchange.responseBody.write(stream.substring(cut).toByteArray())
        }
        val session = SessionStateManager()
        val shown = mutableListOf<String?>()

        val response = LLMClient(config()).complete(
            provider = "infergenic",
            model = "qwen4:35b-a3b",
            messages = listOf(LLMMessage("user", "hi")),
            reasoningEffort = "high",
            stream = true,
            onChunk = { chunk ->
                session.trackLiveThinking(chunk)
                shown += session.liveThinking.value
                if (session.liveThinking.value == "SECRET THOUGHT") sawPreview.complete(Unit)
            },
        )

        assertTrue("SECRET THOUGHT" in shown)
        assertNull(session.liveThinking.value, "hidden once the answer starts")
        assertEquals("answer" to "SECRET THOUGHT", response.content to response.thinking)
        assertNull(response.rawResponse)
        assertTrue(logged.contains("Responses") || logged.contains("Response received"), "the log was read")
        assertFalse(logged.contains("SECRET"), "thinking must not be logged")
    }

    // ---- helpers ----

    private fun test(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) = runBlocking { withTimeout(60_000, block) }

    private suspend fun call(
        messages: List<LLMMessage> = listOf(LLMMessage("user", "hi")),
        systemMessages: List<String> = emptyList(),
        streaming: Boolean = false,
        onChunk: (StreamChunk) -> Unit = {},
        kwargs: Map<String, Any> = emptyMap(),
        config: ConfigService = config(),
    ): LLMResponse = InfergenicAdapter(model = "qwen4:35b-a3b", configService = config, env = { null }, homeDir = null)
        .chat(messages, systemMessages, 64, 0.2, streaming, onChunk.takeIf { streaming }, kwargs)

    private suspend fun retrying(onChunk: ((pl.jclab.refio.core.api.StreamChunk) -> Unit)?) =
        LLMRetryHandler(LLMClient(config())).callWithRetry(
            provider = "infergenic",
            model = "qwen4:35b-a3b",
            messages = listOf(LLMMessage("user", "hi")),
            taskId = "task-1",
            source = "test",
            maxRetries = 3,
            baseDelayMs = 1,
            stream = true,
            onChunk = onChunk,
        )

    private fun config(
        endpoint: String = address,
        key: String? = null,
        api: String = ConfigKeys.PROVIDER_INFERGENIC_API.default,
        effort: String? = null,
        contextSize: Int? = null,
    ): ConfigService {
        val config = mockk<ConfigService>(relaxed = true)
        every { config.get(any(), any(), any(), any()) } returns null
        every { config.get(ConfigKeys.GENERAL_REASONING_EFFORT.key, any(), any(), any()) } returns effort
        every { config.get(ConfigKeys.PROVIDER_INFERGENIC_CONTEXT_SIZE.key, any(), any(), any()) } returns contextSize?.toString()
        every { config.getTyped(any<ConfigKey<Any?>>(), any()) } answers { firstArg<ConfigKey<Any?>>().default }
        every { config.getTyped(ConfigKeys.PROVIDER_INFERGENIC_CONTEXT_SIZE, any()) } returns (contextSize ?: 32768)
        every { config.getTyped(ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT, any()) } returns endpoint
        every { config.getTyped(ConfigKeys.PROVIDER_INFERGENIC_API_KEY, any()) } returns key
        every { config.getTyped(ConfigKeys.PROVIDER_INFERGENIC_API, any()) } returns api
        return config
    }

    private fun answerJson(body: Any) {
        answer = { exchange, _ -> exchange.json(200, body) }
    }

    private fun answerError(status: Int, code: String, message: String, param: String? = null) {
        answer = { exchange, _ -> exchange.json(status, error(code, message, param)) }
    }

    private fun answerStream(events: String) {
        answer = { exchange, _ ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write(events.toByteArray())
        }
    }

    private fun HttpExchange.json(status: Int, body: Any) {
        val bytes = (body as? String ?: gson.toJson(body)).toByteArray()
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.write(bytes)
    }

    private fun error(code: String, message: String, param: String? = null) =
        mapOf("error" to mapOf("message" to message, "type" to "invalid_request_error", "param" to param, "code" to code))

    private fun item(type: String, id: String, vararg fields: Pair<String, Any>): Map<String, Any> =
        mapOf("type" to type, "id" to id, "status" to "completed") + fields

    private fun message(text: String, id: String = "msg") =
        item("message", id, "role" to "assistant", "content" to listOf(mapOf("type" to "output_text", "text" to text)))

    private fun reasoning(text: String, id: String = "rs") =
        item("reasoning", id, "summary" to emptyList<Any>(), "content" to listOf(mapOf("type" to "reasoning_text", "text" to text)))

    private fun call(callId: String, arguments: String, id: String = "fc_$callId", status: String = "completed") =
        item("function_call", id, "call_id" to callId, "name" to "read_file", "arguments" to arguments, "status" to status)

    private fun completed(vararg output: Map<String, Any>): Map<String, Any> = mapOf(
        "id" to "resp_1", "object" to "response", "status" to "completed", "output" to output.toList(),
        "usage" to mapOf(
            "input_tokens" to 7, "input_tokens_details" to mapOf("cached_tokens" to 3),
            "output_tokens" to 5, "output_tokens_details" to mapOf("reasoning_tokens" to 0), "total_tokens" to 12,
        ),
    )

    private fun incomplete(reason: String, vararg output: Map<String, Any>): Map<String, Any> =
        completed(*output) + mapOf("status" to "incomplete", "incomplete_details" to mapOf("reason" to reason))

    private fun textStream(text: String) = Events().apply { message(0, text); end(completed(message(text))) }.text()

    private fun thinkingStream(thought: String, text: String) = Events().apply {
        reasoning(0, thought)
        message(1, text)
        end(completed(reasoning(thought), message(text)))
    }.text()

    /** The events of one answer, in the shape and order the daemon sends them. */
    private inner class Events(private var sequence: Int = 0) {
        private val out = StringBuilder()

        fun add(type: String, vararg fields: Pair<String, Any>) {
            val data = gson.toJson(linkedMapOf<String, Any>("type" to type, "sequence_number" to sequence++) + fields)
            out.append("event: $type\ndata: $data\n\n")
        }

        fun message(index: Int, text: String, id: String = "msg") {
            add("response.output_item.added", "output_index" to index, "item" to item("message", id, "status" to "in_progress", "content" to emptyList<Any>()))
            text.chunked(3).forEach { add("response.output_text.delta", "item_id" to id, "output_index" to index, "content_index" to 0, "delta" to it) }
            add("response.output_text.done", "item_id" to id, "output_index" to index, "content_index" to 0, "text" to text)
            add("response.output_item.done", "output_index" to index, "item" to this@InfergenicResponsesTest.message(text, id))
        }

        fun reasoning(index: Int, text: String, id: String = "rs") {
            add("response.output_item.added", "output_index" to index, "item" to item("reasoning", id, "status" to "in_progress", "summary" to emptyList<Any>()))
            text.chunked(3).forEach { add("response.reasoning_text.delta", "item_id" to id, "output_index" to index, "content_index" to 0, "delta" to it) }
            add("response.reasoning_text.done", "item_id" to id, "output_index" to index, "content_index" to 0, "text" to text)
            add("response.output_item.done", "output_index" to index, "item" to this@InfergenicResponsesTest.reasoning(text, id))
        }

        fun call(index: Int, callId: String, arguments: String) {
            add("response.output_item.added", "output_index" to index, "item" to call(callId, "", status = "in_progress"))
            add("response.function_call_arguments.delta", "item_id" to "fc_$callId", "output_index" to index, "delta" to arguments)
            add("response.output_item.done", "output_index" to index, "item" to call(callId, arguments))
        }

        fun end(response: Map<String, Any>) = add("response.${response["status"]}", "response" to response)

        fun text() = out.toString()
    }

    private fun readFile() = ToolSchema(
        name = "read_file",
        description = "Read a file",
        parametersJsonSchema = mapOf("type" to "object", "properties" to mapOf("path" to mapOf("type" to "string"))),
    )
}
