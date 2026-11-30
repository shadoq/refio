package pl.jclab.refio.core.services.turn

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import pl.jclab.refio.core.db.ExecutionMode
import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.services.PermissionLevel
import pl.jclab.refio.core.services.SnapshotService
import pl.jclab.refio.core.services.ToolCall
import pl.jclab.refio.core.services.ToolExecutor
import pl.jclab.refio.core.services.ToolPermissionsService
import pl.jclab.refio.core.services.ToolResultData
import pl.jclab.refio.core.services.ToolResultSummarizer
import pl.jclab.refio.core.services.TurnLoopConfig
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.base.ToolResult
import pl.jclab.refio.core.tools.implementations.BatchTool
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A `batch` call runs its steps through the same path as calls the model makes one by one: mode
 * permissions, approval and the turn's record of tools used and files changed all see each step.
 */
class TurnToolExecutorBatchTest {

    private val toolExecutor = mockk<ToolExecutor>()
    private val toolRegistry = mockk<ToolRegistry>()
    private val permissionsService = mockk<ToolPermissionsService>()
    private val approvalService = mockk<ToolApprovalService>()
    private val listener = mockk<TurnEventListener>(relaxed = true)
    private lateinit var config: TurnLoopConfig

    /** Arguments of every call that reached a tool, in order. */
    private val executed = mutableListOf<ToolCall>()

    /** What each tool returns when it runs; read_file by default echoes its path. */
    private val outputs = mutableMapOf<String, (ToolCall) -> ToolResult>()

    private fun tool(name: String, mode: ToolMode): Tool = mockk<Tool>(relaxed = true).also {
        every { it.name } returns name
        every { it.mode } returns mode
    }

    @BeforeEach
    fun setup() {
        config = mockk(relaxed = true)
        every { config.enableSnapshots } returns false
        every { config.toolTimeout } returns Duration.ofSeconds(60)
        every { config.networkToolTimeout } returns Duration.ofSeconds(60)
        every { toolRegistry.toSubtaskKind(any()) } returns SubtaskKind.PLAN_STEP
        val tools = listOf(
            tool("read_file", ToolMode.READ_ONLY),
            tool("grep_search", ToolMode.READ_ONLY),
            tool("code_editing", ToolMode.WRITE),
            tool("project_memory", ToolMode.WRITE),
            tool("invoke_subagent", ToolMode.READ_ONLY),
            BatchTool(),
        ).associateBy { it.name }
        every { toolRegistry.getTool(any()) } answers { tools[firstArg()] }
        every { permissionsService.getPermission(any(), any(), any()) } returns PermissionLevel.ON
        outputs["read_file"] = { call -> ToolResult(success = true, output = "content of ${call.params["path"]}") }
        coEvery { toolExecutor.executeTool(any(), any()) } answers {
            val call = firstArg<ToolCall>()
            executed += call
            outputs[call.name]?.invoke(call) ?: ToolResult(success = true, output = "done")
        }
    }

    private fun executor(withApproval: Boolean = false) = TurnToolExecutor(
        toolExecutor = toolExecutor,
        toolRegistry = toolRegistry,
        subtaskRepository = mockk<SubtaskRepository>(relaxed = true),
        toolResultSummarizer = mockk<ToolResultSummarizer>(relaxed = true),
        snapshotService = mockk<SnapshotService>(relaxed = true),
        approvalService = if (withApproval) approvalService else null,
        permissionsService = permissionsService,
    )

    private fun batch(arguments: String) = ToolCallData(id = "b1", name = BatchTool.NAME, arguments = arguments)

    private fun run(
        call: ToolCallData,
        mode: TaskMode = TaskMode.AGENT,
        executor: TurnToolExecutor = executor(),
    ): ToolResultData = runBlocking {
        executor.executeToolCalls(
            taskId = "t1", toolCalls = listOf(call), mode = mode, executionMode = ExecutionMode.AUTO,
            listener = listener, iteration = 1, config = config, runId = "r1", depth = 0
        ).single().second
    }

    @Test
    fun `a later step gets the text result of an earlier one through its number`() {
        outputs["grep_search"] = { ToolResult(success = true, output = "src/Main.kt") }

        val result = run(batch("""{"steps":[
            {"tool":"grep_search","args":{"query":"fun main"}},
            {"tool":"read_file","args":{"path":"${'$'}{1}"}}
        ]}"""))

        assertTrue(result.success, result.content)
        assertEquals("src/Main.kt", executed[1].params["path"])
        assertTrue(result.content.contains("content of src/Main.kt"), result.content)
    }

    @Test
    fun `a reference to a step that has not run yet fails that step without running it`() {
        val result = run(batch("""{"steps":[{"tool":"read_file","args":{"path":"${'$'}{2}"}},{"tool":"read_file","args":{"path":"a"}}]}"""))

        assertFalse(result.success)
        assertTrue(executed.isEmpty(), "Nothing may run after a bad reference when continue_on_error is off")
        assertTrue(result.content.contains("does not name an earlier step"), result.content)
    }

