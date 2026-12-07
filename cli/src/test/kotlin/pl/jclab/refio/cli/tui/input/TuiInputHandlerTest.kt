package pl.jclab.refio.cli.tui.input

import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.TerminalRecorder
import io.mockk.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.cli.tui.state.TuiScreen
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.cli.tui.state.TuiTab
import pl.jclab.refio.cli.tui.state.TuiViewModel

class TuiInputHandlerTest {

    private val terminal = Terminal(terminalInterface = TerminalRecorder())
    private val handler = TuiInputHandler(terminal)
    private val viewModel = mockk<TuiViewModel>(relaxed = true)

    @BeforeEach
    fun setup() {
        every { viewModel.stateFlow } returns mockk {
            every { value } returns TuiState()
        }
    }

    @Test
    fun `dispatchAction SwitchTab should call setActiveTab`() {
        handler.dispatchAction(TuiAction.SwitchTab(TuiTab.STEPS), viewModel)
        verify { viewModel.setActiveTab(TuiTab.STEPS) }
    }

    @Test
    fun `dispatchAction SwitchScreen should call setScreen`() {
        handler.dispatchAction(TuiAction.SwitchScreen(TuiScreen.SETTINGS), viewModel)
        verify { viewModel.setScreen(TuiScreen.SETTINGS) }
    }

    @Test
    fun `dispatchAction BackToMain should set MAIN screen`() {
        handler.dispatchAction(TuiAction.BackToMain, viewModel)
        verify { viewModel.setScreen(TuiScreen.MAIN) }
    }

    @Test
    fun `dispatchAction TypeChar should insert at cursor`() {
        every { viewModel.stateFlow } returns mockk {
            every { value } returns TuiState(inputBuffer = "hel")
        }
        handler.dispatchAction(TuiAction.TypeChar('l'), viewModel)
        verify { viewModel.insertAtCursor('l') }
    }

    @Test
    fun `typing a slash opens the command list even before the next frame shows it`() {
        // The state snapshot lags the typed text by one debounce; the list must not wait for it.
        every { viewModel.stateFlow } returns mockk { every { value } returns TuiState(inputBuffer = "") }
        every { viewModel.liveInputBuffer() } returns "/"
        handler.dispatchAction(TuiAction.TypeChar('/'), viewModel)
        verify { viewModel.triggerCommandAutocomplete() }
    }

    @Test
    fun `Enter picks the suggestion the list holds now, not the one the last frame drew`() {
        // "/status" typed fast: the last frame still shows the unfiltered list with /continue on top.
        every { viewModel.stateFlow } returns mockk {
            every { value } returns TuiState(inputBuffer = "/", autocompleteVisible = true, autocompleteCandidates = listOf("/continue", "/status"))
        }
        every { viewModel.liveAutocompleteSelection() } returns "/status"
        every { viewModel.slashTemplateNames() } returns emptyList()
        handler.dispatchAction(TuiAction.SendMessage, viewModel)
        verify { viewModel.showStatus() }
        verify(exactly = 0) { viewModel.continueConversation() }
    }

    @Test
    fun `keys typed faster than a frame all reach a settings field`() {
        // Typing or pasting "qwen4" into the model filter: the drawn snapshot still holds an empty field
        // while the view model already has "qwen". Building on the snapshot kept only the last character.
        val stale = TuiState(screen = TuiScreen.SETTINGS, settingsEditingField = "filter models", settingsEditBuffer = "")
        val now = stale.copy(settingsEditBuffer = "qwen")
        every { viewModel.stateFlow } returns mockk { every { value } returns stale }
        val liveHandler = TuiInputHandler(terminal, currentState = { now })

        liveHandler.dispatchAction(TuiAction.TypeChar('4'), viewModel)

        verify { viewModel.settingsUpdateEditBuffer("qwen4") }
    }

    @Test
    fun `dispatchAction Backspace should delete at cursor`() {
        every { viewModel.stateFlow } returns mockk {
            every { value } returns TuiState(inputBuffer = "hello")
        }
        handler.dispatchAction(TuiAction.Backspace, viewModel)
        verify { viewModel.deleteAtCursor() }
    }

    @Test
    fun `dispatchAction Backspace on empty buffer should still call deleteAtCursor`() {
        every { viewModel.stateFlow } returns mockk {
            every { value } returns TuiState(inputBuffer = "")
        }
        handler.dispatchAction(TuiAction.Backspace, viewModel)
        verify { viewModel.deleteAtCursor() }
    }

