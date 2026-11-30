package pl.jclab.refio.core.skills

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.api.models.SlashPrompt
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.prompts.PromptInputProcessor
import pl.jclab.refio.core.services.turn.PromptBuildContext
import pl.jclab.refio.core.services.turn.providers.SkillsPromptProvider
import pl.jclab.refio.core.tools.implementations.SkillTool
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkillRegistryTest {

    @TempDir
    lateinit var project: Path

    @TempDir
    lateinit var home: Path

    private val userSkills: Path get() = home.resolve("skills")

    private fun registry() = SkillRegistry(project, userSkillsDir = { userSkills }, ttlMs = 0)

    private fun writeSkill(root: Path, folder: String, frontmatter: String, body: String = "Do the thing.") {
        val dir = root.resolve(folder)
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("SKILL.md"), "---\n$frontmatter\n---\n\n$body\n")
    }

    @Test
    fun `skills are found in all four places`() {
        writeSkill(project.resolve(".refio/skills"), "a", "description: from refio")
        writeSkill(project.resolve(".claude/skills"), "b", "description: from claude")
        writeSkill(project.resolve(".agents/skills"), "c", "description: from agents")
        writeSkill(userSkills, "d", "description: from user")

        assertEquals(listOf("a", "b", "c", "d"), registry().list().map { it.name })
    }

    @Test
    fun `a project skill hides the user skill of the same name, in the order refio, claude, agents, user`() {
        writeSkill(userSkills, "deploy", "description: user version")
        writeSkill(project.resolve(".agents/skills"), "deploy", "description: agents version")
        writeSkill(project.resolve(".claude/skills"), "deploy", "description: claude version")
        assertEquals("claude version", registry().get("deploy")?.description)

        writeSkill(project.resolve(".refio/skills"), "deploy", "description: refio version")
        assertEquals("refio version", registry().get("deploy")?.description)
        assertEquals(1, registry().list().size)
    }

    @Test
    fun `name defaults to the folder and the frontmatter name wins over it`() {
        writeSkill(userSkills, "folder-name", "description: no name")
        writeSkill(userSkills, "other-folder", "name: release-notes\ndescription: named")

        assertEquals(listOf("folder-name", "release-notes"), registry().list().map { it.name })
        assertEquals(userSkills.resolve("other-folder").toAbsolutePath().normalize(), registry().get("release-notes")?.directory)
    }

    @Test
    fun `a skill with invalid YAML or without description is skipped and the others still load`() {
        writeSkill(userSkills, "broken-yaml", "description: [unclosed")
        writeSkill(userSkills, "no-description", "name: no-description")
        Files.createDirectories(userSkills.resolve("no-frontmatter"))
        Files.writeString(userSkills.resolve("no-frontmatter/SKILL.md"), "Just text\n")
        writeSkill(userSkills, "good", "description: works")

        assertEquals(listOf("good"), registry().list().map { it.name })
    }

    @Test
    fun `skill tool returns the body, the directory and the files next to SKILL md`() = runBlocking {
        writeSkill(project.resolve(".refio/skills"), "pdf", "description: Fill PDF forms", body = "Run scripts/fill.py first.")
        val dir = project.resolve(".refio/skills/pdf")
        Files.createDirectories(dir.resolve("scripts"))
        Files.writeString(dir.resolve("scripts/fill.py"), "print(1)")
        Files.writeString(dir.resolve("reference.md"), "ref")

        val result = SkillTool(registry()).execute(mapOf("name" to "pdf"))

        assertTrue(result.success, result.error)
        val output = result.output!!
        assertTrue(output.contains("Run scripts/fill.py first."))
        assertTrue(output.contains("Directory: ${dir.toAbsolutePath().normalize()}"))
        assertTrue(output.contains("- reference.md"))
        assertTrue(output.contains("- scripts/fill.py"))
        assertFalse(output.contains("- SKILL.md"))
    }

    @Test
    fun `skill tool with an unknown name lists the available ones`() = runBlocking {
        writeSkill(userSkills, "alpha", "description: a")
        writeSkill(userSkills, "beta", "description: b")

        val result = SkillTool(registry()).execute(mapOf("name" to "gamma"))

        assertFalse(result.success)
        assertTrue(result.error!!.contains("alpha, beta"))
    }

    @Test
    fun `slash name expands to the skill body with its directory, and prompts and commands keep their names`() {
        writeSkill(userSkills, "review", "description: Review code", body = "Check every changed file.")
        writeSkill(userSkills, "explain", "description: Skill that clashes with a prompt", body = "skill body")
        writeSkill(userSkills, "memory", "description: Skill that clashes with a command", body = "skill body")
        val prompt = SlashPrompt(id = "p", name = "explain", description = "Explain", template = "Explain this code")

        val prompts = PromptInputProcessor.withSkills(listOf(prompt), registry().list(), PromptInputProcessor.CONTROL_COMMANDS)

        val review = PromptInputProcessor.expandSlashPrompts("/review the login flow", prompts)
        assertTrue(review.contains("Check every changed file."))
        assertTrue(review.contains(userSkills.resolve("review").toAbsolutePath().normalize().toString()))
        assertTrue(review.endsWith(" the login flow"))
        assertEquals("Explain this code", PromptInputProcessor.expandSlashPrompts("/explain", prompts))
        assertNull(prompts.firstOrNull { it.name == "memory" })
    }

    @Test
    fun `prompt section lists names and descriptions only when a skill exists`() = runBlocking {
        val context = PromptBuildContext("t", TaskMode.PLAN, 1, 10, 0, null)
        assertNull(SkillsPromptProvider(registry()).build(context))

        writeSkill(userSkills, "review", "description: Review code", body = "SECRET BODY")
        val section = SkillsPromptProvider(registry()).build(context)

        assertNotNull(section)
        assertTrue(section.contains("- review: Review code"))
        assertTrue(section.contains("skill tool"))
        assertFalse(section.contains("SECRET BODY"))
    }
}
