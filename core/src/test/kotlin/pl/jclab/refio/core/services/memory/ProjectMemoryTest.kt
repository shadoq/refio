package pl.jclab.refio.core.services.memory

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.repositories.ConfigRepository
import pl.jclab.refio.core.services.ToolPermissionsService
import pl.jclab.refio.core.services.turn.PromptBuildContext
import pl.jclab.refio.core.services.turn.providers.MemoryPromptProvider
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.implementations.ProjectMemoryTool
import pl.jclab.refio.core.tools.implementations.SkillTool
import pl.jclab.refio.core.skills.SkillRegistry
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectMemoryTest {

    @TempDir
    lateinit var project: Path

    @TempDir
    lateinit var home: Path

    private fun store() = ProjectMemoryStore(project) { home }

    private fun provider(store: ProjectMemoryStore, maxChars: Int = 4000, enabled: Boolean = true) =
        MemoryPromptProvider(store, enabled = { enabled }, maxChars = { maxChars })

    private fun context(mode: TaskMode = TaskMode.AGENT) = PromptBuildContext(
        taskId = "t1",
        mode = mode,
        iteration = 1,
        maxIterations = 10,
        writeToolsExecutedInTurn = 0,
        profileOverrides = null,
    )

    @Test
    fun `a fact added by the tool in one session is in the prompt of the next session`() = runBlocking {
        val result = ProjectMemoryTool(store()).execute(mapOf("action" to "add", "text" to "Build with ./gradlew build"))
        assertTrue(result.success, result.error)
        assertTrue(Files.isRegularFile(project.resolve(".refio/memory.md")), ".refio is created when missing")

        // A new store stands for the next session: nothing is carried in memory between them.
        val section = provider(store()).build(context())

        assertNotNull(section)
        assertTrue(section.startsWith("<PROJECT_MEMORY>"))
        assertTrue(section.contains("- Build with ./gradlew build (${LocalDate.now()})"))
    }

    @Test
    fun `the prompt shows the project and the user file each labeled with its path`() = runBlocking {
        val store = store()
        store.add(MemoryScope.PROJECT, "Use JUnit 5")
        store.add(MemoryScope.USER, "Answer in Polish")

        val section = provider(store).build(context())!!

        assertTrue(section.contains("## Project memory (${project.resolve(".refio/memory.md")})"))
        assertTrue(section.contains("## User memory (${home.resolve("memory.md")})"))
        assertTrue(section.indexOf("Use JUnit 5") < section.indexOf("Answer in Polish"))
    }

    @Test
    fun `a file over the limit keeps its newest entries and says it was cut`() = runBlocking {
        val file = project.resolve(".refio/memory.md")
        Files.createDirectories(file.parent)
        Files.writeString(file, (1..100).joinToString("\n") { "- old fact number $it" } + "\n- newest fact\n")

        val section = provider(store(), maxChars = 200).build(context())!!

        assertTrue(section.contains("newest fact"))
        assertFalse(section.contains("old fact number 1\n"), "the oldest entries are cut")
        assertTrue(section.contains("[older entries cut"))
        val body = section.substringAfter("[older entries cut").substringAfter("\n").substringBefore("\n</PROJECT_MEMORY>")
        assertTrue(body.length <= 200)
        assertTrue(body.startsWith("- "), "the cut starts at a whole line")
    }

    @Test
    fun `no section when memory is turned off or both files are empty`() = runBlocking {
        val store = store()
        assertNull(provider(store).build(context()))
        store.add(MemoryScope.PROJECT, "fact")
        assertNull(provider(store, enabled = false).build(context()))
    }

    @Test
    fun `remove deletes every line containing the text and reports the count`() = runBlocking {
        val tool = ProjectMemoryTool(store())
        tool.execute(mapOf("action" to "add", "text" to "Run tests with make test"))
        tool.execute(mapOf("action" to "add", "text" to "Prefer make test over pytest"))
        tool.execute(mapOf("action" to "add", "text" to "Use tabs"))

        val removed = tool.execute(mapOf("action" to "remove", "text" to "make test"))

        assertTrue(removed.success)
        assertTrue(removed.output!!.startsWith("Removed 2 line(s)"))
        val left = Files.readString(project.resolve(".refio/memory.md"))
        assertFalse(left.contains("make test"))
        assertTrue(left.contains("Use tabs"))
    }

    @Test
    fun `user scope writes to the file in the Refio home`() = runBlocking {
        val tool = ProjectMemoryTool(store())
        assertTrue(tool.execute(mapOf("action" to "add", "text" to "Short answers", "scope" to "user")).success)

        val read = tool.execute(mapOf("action" to "read", "scope" to "user"))

        assertTrue(read.output!!.contains("Short answers"))
        assertFalse(Files.exists(project.resolve(".refio/memory.md")))
    }

    @Test
    fun `an unknown scope or action is an error, not a write`() = runBlocking {
        val tool = ProjectMemoryTool(store())
        assertFalse(tool.execute(mapOf("action" to "add", "text" to "x", "scope" to "team")).success)
        assertFalse(tool.execute(mapOf("action" to "write", "text" to "x")).success)
        assertFalse(Files.exists(project.resolve(".refio/memory.md")))
    }

    @Test
    fun `PLAN and CHAT do not offer project_memory, AGENT does, while skill is offered everywhere`() {
        val memoryTool = ProjectMemoryTool(store())
        val skillTool = SkillTool(SkillRegistry(project, userSkillsDir = { home }))
        val tools = listOf(memoryTool, skillTool)
        val configRepository = mockk<ConfigRepository> {
            every { getWithPrecedence(any(), any()) } returns null
        }
        val registry = mockk<ToolRegistry> {
            every { getAllTools() } returns tools
            every { getTool(any()) } answers { tools.firstOrNull { it.name == firstArg<String>() } }
        }
        val permissions = ToolPermissionsService(configRepository, registry)

        assertEquals(listOf("skill"), permissions.filterAvailableTools(tools, TaskMode.PLAN).map { it.name })
        assertEquals(listOf("skill"), permissions.filterAvailableTools(tools, TaskMode.CHAT).map { it.name })
        assertEquals(listOf("project_memory", "skill"), permissions.filterAvailableTools(tools, TaskMode.AGENT).map { it.name })
    }
}
