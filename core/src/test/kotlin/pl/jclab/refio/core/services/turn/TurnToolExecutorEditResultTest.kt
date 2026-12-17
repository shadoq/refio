package pl.jclab.refio.core.services.turn

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.ExecutionMode
import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.services.SnapshotService
import pl.jclab.refio.core.services.ToolExecutor
import pl.jclab.refio.core.services.ToolResultSummarizer
import pl.jclab.refio.core.services.TurnLoopConfig
import pl.jclab.refio.core.tools.base.ChangeSummary
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.base.ToolResult
import java.time.Duration
import kotlin.test.assertTrue

/**
 * What the model reads back after an edit, and which tools count as checking the work.
 */
class TurnToolExecutorEditResultTest {

    private val toolExecutor = mockk<ToolExecutor>()
    private val toolRegistry = mockk<ToolRegistry>()
    private lateinit var executor: TurnToolExecutor
    private lateinit var config: TurnLoopConfig

    @BeforeEach
    fun setup() {
        executor = TurnToolExecutor(
            toolExecutor = toolExecutor,
            toolRegistry = toolRegistry,
            subtaskRepository = mockk<SubtaskRepository>(relaxed = true),
            toolResultSummarizer = mockk<ToolResultSummarizer>(relaxed = true),
            snapshotService = mockk<SnapshotService>(relaxed = true)
        )
        config = mockk(relaxed = true)
        every { config.enableSnapshots } returns false
        every { config.toolTimeout } returns Duration.ofSeconds(60)
        every { config.networkToolTimeout } returns Duration.ofSeconds(60)
        every { toolRegistry.toSubtaskKind(any()) } returns SubtaskKind.PLAN_STEP
        every { toolRegistry.getTool(any()) } returns mockk<Tool>(relaxed = true).also {
            every { it.mode } returns ToolMode.READ_ONLY
            every { it.category } returns ToolCategory.FILE_MODIFYING
        }
    }

    @Test
    fun `a long edit result shown as its diff keeps the tool's next-step hints`() = runBlocking {
        // Past 500 characters the history gets the diff summary instead of the raw output; the
        // hints appended to the raw output used to be lost with it.
        coEvery { toolExecutor.executeTool(any(), any()) } returns ToolResult(
            success = true,
            output = "Edited src/a.kt\n" + "line of the edited file\n".repeat(40),
            filesChanged = listOf("src/a.kt"),
            nextActionHints = listOf("Run check_code on src/a.kt before the next edit"),
            changeSummary = ChangeSummary(addedLines = 1, removedLines = 1, unifiedDiff = "-val a = 1\n+val a = 2")
        )

        val result = executor.executeSingleTool(
            taskId = "t1",
            toolCall = ToolCallData(id = "c1", name = "code_editing", arguments = """{"path":"src/a.kt"}"""),
            subtaskId = "s1",
            listener = null, iteration = 1, _config = config,
            mode = TaskMode.AGENT, executionMode = ExecutionMode.AUTO,
            runId = "r1", depth = 0, profileOverrides = null, _subtaskIds = emptyMap()
        )

        assertTrue(result.content.contains("+val a = 2"), result.content)
        assertTrue(result.content.contains("Run check_code on src/a.kt before the next edit"), result.content)
    }

    @Test
    fun `check_code counts as a verification tool`() {
        assertTrue(executor.isVerificationTool("check_code"))
    }
}
