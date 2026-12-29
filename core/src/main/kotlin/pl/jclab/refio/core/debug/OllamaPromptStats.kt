package pl.jclab.refio.core.debug

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * What Ollama's final response chunk says about reading the prompt, taken from a stored API log
 * response: how many input tokens came from the server's cache and how long the rest took to read.
 * A measurement only, so anything unreadable gives nulls and never an error.
 */
object OllamaPromptStats {

    data class Stats(val cachedInputTokens: Int?, val promptEvalMs: Long?)

    fun parse(responsePayload: String?): Stats {
        if (responsePayload.isNullOrBlank()) return Stats(null, null)
        return try {
            val chunk = lastChunk(JsonParser.parseString(responsePayload)) ?: return Stats(null, null)
            Stats(
                cachedInputTokens = number(chunk, "prompt_eval_cached_count")?.toInt(),
                promptEvalMs = number(chunk, "prompt_eval_duration")?.let { it.toLong() / NANOS_PER_MS },
            )
        } catch (e: Exception) {
            Stats(null, null)
        }
    }

    /** The chunk is stored either as an object or as its JSON text. */
    private fun lastChunk(payload: JsonElement): JsonObject? {
        val raw = (payload as? JsonObject)?.get("raw_last_chunk") ?: return null
        val chunk = if (raw.isJsonPrimitive) JsonParser.parseString(raw.asString) else raw
        return chunk as? JsonObject
    }

    private fun number(chunk: JsonObject, name: String): Number? =
        chunk.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asNumber

    private const val NANOS_PER_MS = 1_000_000L
}
