package pl.jclab.refio.cli.tui.input

import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.TerminalRecorder
import io.mockk.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.api.models.SlashPrompt
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.cli.tui.state.TuiViewModel

class TuiInputHandlerSlashPromptsTest {

    private val terminal = Terminal(terminalInterface = TerminalRecorder())
    private val handler = TuiInputHandler(terminal)
    private val viewModel = mockk<TuiViewModel>(relaxed = true)

    @BeforeEach
    fun setup() {
        every { viewModel.stateFlow } returns mockk {
            every { value } returns TuiState()
        }
        every { viewModel.getSlashPrompts() } returns SlashPrompt.BUILTINS
        every { viewModel.slashTemplateNames() } returns SlashPrompt.BUILTINS.map { it.name }
    }

    @Test
    fun `handleCommand should pass slash prompt explain to sendMessage`() {
        // Slash prompts (prompt templates) are expanded inline in sendMessage(),
        // not intercepted by handleCommand(). handleCommand always returns false.
        val result = handler.handleCommand("/explain some code here", viewModel)
        assert(!result) { "Slash prompts should not be intercepted by handleCommand" }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `handleCommand should pass slash prompt fix to sendMessage`() {
        val result = handler.handleCommand("/fix this bug", viewModel)
        assert(!result) { "Slash prompts should not be intercepted by handleCommand" }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `an unknown command is reported and never reaches the model`() {
        // Typing /command used to go to the model as text with no feedback at all.
        assert(handler.handleCommand("/command", viewModel))
        verify { viewModel.addSystemMessage(match { it.startsWith("Unknown command /command") }) }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `a path at the start of a message is text, not an unknown command`() {
        assert(!handler.handleCommand("/home/user/Main.kt explain this file", viewModel))
    }

    @Test
    fun `commands known from other coding agents are handled here`() {
        listOf("/help", "/quit", "/exit", "/clear", "/compact", "/resume", "/config", "/status", "/cost", "/agents", "/skills")
            .forEach { assert(handler.handleCommand(it, viewModel)) { "$it should be handled" } }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `mode switches straight to the named mode and explains a wrong one`() {
        assert(handler.handleCommand("/mode agent", viewModel))
        verify { viewModel.switchMode("AGENT") }
        assert(handler.handleCommand("/mode fast", viewModel))
        verify { viewModel.addSystemMessage("Usage: /mode chat|plan|agent") }
    }

    @Test
    fun `bang runs the rest as a shell command`() {
        assert(handler.handleCommand("!git status", viewModel))
        verify { viewModel.runShellCommand("git status") }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `handleCommand should return false for non-command input`() {
        val result = handler.handleCommand("hello world", viewModel)
        assert(!result) { "Regular input should not be handled as command" }
    }
}
