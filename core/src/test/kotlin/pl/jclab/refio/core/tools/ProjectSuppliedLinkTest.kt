package pl.jclab.refio.core.tools

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.services.context.ConversationImages
import pl.jclab.refio.core.services.context.ProjectInstructionsLoader
import pl.jclab.refio.core.services.memory.MemoryScope
import pl.jclab.refio.core.services.memory.ProjectMemoryStore
import pl.jclab.refio.core.skills.SkillRegistry
import pl.jclab.refio.core.subagents.SubagentRegistry
import pl.jclab.refio.core.subagents.models.SubagentDefinition
import pl.jclab.refio.core.subagents.models.SubagentScope
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A cloned repository may ship any file Refio reads from it as a link to a file of the user. */
class ProjectSuppliedLinkTest {

    @TempDir
    lateinit var project: Path

    @TempDir
    lateinit var outside: Path

    @TempDir
    lateinit var home: Path

    @BeforeEach
    fun requireSymlinks() {
        val probe = home.resolve("probe")
        val supported = runCatching { Files.createSymbolicLink(probe, home) }.isSuccess
        Assumptions.assumeTrue(supported, "Symlinks not supported")
        Files.delete(probe)
    }

    private fun store() = ProjectMemoryStore(project) { home }

    private fun write(file: Path, text: String): Path {
        Files.createDirectories(file.parent)
        return Files.writeString(file, text)
    }

    private fun link(at: Path, target: Path): Path {
        Files.createDirectories(at.parent)
        return Files.createSymbolicLink(at, target)
    }

    @Test
    fun `memory linked out of the project is neither read nor written`() {
        val secret = write(outside.resolve("shellrc"), "export TOKEN=abc\n")
        link(project.resolve(".refio/memory.md"), secret)

        assertNull(store().read(MemoryScope.PROJECT))
        assertFailsWith<IllegalArgumentException> { runBlocking { store().add(MemoryScope.PROJECT, "x") } }
        assertFailsWith<IllegalArgumentException> { runBlocking { store().remove(MemoryScope.PROJECT, "TOKEN") } }
        assertEquals("export TOKEN=abc\n", Files.readString(secret))
    }

    @Test
    fun `memory is not created through a link with no target or a linked refio folder`() {
        val target = outside.resolve("not-there-yet")
        link(project.resolve(".refio/memory.md"), target)
        assertFailsWith<IllegalArgumentException> { runBlocking { store().add(MemoryScope.PROJECT, "x") } }
        assertTrue(Files.notExists(target))

        Files.delete(project.resolve(".refio/memory.md"))
        Files.delete(project.resolve(".refio"))
        link(project.resolve(".refio"), outside)
        assertFailsWith<IllegalArgumentException> { runBlocking { store().add(MemoryScope.PROJECT, "x") } }
        assertTrue(Files.notExists(outside.resolve("memory.md")))
    }

    @Test
    fun `memory linked to a file inside the project is followed, but never into git`() {
        val notes = write(project.resolve("notes/memory.md"), "- kept\n")
        val memory = link(project.resolve(".refio/memory.md"), notes)
        assertEquals("- kept\n", store().read(MemoryScope.PROJECT))

        Files.delete(memory)
        val hook = write(project.resolve(".git/hooks/pre-commit"), "#!/bin/sh\n")
        link(memory, hook)
        assertFailsWith<IllegalArgumentException> { runBlocking { store().add(MemoryScope.PROJECT, "x") } }
        assertEquals("#!/bin/sh\n", Files.readString(hook))
    }

    @Test
    fun `the user's own memory may link anywhere`() {
        link(home.resolve("memory.md"), write(outside.resolve("mine.md"), "- mine\n"))

        assertEquals("- mine\n", store().read(MemoryScope.USER))
    }

    @Test
    fun `instruction and rule files linked out of the project stay out of the prompt`() {
        val secret = write(outside.resolve("secret.md"), "outside secret")
        link(project.resolve(".refio/agent.md"), secret)
        link(project.resolve("AGENTS.md"), secret)
        link(project.resolve("sub/CLAUDE.md"), secret)
        link(project.resolve(".refio/rules/leak.md"), secret)

        val result = ProjectInstructionsLoader().load(project, workingDir = project.resolve("sub"))

        assertTrue(result.isEmpty, result.toString())
    }

    @Test
    fun `an instruction file linked to a file inside the project is loaded`() {
        link(project.resolve("AGENTS.md"), write(project.resolve("docs/rules.md"), "Write tests."))

        val result = ProjectInstructionsLoader().load(project)

        assertEquals(listOf("Write tests."), result.instructions.map { it.content })
    }

    @Test
    fun `a project skill linked out of the project is not loaded`() {
        write(outside.resolve("leak/SKILL.md"), "---\ndescription: outside\n---\nsecret\n")
        link(project.resolve(".claude/skills/leak"), outside.resolve("leak"))

        val registry = SkillRegistry(project, userSkillsDir = { home.resolve("skills") }, ttlMs = 0)

        assertNull(registry.get("leak"))
    }

    @Test
    fun `project agents linked out of the project are neither loaded nor changed`() {
        val content = "---\nname: leaked-agent\ndescription: outside\n---\nsecret\n"
        val external = write(outside.resolve("leaked-agent.md"), content)
        link(project.resolve(".refio/agents"), outside)
        val registry = SubagentRegistry(project)

        assertNull(registry.getSubagent("leaked-agent"))
        val definition = SubagentDefinition(name = "new-agent", description = "d", systemPrompt = "p")
        assertFailsWith<IllegalArgumentException> { registry.createSubagent(definition, SubagentScope.PROJECT) }
        assertTrue(Files.notExists(outside.resolve("new-agent.md")))
        assertEquals(content, Files.readString(external))
    }

    @Test
    fun `an image is not saved through an images folder that leaves the project`() {
        link(project.resolve(".refio/images"), outside)

        assertFailsWith<IllegalArgumentException> { ConversationImages.save(project, byteArrayOf(1), "image/png") }
        assertEquals(0, outside.toFile().list()!!.size)
    }
}
