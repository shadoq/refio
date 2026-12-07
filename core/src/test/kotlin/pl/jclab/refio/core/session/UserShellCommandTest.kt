package pl.jclab.refio.core.session

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.DatabaseFactory
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.base.ToolResult
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `!command` runs without the model; what it printed must reach the next turn, or the user's
 * "what did git status show?" has nothing to answer from. A command that never ran must not be
 * written into the conversation as if it had.
 */
class UserShellCommandTest {

    private val tool = mockk<Tool>()
    private val registry = mockk<ToolRegistry> { every { getTool("run_terminal_command") } returns tool }
    private val messages = mockk<ChatMessageRepository>(relaxed = true)
    private val shell = UserShellCommand(registry, messages)

    @BeforeEach
    fun setUp() {
        mockkObject(DatabaseFactory)
        every { DatabaseFactory.dbQuery(any<() -> Any?>()) } answers { firstArg<() -> Any?>().invoke() }
    }

    @AfterEach
    fun tearDown() = unmockkObject(DatabaseFactory)

    @Test
    fun `the command and its output are kept as a user message for the next turn`() {
        coEvery { tool.execute(any()) } returns ToolResult(success = true, output = "On branch main", exitCode = 0)
        val content = slot<String>()

        val result = runBlocking { shell.run("t1", "git status") }

        assertTrue(result.ran)
        verify { messages.create(taskId = "t1", role = MessageRole.USER, content = capture(content), metadata = any()) }
        assertTrue(content.captured.contains("$ git status") && content.captured.contains("On branch main"), content.captured)
        assertTrue(content.captured.contains("exit code 0"))
    }

    @Test
    fun `a command a BLOCK rule stops is reported but not written into the conversation`() {
        coEvery { tool.execute(any()) } returns ToolResult(success = false, error = "Command blocked: recursive delete")

        val result = runBlocking { shell.run("t1", "rm -rf /") }

        assertFalse(result.ran)
        assertEquals("Command blocked: recursive delete", result.output)
        verify(exactly = 0) { messages.create(any(), any(), any(), any(), any()) }
    }

    /** The real tool with the shipped rules, in a throwaway project: what `!` does for a user. */
    @org.junit.jupiter.api.Nested
    inner class WithTheRealTerminalTool {

        private fun shellIn(dir: java.nio.file.Path): UserShellCommand {
            val tool = pl.jclab.refio.core.tools.implementations.RunTerminalCommandTool(
                pl.jclab.refio.core.tools.PathSandbox(dir),
                pl.jclab.refio.core.tools.security.CommandLimits.DEFAULT,
                pl.jclab.refio.core.tools.security.CommandRuleDefaults.createDefaultMatcher(),
            )
            return UserShellCommand(mockk { every { getTool("run_terminal_command") } returns tool }, messages)
        }

        @Test
        @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
        fun `a command runs in the project directory and its output is kept`(@org.junit.jupiter.api.io.TempDir dir: java.nio.file.Path) {
            java.nio.file.Files.writeString(dir.resolve("marker.txt"), "x")
            val content = slot<String>()

            val result = runBlocking { shellIn(dir).run("t1", "ls") }

            assertTrue(result.ran && result.success, result.output)
            assertTrue(result.output.contains("marker.txt"), result.output)
            verify { messages.create(taskId = "t1", role = MessageRole.USER, content = capture(content), metadata = any()) }
            assertTrue(content.captured.contains("marker.txt"))
        }

        @Test
        fun `a destructive command typed by the user is still blocked`(@org.junit.jupiter.api.io.TempDir dir: java.nio.file.Path) {
            val result = runBlocking { shellIn(dir).run("t1", "rm -rf /") }

            assertFalse(result.ran)
            assertTrue(result.output.contains("blocked", ignoreCase = true), result.output)
            verify(exactly = 0) { messages.create(any(), any(), any(), any(), any()) }
        }
    }

    @Test
    fun `a double bang also hands the output to the model`() {
        assertEquals(UserShellCommand.Input("git status", askModel = true), UserShellCommand.parseInput(" !!git status"))
        assertEquals(UserShellCommand.Input("git status", askModel = false), UserShellCommand.parseInput("!git status"))
        assertNull(UserShellCommand.parseInput("!!"))
        // The model is asked about this very command, so the request names it.
        assertTrue(UserShellCommand.followUpPrompt("git status").contains("git status"))
    }

    @Test
    fun `only a bang with a command is a shell command`() {
        assertEquals("git log -3", UserShellCommand.parse("  !git log -3 "))
        assertNull(UserShellCommand.parse("!"))
        assertNull(UserShellCommand.parse("run git status"))
    }

    @Test
    fun `the output of a shell command is context, not something the user asked for`() {
        // Its row is a USER message so the model sees it; taken as the request, it became the
        // "Original user request" the agent was told to finish.
        fun msg(metadata: String?) = pl.jclab.refio.core.db.ChatMessage(
            id = "m", taskId = "t1", role = MessageRole.USER, content = "x", metadata = metadata,
            toolCalls = null, toolCallId = null, tokensIn = null, tokensOut = null, cost = null, createdAt = 0,
        )
        assertFalse(msg("""{"type":"user_shell","command":"ls"}""").isUserRequest())
        assertTrue(msg(null).isUserRequest())
        assertFalse(msg(null).copy(role = MessageRole.ASSISTANT).isUserRequest())
    }
}
