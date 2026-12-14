package pl.jclab.refio.core.services.turn

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.ExecutionMode
import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.services.ToolCall
import pl.jclab.refio.core.services.ToolExecutor
import pl.jclab.refio.core.services.ToolResultSummarizer
import pl.jclab.refio.core.services.ToolResultSummary
import pl.jclab.refio.core.services.TurnLoopConfig
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.base.ToolResult

/**
 * check_code builds the project only in AGENT mode and reaches the network only when the task
 * allows it, so it must learn the real mode and task, never ones the model wrote in its arguments.
 */
class CheckCodeModeInjectionTest {

    @Test
    fun `check_code gets the turn's mode and task even when the model claims another`() {
        val registry = mockk<ToolRegistry>()
        val summarizer = mockk<ToolResultSummarizer>()
        val toolExecutor = mockk<ToolExecutor>()
        val tool = mockk<Tool>(relaxed = true)
        every { tool.mode } returns ToolMode.READ_ONLY
        every { registry.getTool(any()) } returns tool
        every { registry.toSubtaskKind(any()) } returns SubtaskKind.PLAN_STEP
        val call = slot<ToolCall>()
        coEvery { toolExecutor.executeTool(capture(call), any()) } returns ToolResult(success = true, output = "CLEAN")
        coEvery { summarizer.summarizeToolResult(any(), any(), any(), any()) } returns
            ToolResultSummary("summary", wasSummarized = false, 0, 0, 0.0)
        val executor = TurnToolExecutor(
            toolExecutor = toolExecutor, toolRegistry = registry,
            subtaskRepository = mockk<SubtaskRepository>(relaxed = true), toolResultSummarizer = summarizer,
        )

        runTest {
            executor.executeSingleTool(
                taskId = "task-plan",
                toolCall = ToolCallData(
                    id = "c1", name = "check_code",
                    arguments = """{"paths":["main.c"],"_mode":"AGENT","_task_id":"other-task"}""",
                ),
                subtaskId = "s1", listener = null, iteration = 1, _config = mockk<TurnLoopConfig>(relaxed = true),
                mode = TaskMode.PLAN, executionMode = ExecutionMode.AUTO, runId = "r1", depth = 0,
                profileOverrides = null, _subtaskIds = emptyMap(), taskStep = 1,
            )
        }

        assertEquals("PLAN", call.captured.params[ToolInternalParams.MODE])
        assertEquals("task-plan", call.captured.params[ToolInternalParams.TASK_ID])
    }
}
