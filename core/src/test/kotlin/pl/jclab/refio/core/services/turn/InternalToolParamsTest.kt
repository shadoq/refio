package pl.jclab.refio.core.services.turn

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolOrigin
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.base.ToolResult

/**
 * Tools learn the task, the mode and the calling agent from parameters Refio adds to the call. A
 * model that writes them itself must not be believed: `_mode: AGENT` in a PLAN turn would start a
 * subagent that may write files.
 */
class InternalToolParamsTest {

    private fun paramsReaching(
        name: String,
        arguments: String,
        mode: TaskMode = TaskMode.PLAN,
        category: ToolCategory = ToolCategory.DATA_PRODUCING,
        origin: ToolOrigin = ToolOrigin.BUILTIN,
    ): Map<String, Any> {
        val registry = mockk<ToolRegistry>()
        val summarizer = mockk<ToolResultSummarizer>()
        val toolExecutor = mockk<ToolExecutor>()
        val tool = mockk<Tool>(relaxed = true)
        every { tool.mode } returns ToolMode.READ_ONLY
        every { tool.category } returns category
        every { tool.origin } returns origin
        every { registry.getTool(any()) } returns tool
        every { registry.toSubtaskKind(any()) } returns SubtaskKind.PLAN_STEP
        val call = slot<ToolCall>()
        coEvery { toolExecutor.executeTool(capture(call), any()) } returns ToolResult(success = true, output = "ok")
        coEvery { summarizer.summarizeToolResult(any(), any(), any(), any()) } returns
            ToolResultSummary("summary", wasSummarized = false, 0, 0, 0.0)
        val executor = TurnToolExecutor(
            toolExecutor = toolExecutor, toolRegistry = registry,
            subtaskRepository = mockk<SubtaskRepository>(relaxed = true), toolResultSummarizer = summarizer,
        )
        runBlocking {
            executor.executeSingleTool(
                taskId = "task-real", toolCall = ToolCallData(id = "c1", name = name, arguments = arguments),
                subtaskId = "s1", listener = null, iteration = 1, _config = mockk<TurnLoopConfig>(relaxed = true),
                mode = mode, executionMode = ExecutionMode.INTERACTIVE, runId = "run-real", depth = 1,
                profileOverrides = null, _subtaskIds = emptyMap(), taskStep = 1,
            )
        }
        return call.captured.params
    }

    @Test
    fun `a subagent starts in the turn's mode, depth and task, whatever the model wrote`() {
        val params = paramsReaching(
            "invoke_subagent",
            """{"subagent_name":"x","goal":"y","_mode":"AGENT","_task_id":"other","_execution_mode":"AUTO",
               "_parent_depth":-5,"_parent_run_id":"other","_subagent_chain":["fake"],"_turn_event_listener":"fake"}""",
        )

        assertEquals("PLAN", params["_mode"])
        assertEquals("task-real", params["_task_id"])
        assertEquals("INTERACTIVE", params["_execution_mode"])
        assertEquals(1, params["_parent_depth"])
        assertEquals("run-real", params["_parent_run_id"])
        assertEquals(emptyList<String>(), params["_subagent_chain"])
        assertNull(params["_turn_event_listener"])
        assertEquals("y", params["goal"])
    }

    @Test
    fun `a tool working on another task's data cannot be pointed at it by the model`() {
        val params = paramsReaching(
            "memory", """{"_task_id":"other","_agent_id":"other","_agent_instance_id":"other","taskId":"other"}""",
            category = ToolCategory.SYSTEM,
        )

        assertEquals("task-real", params[ToolInternalParams.TASK_ID])
        assertEquals("task-real", params["taskId"])
        assertNull(params[ToolInternalParams.AGENT_ID])
        assertNull(params[ToolInternalParams.AGENT_INSTANCE_ID])
    }

    @Test
    fun `monitor_process learns the mode, so stopping a process is refused in PLAN`() {
        assertEquals("PLAN", paramsReaching("monitor_process", """{"process_id":"p","action":"stop"}""")[ToolInternalParams.MODE])
        assertEquals("AGENT", paramsReaching("monitor_process", """{"process_id":"p","action":"stop"}""", TaskMode.AGENT)[ToolInternalParams.MODE])
    }

    @Test
    fun `an MCP tool keeps its own argument of the same name`() {
        val params = paramsReaching("mcp_x_get_task", """{"taskId":"JIRA-1","_cursor":"abc"}""", origin = ToolOrigin.MCP)

        assertEquals("JIRA-1", params["taskId"])
        assertEquals("abc", params["_cursor"])
    }
}
