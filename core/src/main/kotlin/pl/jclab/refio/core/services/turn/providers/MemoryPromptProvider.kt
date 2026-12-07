package pl.jclab.refio.core.services.turn.providers

import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.services.memory.MemoryScope
import pl.jclab.refio.core.services.memory.ProjectMemoryStore
import pl.jclab.refio.core.services.turn.PromptBuildContext
import pl.jclab.refio.core.services.turn.PromptSectionProvider

/**
 * Puts the project and user memory files into the system prompt, read from disk on every turn so
 * an entry written in one session is seen by the next. Each file is capped at [maxChars]; a longer
 * file keeps its newest end, because entries are appended at the bottom.
 */
class MemoryPromptProvider(
    private val store: ProjectMemoryStore,
    private val enabled: () -> Boolean,
    private val maxChars: () -> Int,
) : PromptSectionProvider {

    override suspend fun build(context: PromptBuildContext): String? {
        if (!enabled()) return null
        val limit = maxChars()
        val parts = MemoryScope.entries.mapNotNull { scope ->
            val content = store.read(scope)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val label = if (scope == MemoryScope.PROJECT) "Project memory" else "User memory"
            "## $label (${store.path(scope)})\n${capNewest(content, limit)}"
        }
        if (parts.isEmpty()) return null
        val header = if (context.mode == TaskMode.AGENT) {
            "Durable notes kept between sessions. Follow them. Change them with the project_memory tool."
        } else {
            "Durable notes kept between sessions. Follow them."
        }
        return "<PROJECT_MEMORY>\n$header\n\n${parts.joinToString("\n\n")}\n</PROJECT_MEMORY>"
    }

    companion object {
        /** The last [limit] characters of [content], started at a whole line, with a note that the start was cut. */
        internal fun capNewest(content: String, limit: Int): String {
            if (content.length <= limit) return content
            val tail = content.takeLast(limit)
            val startsAtLine = content[content.length - limit - 1] == '\n'
            val lineStart = tail.indexOf('\n')
            val kept = if (!startsAtLine && lineStart in 0 until tail.length - 1) tail.substring(lineStart + 1) else tail
            return "[older entries cut: showing the last ${kept.length} of ${content.length} characters]\n$kept"
        }
    }
}
