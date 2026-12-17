package pl.jclab.refio.core.tools.implementations

import pl.jclab.refio.core.services.SessionSearchService
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult

/**
 * Searches what the user and the model said in earlier sessions of the current project, so the
 * model can find how something was done before. Read-only: on in PLAN and AGENT.
 */
class SessionSearchTool(private val service: SessionSearchService) : Tool {
    override val name = "session_search"
    override val description = """Search the conversations of earlier sessions of this project by words.
Use it when you are looking for how something was done, decided or fixed in an earlier session of this project ("how did we fix X last time").
Every word of the query must occur in a message; words are matched literally. Searches what the user and the assistant wrote, not tool output; the current session is left out.
Returns up to ${SessionSearchService.MAX_HITS} matches, each with the session name, its id, the date, who wrote it and the matching passage."""
    override val mode = ToolMode.READ_ONLY
    override val category = ToolCategory.DATA_PRODUCING
    override val selectionHint =
        "Find how something was done or decided in an earlier session of this project."

    override fun getParameterSchema(): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "query" to mapOf(
                "type" to "string",
                "description" to "Words to find, e.g. \"gradle wrapper fails\"",
            ),
            "limit" to mapOf(
                "type" to "integer",
                "description" to "Most matches to return, 1 to ${SessionSearchService.MAX_HITS} (default ${SessionSearchService.MAX_HITS})",
            ),
        ),
        "required" to listOf("query"),
    )

    override suspend fun execute(params: Map<String, Any>): ToolResult {
        val query = params["query"]?.toString()?.trim().orEmpty()
        if (query.isEmpty()) return ToolResult.error("query is required: the words to find")
        val limit = when (val raw = params["limit"]) {
            null -> SessionSearchService.MAX_HITS
            else -> parseLimit(raw)
                ?: return ToolResult.error("limit must be a whole number from 1 to ${SessionSearchService.MAX_HITS}, got '$raw'")
        }
        // The turn loop passes the task id to every tool as "taskId", and as the internal key to system tools.
        val taskId = (params[ToolInternalParams.TASK_ID] ?: params["taskId"]) as? String
            ?: return ToolResult.error("session_search needs a current session to know the project")
        val projectId = service.projectIdOfTask(taskId)
            ?: return ToolResult.error("The current session is not stored, so its project is unknown")
        val hits = service.search(projectId, query, excludeTaskId = taskId, limit = limit)
        return ToolResult.success(SessionSearchService.format(query, hits), metadata = mapOf("matches" to hits.size))
    }

    /** A positive whole number from a JSON number or a string; null for anything else. */
    private fun parseLimit(raw: Any): Int? {
        val value = when (raw) {
            is Int -> raw
            is Long -> raw.toInt().takeIf { it.toLong() == raw }
            is Number -> raw.toDouble().takeIf { it % 1.0 == 0.0 && it <= Int.MAX_VALUE }?.toInt()
            else -> raw.toString().trim().toIntOrNull()
        }
        return value?.takeIf { it >= 1 }
    }
}
