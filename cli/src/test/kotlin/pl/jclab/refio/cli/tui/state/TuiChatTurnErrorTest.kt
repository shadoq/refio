package pl.jclab.refio.cli.tui.state

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.CoreApiRouter
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TuiChatTurnErrorTest {

    @Test
    fun `a turn that dies on an Error says so and frees the prompt instead of hanging`() {
        // E.g. the program's jar replaced under the running process: reading a resource throws an Error, not an Exception.
        val router = mockk<CoreApiRouter>(relaxed = true)
        coEvery { router.chatRouter.chat(any(), any(), any()) } throws NoClassDefFoundError("pl/jclab/refio/Missing")
        every { router.skillRegistry.list() } returns emptyList()

        val messages = MutableStateFlow<List<TuiChatMessage>>(emptyList())
        val streaming = MutableStateFlow(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, _ -> })
        val chat = TuiChatViewModel(
            scope = scope,
            getRouter = { router },
            getTaskId = { "task-1" },
            mode = MutableStateFlow("CHAT"),
            model = MutableStateFlow("ollama/m"),
            executionMode = MutableStateFlow("AUTO"),
            agentEventBus = mockk(relaxed = true),
        )
        chat.workflowListener = TuiWorkflowListener("main", "Refio", 0, chat._messages, streaming, scope)
        val statuses = mutableListOf<String>()
        chat.onUpdateExecutionStatus = { statuses += it }

        chat.sendMessage("hello")

        assertFalse(chat._isStreaming.value, "the prompt must not stay busy")
        val last = chat._messages.value.last()
        assertEquals(TuiMessageType.AGENT_FAILED, last.messageType)
        assertTrue(last.content.contains("pl/jclab/refio/Missing"), last.content)
        assertEquals("Error", statuses.last())
    }
}
