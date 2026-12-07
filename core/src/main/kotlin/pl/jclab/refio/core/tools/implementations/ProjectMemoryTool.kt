package pl.jclab.refio.core.tools.implementations

import pl.jclab.refio.core.services.memory.MemoryScope
import pl.jclab.refio.core.services.memory.ProjectMemoryStore
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult

/**
 * Reads and changes the memory files that are put into the prompt of every later session
 * (`<project>/.refio/memory.md` and `memory.md` in the Refio home).
 *
 * WRITE mode, so it is offered in AGENT and not in PLAN or CHAT.
 */
class ProjectMemoryTool(
    private val store: ProjectMemoryStore,
    private val enabled: () -> Boolean = { true },
) : Tool {
    override val name = "project_memory"
    override val description = """Keep durable notes that are shown to you at the start of every later session.
Use it for facts the user would otherwise have to repeat: build and test commands, project conventions, user preferences, decisions the user asked you to remember.
Do NOT use it for task progress, plans or findings of the current task (use tasks / memory for those).
Actions: read (show the file), add (append one short line), remove (delete every line containing the given text).
Scope: project (default, <project>/.refio/memory.md) or user (the user's own file, shared by all projects)."""
    override val mode = ToolMode.WRITE
    override val category = ToolCategory.SYSTEM
    override val selectionHint =
        "Remember a durable fact for later sessions (build command, convention, preference); not task progress."

    override fun getParameterSchema(): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "action" to mapOf(
                "type" to "string",
                "enum" to listOf("read", "add", "remove"),
                "description" to "read, add or remove"
            ),
            "text" to mapOf(
                "type" to "string",
                "description" to "For add: the fact, one short sentence. For remove: exact text contained in the lines to delete."
            ),
            "scope" to mapOf(
                "type" to "string",
                "enum" to listOf("project", "user"),
                "description" to "project (default) or user"
            )
        ),
        "required" to listOf("action")
    )

    override suspend fun execute(params: Map<String, Any>): ToolResult {
        if (!enabled()) {
            return ToolResult.error("Memory is turned off (memory.enabled=false)")
        }
        val scope = MemoryScope.parse(params["scope"]?.toString())
            ?: return ToolResult.error("Unknown scope '${params["scope"]}'. Use project or user.")
        val text = params["text"]?.toString()?.trim().orEmpty()
        return try {
            when (params["action"]?.toString()?.trim()?.lowercase()) {
                "read" -> {
                    val path = store.path(scope)
                        ?: return ToolResult.error("No project is open, so there is no project memory")
                    val content = store.read(scope)?.trim()
                    ToolResult.success(if (content.isNullOrEmpty()) "$path is empty" else "$path\n$content")
                }
                "add" -> {
                    if (text.isEmpty()) return ToolResult.error("Parameter 'text' is required for add")
                    val path = store.add(scope, text)
                    ToolResult.success("Added to $path")
                }
                "remove" -> {
                    if (text.isEmpty()) return ToolResult.error("Parameter 'text' is required for remove")
                    val removed = store.remove(scope, text)
                    ToolResult.success("Removed $removed line(s) containing \"$text\" from ${store.path(scope)}")
                }
                else -> ToolResult.error("Unknown action '${params["action"]}'. Use read, add or remove.")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult.error("Memory ${params["action"]} failed: ${e.message}")
        }
    }
}
