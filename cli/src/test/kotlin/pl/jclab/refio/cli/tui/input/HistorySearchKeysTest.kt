package pl.jclab.refio.cli.tui.input

import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.TerminalRecorder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Test
import pl.jclab.refio.cli.tui.rendering.LayoutMode
import pl.jclab.refio.cli.tui.state.TuiScreen
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.cli.tui.state.TuiViewModel

/** In the session history, the letters that pin, refresh or delete a session are search text while a search is open. */
class HistorySearchKeysTest {

    private val viewModel = mockk<TuiViewModel>(relaxed = true)
    private val handler = TuiInputHandler(Terminal(terminalInterface = TerminalRecorder())).also { it.layoutMode = { LayoutMode.Wide } }

    private fun given(filter: String) {
        every { viewModel.stateFlow } returns MutableStateFlow(TuiState(screen = TuiScreen.HISTORY, historyFilter = filter))
        every { viewModel.liveHistoryFilter() } returns filter
    }

    @Test
    fun `typing d while searching adds it to the search and deletes no session`() {
        given("/up")
        handler.dispatchAction(TuiAction.TypeChar('d'), viewModel)
        verify { viewModel.setHistoryFilter("/upd") }
        verify(exactly = 0) { viewModel.deleteSelectedSession() }
    }

    @Test
    fun `mode letters while searching are text, not a mode filter`() {
        given("/")
        handler.dispatchAction(TuiAction.TypeChar('a'), viewModel)
        verify { viewModel.setHistoryFilter("/a") }
        verify(exactly = 0) { viewModel.setHistoryFilter("AGENT") }
    }

    @Test
    fun `without a search the letters still act on the list`() {
        given("*")
        handler.dispatchAction(TuiAction.TypeChar('d'), viewModel)
        verify { viewModel.deleteSelectedSession() }
    }

    @Test
    fun `search text is built from the live filter, so fast typing loses no key`() {
        // The drawn state is a frame behind: it still shows "/" while the live filter already has "/ab".
        every { viewModel.stateFlow } returns MutableStateFlow(TuiState(screen = TuiScreen.HISTORY, historyFilter = "/"))
        every { viewModel.liveHistoryFilter() } returns "/ab"
        handler.dispatchAction(TuiAction.TypeChar('c'), viewModel)
        verify { viewModel.setHistoryFilter("/abc") }
    }
}