    @Test
    fun `a step that needs approval asks the user for it under its own call id`() {
        every { permissionsService.getPermission("code_editing", any(), any()) } returns PermissionLevel.ASK
        val request = slot<ToolApprovalService.ApprovalRequest>()
        coEvery { approvalService.requestApproval(capture(request)) } returns ToolApprovalService.ApprovalDecision.Approved

        val result = run(
            batch("""{"steps":[{"tool":"read_file","args":{"path":"a"}},{"tool":"code_editing","args":{"path":"a","new":"x"}}]}"""),
            executor = executor(withApproval = true),
        )

        assertTrue(result.success, result.content)
        assertEquals("code_editing", request.captured.toolName)
        assertEquals("t1_b1-2", request.captured.requestId)
        assertEquals(listOf("read_file", "code_editing"), executed.map { it.name })
    }

    @Test
    fun `a rejected step ends the turn like a rejected call and names the batch call`() {
        every { permissionsService.getPermission("code_editing", any(), any()) } returns PermissionLevel.ASK
        coEvery { approvalService.requestApproval(any()) } returns ToolApprovalService.ApprovalDecision.Rejected("no")

        val error = assertThrows<ToolRejectedException> {
            run(
                batch("""{"steps":[{"tool":"code_editing","args":{"path":"a"}},{"tool":"read_file","args":{"path":"a"}}]}"""),
                executor = executor(withApproval = true),
            )
        }

        assertEquals("b1", error.toolCallId, "The model only knows the batch call's id")
        assertEquals("code_editing", error.toolName)
        assertTrue(executed.isEmpty())
    }

    @Test
    fun `in PLAN a writing step is refused while the reading steps run`() {
        val result = run(
            batch("""{"continue_on_error":true,"steps":[
                {"tool":"read_file","args":{"path":"a"}},
                {"tool":"code_editing","args":{"path":"a"}},
                {"tool":"read_file","args":{"path":"b"}}
            ]}"""),
            mode = TaskMode.PLAN,
        )

        assertFalse(result.success)
        assertEquals(listOf("read_file", "read_file"), executed.map { it.name })
        assertTrue(result.content.contains("not allowed in PLAN mode"), result.content)
        coVerify(exactly = 0) { toolExecutor.executeTool(match { it.name == "code_editing" }, any()) }
    }

    @Test
    fun `a batch or a subagent cannot be a step`() {
        val result = run(batch("""{"continue_on_error":true,"steps":[
            {"tool":"batch","args":{"steps":[{"tool":"read_file","args":{"path":"a"}}]}},
            {"tool":"invoke_subagent","args":{"subagent_name":"x","task":"y"}}
        ]}"""))

        assertFalse(result.success)
        assertTrue(executed.isEmpty())
        assertTrue(result.content.contains("'batch' cannot be a batch step"), result.content)
        assertTrue(result.content.contains("'invoke_subagent' cannot be a batch step"), result.content)
    }

    @Test
    fun `the first failed step stops the batch unless continue_on_error is set`() {
        outputs["grep_search"] = { ToolResult(success = false, error = "bad pattern") }
        val steps = """[{"tool":"grep_search","args":{"query":"("}},{"tool":"read_file","args":{"path":"a"}}]"""

        val stopped = run(batch("""{"steps":$steps}"""))
        assertFalse(stopped.success)
        assertEquals(listOf("grep_search"), executed.map { it.name })
        assertTrue(stopped.content.contains("[2] read_file: skipped"), stopped.content)

        executed.clear()
        val continued = run(batch("""{"continue_on_error":true,"steps":$steps}"""))
        assertFalse(continued.success, "A failed step still fails the batch")
        assertEquals(listOf("grep_search", "read_file"), executed.map { it.name })
        assertTrue(continued.content.contains("1 succeeded, 1 failed, 0 skipped"), continued.content)
    }

    @Test
    fun `files changed by a writing step reach the turn bookkeeping and the batch itself is no file write`() {
        outputs["code_editing"] = { ToolResult(success = true, output = "edited", filesChanged = listOf("src/A.kt")) }
        val executor = executor()
        val call = batch("""{"steps":[{"tool":"code_editing","args":{"path":"src/A.kt"}}]}""")

        val result = run(call, executor = executor)

        assertEquals(listOf("src/A.kt"), result.filesChanged)
        assertEquals(listOf("code_editing"), result.batchSteps.map { it.first.name })
        assertFalse(executor.isFileWriteTool(BatchTool.NAME))
        val calls = listOf(call) + result.batchSteps.map { it.first }
        val results = listOf(result) + result.batchSteps.map { it.second }
        assertEquals(1, executor.countLandedFileWriteToolCalls(calls, results))
    }

    @Test
    fun `project_memory writes Refio's own notes and is not counted as a project file write`() {
        val executor = executor()

        assertTrue(executor.isWriteTool("project_memory"))
        assertFalse(executor.isFileWriteTool("project_memory"))
        assertTrue(executor.isFileWriteTool("code_editing"))
    }
}
