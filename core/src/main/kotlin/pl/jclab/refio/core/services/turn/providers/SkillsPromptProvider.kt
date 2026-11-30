package pl.jclab.refio.core.services.turn.providers

import pl.jclab.refio.core.services.turn.PromptBuildContext
import pl.jclab.refio.core.services.turn.PromptSectionProvider
import pl.jclab.refio.core.skills.SkillRegistry

/**
 * Lists the available skills (name and description only) so the model knows when to load one with
 * the `skill` tool. The bodies stay out of the prompt until a skill is needed.
 */
class SkillsPromptProvider(
    private val registry: SkillRegistry,
) : PromptSectionProvider {

    override suspend fun build(context: PromptBuildContext): String? {
        val skills = registry.list()
        if (skills.isEmpty()) return null
        val lines = mutableListOf<String>()
        var used = 0
        for (skill in skills.take(MAX_ENTRIES)) {
            val line = "- ${skill.name}: ${skill.description.take(MAX_DESCRIPTION_CHARS)}"
            if (used + line.length > MAX_CHARS) break
            lines += line
            used += line.length + 1
        }
        val omitted = skills.size - lines.size
        val more = if (omitted > 0) "\n($omitted more not listed; the skill tool lists all names)" else ""
        return "<SKILLS>\n" +
            "Skills are instructions for specific kinds of work. When a task matches one, call the skill tool with its name to load it before you start.\n" +
            lines.joinToString("\n") + more +
            "\n</SKILLS>"
    }

    companion object {
        private const val MAX_ENTRIES = 40
        private const val MAX_CHARS = 3000
        private const val MAX_DESCRIPTION_CHARS = 300
    }
}