    @Test
    fun `dispatchAction CycleMode should call cycleMode`() {
        handler.dispatchAction(TuiAction.CycleMode, viewModel)
        verify { viewModel.cycleMode() }
    }

    @Test
    fun `dispatchAction Quit should call shutdown and stop`() {
        handler.dispatchAction(TuiAction.Quit, viewModel)
        verify { viewModel.shutdown() }
    }

    @Test
    fun `dispatchAction ScrollLeft should move cursor left`() {
        handler.dispatchAction(TuiAction.ScrollLeft, viewModel)
        verify { viewModel.moveCursorLeft() }
    }

    @Test
    fun `dispatchAction ScrollRight should move cursor right`() {
        handler.dispatchAction(TuiAction.ScrollRight, viewModel)
        verify { viewModel.moveCursorRight() }
    }

    @Test
    fun `dispatchAction ScrollUp on chat tab should scroll chat`() {
        every { viewModel.stateFlow } returns mockk {
            every { value } returns TuiState(activeTab = TuiTab.CHAT, screen = TuiScreen.MAIN)
        }
        handler.dispatchAction(TuiAction.ScrollUp, viewModel)
        verify { viewModel.chatScrollUp() }
    }

    // With a side panel open but focus on the input, Enter must send the chat
    // message; the panel only owns Enter/arrows after Tab moves focus to it.

    private fun stateWith(tab: TuiTab, panelFocused: Boolean, input: String = "hello") {
        every { viewModel.stateFlow } returns mockk {
            every { value } returns TuiState(
                activeTab = tab, screen = TuiScreen.MAIN,
                panelFocused = panelFocused, inputBuffer = input
            )
        }
        every { viewModel.liveInputBuffer() } returns input
    }

    @Test
    fun `Enter with Files panel open but input focused sends the chat message`() {
        stateWith(TuiTab.FILES, panelFocused = false)
        handler.dispatchAction(TuiAction.SendMessage, viewModel)
        verify { viewModel.sendMessage("hello") }
        verify(exactly = 0) { viewModel.fileBrowserEnter() }
    }

    @Test
    fun `Enter with Files panel focused opens the selected entry instead of sending`() {
        stateWith(TuiTab.FILES, panelFocused = true)
        handler.dispatchAction(TuiAction.SendMessage, viewModel)
        verify { viewModel.fileBrowserEnter() }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `Enter with RAG panel open but input focused sends the chat message`() {
        stateWith(TuiTab.RAG, panelFocused = false)
        handler.dispatchAction(TuiAction.SendMessage, viewModel)
        verify { viewModel.sendMessage("hello") }
        verify(exactly = 0) { viewModel.ragOpenSelectedFile() }
    }

    @Test
    fun `Enter with Logs panel open but input focused sends the chat message`() {
        stateWith(TuiTab.LOGS, panelFocused = false)
        handler.dispatchAction(TuiAction.SendMessage, viewModel)
        verify { viewModel.sendMessage("hello") }
        verify(exactly = 0) { viewModel.openLogDetailViewer() }
    }

    @Test
    fun `Enter with Context panel open but input focused sends the chat message`() {
        stateWith(TuiTab.CONTEXT, panelFocused = false)
        handler.dispatchAction(TuiAction.SendMessage, viewModel)
        verify { viewModel.sendMessage("hello") }
        verify(exactly = 0) { viewModel.toggleContextDetail() }
    }

    @Test
    fun `Enter with API logs panel open but input focused sends the chat message`() {
        stateWith(TuiTab.API_LOGS, panelFocused = false)
        handler.dispatchAction(TuiAction.SendMessage, viewModel)
        verify { viewModel.sendMessage("hello") }
        verify(exactly = 0) { viewModel.openApiLogDetailViewer() }
    }

    @Test
    fun `arrows with Files panel focused navigate the panel not the chat`() {
        stateWith(TuiTab.FILES, panelFocused = true)
        handler.dispatchAction(TuiAction.ScrollDown, viewModel)
        verify { viewModel.fileBrowserDown() }
    }

    @Test
    fun `arrows with Files panel open but input focused do not move the file cursor`() {
        stateWith(TuiTab.FILES, panelFocused = false)
        handler.dispatchAction(TuiAction.ScrollDown, viewModel)
        verify(exactly = 0) { viewModel.fileBrowserDown() }
    }
}
