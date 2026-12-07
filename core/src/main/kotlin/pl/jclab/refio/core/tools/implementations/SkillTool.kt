package pl.jclab.refio.core.tools.implementations

import pl.jclab.refio.core.skills.SkillDefinition
import pl.jclab.refio.core.skills.SkillRegistry
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile

/**
 * Loads a skill: its instructions, its directory and the files next to SKILL.md, so the model can
 * read or run them with the usual tools.
 */
class SkillTool(
    private val registry: SkillRegistry,
) : Tool {
    override val name = "skill"
    override val description = """Load a skill by name: returns its instructions, its directory and the files in it.
Call it before doing work that matches a skill listed in the SKILLS section, then follow the instructions."""
    override val mode = ToolMode.READ_ONLY
    override val category = ToolCategory.DATA_PRODUCING
    override val selectionHint = "Load the instructions of a listed skill before doing the work it covers."

    override fun getParameterSchema(): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "name" to mapOf(
                "type" to "string",
                "description" to "Skill name as listed in the SKILLS section"
            )
        ),
        "required" to listOf("name")
    )

    override suspend fun execute(params: Map<String, Any>): ToolResult {
        val name = params["name"]?.toString()?.trim()?.removePrefix("/").orEmpty()
        if (name.isEmpty()) return ToolResult.error("Parameter 'name' is required")
        val skill = registry.get(name)
            ?: return ToolResult.error(
                "Unknown skill '$name'. Available: " +
                    registry.list().joinToString(", ") { it.name }.ifEmpty { "(none)" }
            )
        return ToolResult.success(render(skill), metadata = mapOf("skillDirectory" to skill.directory.toString()))
    }

    private fun render(skill: SkillDefinition): String = buildString {
        append("Skill: ").append(skill.name).append('\n')
        append("Directory: ").append(skill.directory).append('\n')
        val files = otherFiles(skill.directory)
        if (files.isNotEmpty()) {
            append("Files (relative to the directory):\n")
            files.forEach { append("- ").append(it).append('\n') }
        }
        append('\n')
        append(skill.body.take(MAX_BODY_CHARS))
        if (skill.body.length > MAX_BODY_CHARS) {
            append("\n[cut at $MAX_BODY_CHARS characters; read the rest from ${skill.directory.resolve(SkillRegistry.SKILL_FILE)}]")
        }
    }

    companion object {
        private const val MAX_FILES = 50
        private const val MAX_DEPTH = 4
        private const val MAX_BODY_CHARS = 40_000

        /** Files in [directory] other than SKILL.md, as sorted relative paths with `/`, capped at [MAX_FILES]. */
        internal fun otherFiles(directory: Path): List<String> = runCatching {
            Files.walk(directory, MAX_DEPTH).use { stream ->
                stream.filter { it.isRegularFile() }
                    .map { directory.relativize(it).toString().replace('\\', '/') }
                    .filter { it != SkillRegistry.SKILL_FILE }
                    .sorted()
                    .limit((MAX_FILES + 1).toLong())
                    .toList()
            }
        }.getOrDefault(emptyList()).let { files ->
            if (files.size > MAX_FILES) files.take(MAX_FILES) + "... (more files not listed)" else files
        }
    }
}
