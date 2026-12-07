package pl.jclab.refio.core.tools.implementations

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult

/**
 * Runs a short list of tool calls in order, in one model call.
 *
 * This class carries the name, description and schema the model sees, plus the pure parsing and
 * `${N}` substitution. The steps themselves are run by the turn's tool executor, which sends each
 * one through the same path as a call the model made directly (mode permissions, approval, profile
 * filter, snapshots, hooks, subtasks), so [execute] is only reached outside an agent turn.
 *
 * READ_ONLY on its own: it is offered in PLAN too and is never more permissive than its steps.
 */
class BatchTool(
    private val enabled: () -> Boolean = { true },
) : Tool {
    override val name = NAME
    override val description = """Run several tool calls one after another in a single call.
Use it when you already know you need several calls: read three files, grep then read what it found, edit a file then run the check.
Each step is {"tool": "<tool name>", "args": {...}} with the same arguments you would give that tool.
In any text inside args, ${'$'}{N} is replaced by the text result of step N (1-based, earlier steps only).
Every step is approved, checked and recorded exactly like a normal call; a step the current mode does not allow is refused.
Stops at the first failed step unless continue_on_error is true. At most $MAX_STEPS steps; batch, invoke_subagent and delegate_to_strong_model cannot be steps."""
    override val mode = ToolMode.READ_ONLY
    override val category = ToolCategory.DATA_PRODUCING
    override val selectionHint =
        "Several calls you already know you need (read 3 files, grep then read); each step is checked like a normal call."

    override val isAvailable: Boolean
        get() = enabled()

    override fun getParameterSchema(): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "steps" to mapOf(
                "type" to "array",
                "minItems" to 1,
                "maxItems" to MAX_STEPS,
                "description" to "The calls to run, in order",
                "items" to mapOf(
                    "type" to "object",
                    "properties" to mapOf(
                        "tool" to mapOf("type" to "string", "description" to "Name of the tool to call"),
                        "args" to mapOf("type" to "object", "description" to "Arguments for that tool; \${N} is the result of step N")
                    ),
                    "required" to listOf("tool", "args")
                )
            ),
            "continue_on_error" to mapOf(
                "type" to "boolean",
                "description" to "Run the remaining steps after a failed one (default false)"
            )
        ),
        "required" to listOf("steps")
    )

    override suspend fun execute(params: Map<String, Any>): ToolResult =
        ToolResult.error("batch runs only inside an agent turn")

    /** One step as the model wrote it; [args] still holds the `${N}` placeholders. */
    data class Step(val tool: String, val args: JsonObject)

    data class Request(val steps: List<Step>, val continueOnError: Boolean)

    companion object {
        const val NAME = "batch"
        const val MAX_STEPS = 10

        /** Output shown for one step in the batch result, at most. */
        const val STEP_OUTPUT_MAX_CHARS = 4_000

        /** Output of all steps together in the batch result, at most. */
        const val TOTAL_OUTPUT_MAX_CHARS = 16_000

        private val PLACEHOLDER = Regex("""\$\{(\d+)}""")

        /**
         * The steps of a batch call, or an error message the model can act on. Accepts `steps` and
         * `args` given as JSON text, which some models send instead of nested objects.
         */
        fun parse(argumentsJson: String): Result<Request> = runCatching {
            val root = parseObject(JsonParser.parseString(argumentsJson.ifBlank { "{}" }))
                ?: throw IllegalArgumentException("batch arguments must be a JSON object")
            val stepsElement = root.get("steps")?.let(::unwrapText)
            val steps = stepsElement?.takeIf { it.isJsonArray }?.asJsonArray
                ?: throw IllegalArgumentException("Parameter 'steps' is required: a list of {\"tool\": ..., \"args\": {...}}")
            if (steps.size() == 0) {
                throw IllegalArgumentException("Parameter 'steps' is empty; give at least one step")
            }
            if (steps.size() > MAX_STEPS) {
                throw IllegalArgumentException("Too many steps (${steps.size()}); at most $MAX_STEPS are allowed")
            }
            val parsed = steps.mapIndexed { index, element ->
                val step = parseObject(element)
                    ?: throw IllegalArgumentException("Step ${index + 1} must be an object {\"tool\": ..., \"args\": {...}}")
                val tool = step.get("tool")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                if (tool.isNullOrEmpty()) {
                    throw IllegalArgumentException("Step ${index + 1} has no 'tool'")
                }
                val argsElement = step.get("args")
                val args = when {
                    argsElement == null || argsElement.isJsonNull -> JsonObject()
                    else -> parseObject(argsElement)
                        ?: throw IllegalArgumentException("Step ${index + 1}: 'args' must be an object")
                }
                Step(tool, args)
            }
            val continueOnError = root.get("continue_on_error")
                ?.takeIf { it.isJsonPrimitive }
                ?.asJsonPrimitive
                ?.let { if (it.isBoolean) it.asBoolean else it.asString.trim().equals("true", ignoreCase = true) }
                ?: false
            Request(parsed, continueOnError)
        }

        /**
         * [args] with every `${N}` in its text values replaced by [results][N], as JSON text.
         * A reference to step [currentStep] or a later one, or to a step with no result, fails.
         */
        fun substitute(args: JsonObject, results: Map<Int, String>, currentStep: Int): Result<String> = runCatching {
            substituteElement(args, results, currentStep).toString()
        }

        private fun substituteElement(element: JsonElement, results: Map<Int, String>, currentStep: Int): JsonElement =
            when {
                element.isJsonObject -> JsonObject().also { copy ->
                    element.asJsonObject.entrySet().forEach { (key, value) ->
                        copy.add(key, substituteElement(value, results, currentStep))
                    }
                }
                element.isJsonArray -> JsonArray().also { copy ->
                    element.asJsonArray.forEach { copy.add(substituteElement(it, results, currentStep)) }
                }
                element.isJsonPrimitive && element.asJsonPrimitive.isString ->
                    JsonPrimitive(substituteText(element.asString, results, currentStep))
                else -> element
            }

        private fun substituteText(text: String, results: Map<Int, String>, currentStep: Int): String =
            PLACEHOLDER.replace(text) { match ->
                val referenced = match.groupValues[1].toIntOrNull() ?: 0
                when {
                    referenced < 1 || referenced >= currentStep -> throw IllegalArgumentException(
                        "\${$referenced} does not name an earlier step (this is step $currentStep)"
                    )
                    else -> results[referenced] ?: throw IllegalArgumentException(
                        "\${$referenced} refers to step $referenced, which has no result because it did not succeed"
                    )
                }
            }

        private fun unwrapText(element: JsonElement): JsonElement =
            if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
                runCatching { JsonParser.parseString(element.asString) }.getOrDefault(element)
            } else {
                element
            }

        private fun parseObject(element: JsonElement): JsonObject? =
            unwrapText(element).takeIf { it.isJsonObject }?.asJsonObject
    }
}
