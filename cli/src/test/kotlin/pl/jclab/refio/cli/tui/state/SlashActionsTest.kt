package pl.jclab.refio.cli.tui.state

import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.terminal.TerminalRecorder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Test
import pl.jclab.refio.cli.tui.input.SlashActions
import pl.jclab.refio.cli.tui.input.TuiAction
import pl.jclab.refio.cli.tui.input.TuiInputHandler
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** `/model` and friends run what their key runs; a prompt template of the same name still wins. */
class SlashActionsTest {

    private val viewModel = mockk<TuiViewModel>(relaxed = true)
    private val handler = TuiInputHandler(Terminal(terminalInterface = TerminalRecorder()))

    private fun send(text: String, templates: List<String> = emptyList()) {
        every { viewModel.stateFlow } returns MutableStateFlow(TuiState(inputBuffer = text))
        every { viewModel.liveInputBuffer() } returns text
        every { viewModel.slashTemplateNames() } returns templates
        handler.dispatchAction(TuiAction.SendMessage, viewModel)
    }

    @Test
    fun `action command runs the action and sends no prompt`() {
        send("/model")
        verify { viewModel.showModelSelector() }
        send("/new")
        verify { viewModel.showNewSessionDialog() }
        send("/effort")
        verify { viewModel.cycleReasoningEffort() }
        send("/summarize")
        verify { viewModel.summarizeConversation() }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `rag-search searches the index and opens the RAG panel instead of prompting the model`() {
        send("/rag-search token budget")

        verify { viewModel.ragSearch("token budget") }
        verify { viewModel.setActiveTab(TuiTab.RAG) }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `a second rag-search keeps the RAG panel open`() {
        every { viewModel.stateFlow } returns MutableStateFlow(TuiState(inputBuffer = "/rag-search cache", activeTab = TuiTab.RAG))
        every { viewModel.liveInputBuffer() } returns "/rag-search cache"
        every { viewModel.slashTemplateNames() } returns emptyList()
        handler.dispatchAction(TuiAction.SendMessage, viewModel)

        verify { viewModel.ragSearch("cache") }
        verify(exactly = 0) { viewModel.setActiveTab(any()) }
    }

    @Test
    fun `rag-search without a query explains its use and searches nothing`() {
        send("/rag-search")

        verify(exactly = 0) { viewModel.ragSearch(any()) }
        verify { viewModel.addSystemMessage(match { it.contains("/rag-search <query>") }) }
    }

    @Test
    fun `rag-search goes into the prompt from the list, since it needs a query`() {
        kotlin.test.assertFalse(SlashActions.runsFromList("/rag-search", emptyList()))
        kotlin.test.assertTrue(SlashActions.runsFromList("/status", emptyList()))
    }

    @Test
    fun `search looks through earlier sessions instead of prompting the model`() {
        send("/search gradle wrapper")

        verify { viewModel.searchSessions("gradle wrapper") }
        verify(exactly = 0) { viewModel.sendMessage(any()) }
    }

    @Test
    fun `search without words explains its use and searches nothing`() {
        send("/search")

        verify(exactly = 0) { viewModel.searchSessions(any()) }
        verify { viewModel.addSystemMessage(match { it.contains("/search <words>") }) }
    }

    @Test
    fun `search goes into the prompt from the list, since it needs words`() {
        kotlin.test.assertFalse(SlashActions.runsFromList("/search", emptyList()))
    }

    @Test
    fun `continue sends what Ctrl+L sends`() {
        send("/continue")
        verify { viewModel.continueConversation() }
    }

    @Test
    fun `plan switches straight to PLAN instead of stepping through modes`() {
        send("/plan")
        verify { viewModel.switchMode("PLAN") }
        verify(exactly = 0) { viewModel.cycleMode() }
    }

    @Test
    fun `user template with the same name wins over the action`() {
        send("/model", templates = listOf("model"))
        verify(exactly = 0) { viewModel.showModelSelector() }
        verify { viewModel.sendMessage("/model") }
    }

    @Test
    fun `a command with words after it is a prompt, not an action`() {
        assertNull(SlashActions.find("/model please", emptyList()))
    }

    @Test
    fun `filtering puts names starting with the letters before names containing them`() {
        val names = listOf("/continue", "/context", "/test", "/security-review", "/new")
        assertEquals(listOf("/continue", "/context"), SlashActions.filter(names, "/con"))
        assertEquals(listOf("/test", "/context"), SlashActions.filter(names, "/te"))
        assertEquals(listOf("/security-review"), SlashActions.filter(names, "/rev"))
    }
}
