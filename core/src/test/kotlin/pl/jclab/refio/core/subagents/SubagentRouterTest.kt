package pl.jclab.refio.core.subagents

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.ToolPermissionsService
import pl.jclab.refio.core.subagents.models.SubagentScope
import pl.jclab.refio.core.tools.base.ToolRegistry
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubagentRouterTest {

    private lateinit var tempDir: Path
    private lateinit var configService: ConfigService
    private lateinit var toolRegistry: ToolRegistry
    private lateinit var llmClient: LLMClient
    private lateinit var toolPermissionsService: ToolPermissionsService
    private lateinit var chatMessageRepository: ChatMessageRepository
    private lateinit var router: SubagentRouter

    @BeforeEach
    fun setup() {
        tempDir = Files.createTempDirectory("subagent-test")
        configService = mockk(relaxed = true)
        toolRegistry = mockk(relaxed = true)
        llmClient = mockk(relaxed = true)
        toolPermissionsService = mockk(relaxed = true)
        chatMessageRepository = mockk(relaxed = true)

        // Mock the config service methods used during initialization
        every { configService.getBuiltinSubagentEnabledOverrides() } returns emptyMap()

        router = SubagentRouter(
            projectRoot = tempDir,
            toolRegistry = toolRegistry,
            configService = configService,
            llmClient = llmClient,
            toolPermissionsService = toolPermissionsService,
            chatMessageRepository = chatMessageRepository,
            contextService = null,
            runTurnCallback = null
        )
    }

    /**
     * `!` runs a shell command now; a subagent is called with `@name`. A bare `@word` that is not a
     * subagent stays ordinary text, and context references (`@file:...`) are never taken for one.
     */
    @Nested
    inner class ParseSubagentCommandTests {

        @Test
        fun `at-name of a subagent is a call with the rest as its prompt`() {
            val result = router.parseSubagentCommand("@code-reviewer check this code")

            assertEquals(Pair("code-reviewer", "check this code"), result)
        }

        @Test
        fun `a call without a prompt leaves the prompt empty`() {
            assertEquals(Pair("code-reviewer", ""), router.parseSubagentCommand("  @Code-Reviewer"))
        }

        @Test
        fun `at-word that names no subagent is ordinary text`() {
            assertNull(router.parseSubagentCommand("@nonexistent do something"))
        }

        @Test
        fun `context references and plain text are not subagent calls`() {
            assertNull(router.parseSubagentCommand("@file:src/Main.kt explain"))
            assertNull(router.parseSubagentCommand("hello world"))
            assertNull(router.parseSubagentCommand(""))
        }

        @Test
        fun `the old bang form is not a call but is recognised to point the user to at-name`() {
            assertNull(router.parseSubagentCommand("!code-reviewer check"))
            assertEquals("code-reviewer", router.legacyBangSubagentName("!code-reviewer check"))
            assertNull(router.legacyBangSubagentName("!git status"))
        }
    }

    @Nested
    inner class ParseSubagentInvocationTests {

        @Test
        fun `should return null when subagent does not exist`() {
            assertNull(router.parseSubagentInvocation("@nonexistent do something"))
        }

        @Test
        fun `should return null for regular messages`() {
            assertNull(router.parseSubagentInvocation("just a regular message"))
        }
    }

    @Nested
    inner class InvokeTests {

        @Test
        fun `should throw SubagentNotFoundException for unknown subagent`() {
            // When/Then
            assertThrows<SubagentNotFoundException> {
                runBlocking {
                    router.invoke(
                        taskId = "task-1",
                        name = "nonexistent-agent",
                        prompt = "do something"
                    )
                }
            }
        }
    }

    @Nested
    inner class ListSubagentsTests {

        @Test
        fun `should list builtin subagents`() {
            // When
            val subagents = router.listSubagents()

            // Then - should return list (may include builtins)
            assertNotNull(subagents)
        }

        @Test
        fun `should return empty list for nonexistent keywords`() {
            // When
            val results = router.findByKeywords(listOf("xyz-nonexistent-keyword-1234"))

            // Then
            assertTrue(results.isEmpty())
        }

        @Test
        fun `should return empty list when no keywords provided`() {
            // When
            val results = router.findByKeywords(emptyList())

            // Then
            assertTrue(results.isEmpty())
        }
    }

    @Nested
    inner class CrudOperationsTests {

        @Test
        fun `create rejects names that escape the registry directory`() {
            assertThrows<IllegalArgumentException> {
                router.createSubagent(
                    name = "../../outside",
                    description = "Test",
                    systemPrompt = "Test",
                    scope = SubagentScope.PROJECT
                )
            }
            assertTrue(Files.notExists(tempDir.resolve("outside.md")))
        }

        @Test
        fun `a subagent may not take the name of a context reference`() {
            assertThrows<IllegalArgumentException> {
                router.createSubagent(name = "diff", description = "Test", systemPrompt = "Test", scope = SubagentScope.PROJECT)
            }
            assertTrue(Files.notExists(tempDir.resolve(".refio/agents/diff.md")))
        }

        @Test
        fun `an agent file named like a context reference is skipped, so @file stays a context reference`() {
            val agents = Files.createDirectories(tempDir.resolve(".refio/agents"))
            Files.writeString(agents.resolve("file.md"), "---\nname: file\ndescription: Reads files\n---\nYou read files.\n")
            Files.writeString(agents.resolve("reader.md"), "---\nname: reader\ndescription: Reads files\n---\nYou read files.\n")
            router.refresh()

            assertEquals(null, router.parseSubagentCommand("@file explain this"))
            assertEquals("reader" to "explain this", router.parseSubagentCommand("@reader explain this"))
        }

        @Test
        fun `should create and find subagent`() {
            // When
            val created = router.createSubagent(
                name = "test-agent",
                description = "A test subagent",
                systemPrompt = "You are a test agent.",
                scope = SubagentScope.PROJECT
            )

            // Then
            assertNotNull(created)
            assertEquals("test-agent", created.name)
            assertEquals("A test subagent", created.description)

            // Verify it can be found
            val found = router.getSubagent("test-agent")
            assertNotNull(found)
            assertEquals("test-agent", found.name)
        }

        @Test
        fun `should check existence`() {
            // Given
            router.createSubagent(
                name = "exists-test",
                description = "Test",
                systemPrompt = "Test prompt",
                scope = SubagentScope.PROJECT
            )

            // Then
            assertTrue(router.exists("exists-test"))
        }

        @Test
        fun `should delete subagent`() {
            // Given
            router.createSubagent(
                name = "delete-me",
                description = "To be deleted",
                systemPrompt = "Test",
                scope = SubagentScope.PROJECT
            )

            // When
            val deleted = router.deleteSubagent("delete-me")

            // Then
            assertTrue(deleted)
            assertNull(router.getSubagent("delete-me"))
        }

        @Test
        fun `should update subagent description`() {
            // Given
            router.createSubagent(
                name = "update-test",
                description = "Original",
                systemPrompt = "Test",
                scope = SubagentScope.PROJECT
            )

            // When
            val updated = router.updateSubagent("update-test", description = "Updated description")

            // Then
            assertEquals("Updated description", updated.description)
        }

        @Test
        fun `update should throw for nonexistent subagent`() {
            assertThrows<SubagentNotFoundException> {
                router.updateSubagent("nonexistent", description = "test")
            }
        }
    }
}
