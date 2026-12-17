package pl.jclab.refio.core.services.turn

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.ExecutionMode
import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.TaskStatus
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.services.SnapshotService
import pl.jclab.refio.core.services.ToolExecutor
import pl.jclab.refio.core.services.ToolResultSummarizer
import pl.jclab.refio.core.services.TurnLoopConfig
import pl.jclab.refio.core.services.hooks.HookDecision
import pl.jclab.refio.core.services.hooks.HookService
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.base.ToolResult
import java.time.Duration
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A `before_tool` hook that blocks keeps the tool from running and tells the model why, the way a
 * refused permission does. An `after_tool` hook that blocks cannot undo the call, so its reason is
 * added to the result the model reads.
 */
class TurnToolExecutorHookTest {

    private val toolExecutor = mockk<ToolExecutor>()
    private val toolRegistry = mockk<ToolRegistry>()
    private val subtaskRepository = mockk<SubtaskRepository>(relaxed = true)
    private val hookService = mockk<HookService>()
    private val listener = mockk<TurnEventListener>(relaxed = true)
    private lateinit var executor: TurnToolExecutor
    private lateinit var config: TurnLoopConfig

    private val call = ToolCallData(id = "c1", name = "run_terminal_command", arguments = """{"command":"git push --force"}""")

    @BeforeEach
    fun setup() {
        executor = TurnToolExecutor(
            toolExecutor = toolExecutor,
            toolRegistry = toolRegistry,
            subtaskRepository = subtaskRepository,
            toolResultSummarizer = mockk<ToolResultSummarizer>(relaxed = true),
            snapshotService = mockk<SnapshotService>(relaxed = true),
            hookService = hookService
        )
        config = mockk(relaxed = true)
        every { config.enableSnapshots } returns false
        every { config.toolTimeout } returns Duration.ofSeconds(60)
        every { config.networkToolTimeout } returns Duration.ofSeconds(60)
        every { toolRegistry.toSubtaskKind(any()) } returns SubtaskKind.PLAN_STEP
        every { toolRegistry.getTool(any()) } returns mockk<Tool>(relaxed = true).also {
            every { it.mode } returns ToolMode.READ_ONLY
        }
        coEvery { hookService.trigger(any(), any(), any(), any()) } returns Unit
        coEvery { hookService.decide(any(), any(), any(), any()) } returns HookDecision.ALLOW
    }

    private fun run() = runBlocking {
        executor.executeSingleTool(
            taskId = "t1", toolCall = call, subtaskId = "s1",
            listener = listener, iteration = 1, _config = config,
            mode = TaskMode.AGENT, executionMode = ExecutionMode.AUTO,
            runId = "r1", depth = 0, profileOverrides = null, _subtaskIds = emptyMap()
        )
    }

    @Test
    fun `a blocking before_tool hook stops the call and gives the model the reason`() {
        coEvery { hookService.decide("before_tool", any(), any(), any()) } returns
            HookDecision(blocked = true, reason = "force push is not allowed")

        val result = run()

        assertFalse(result.success)
        assertTrue(result.notPermitted, "A hook block is a refusal, not a tool error")
        assertTrue(result.content.contains("Blocked by a hook: force push is not allowed"), result.content)
        coVerify(exactly = 0) { toolExecutor.executeTool(any(), any()) }
        verify { listener.onToolExecutionCompleted("t1", call, result.content, false) }
        verify { subtaskRepository.updateStatus("s1", TaskStatus.FAILED) }
    }

    @Test
    fun `a call a before_tool hook refuses is never put to the user for approval`() {
        val approvals = mockk<ToolApprovalService>()
        val permissions = mockk<pl.jclab.refio.core.services.ToolPermissionsService>()
        every { permissions.getPermission("run_terminal_command", TaskMode.AGENT, "t1") } returns
            pl.jclab.refio.core.services.PermissionLevel.ASK
        executor = TurnToolExecutor(
            toolExecutor = toolExecutor,
            toolRegistry = toolRegistry,
            subtaskRepository = subtaskRepository,
            toolResultSummarizer = mockk<ToolResultSummarizer>(relaxed = true),
            snapshotService = mockk<SnapshotService>(relaxed = true),
            hookService = hookService,
            approvalService = approvals,
            permissionsService = permissions,
        )
        coEvery { hookService.decide("before_tool", any(), any(), any()) } returns
            HookDecision(blocked = true, reason = "force push is not allowed")

        val result = run()

        assertTrue(result.notPermitted, result.content)
        coVerify(exactly = 0) { approvals.requestApproval(any()) }
        coVerify(exactly = 0) { toolExecutor.executeTool(any(), any()) }
    }

    @Test
    fun `a blocking after_tool hook adds its note to the result`() {
        coEvery { toolExecutor.executeTool(any(), any()) } returns ToolResult(success = true, output = "pushed")
        coEvery { hookService.decide("after_tool", any(), any(), any()) } returns
            HookDecision(blocked = true, reason = "remember to open a pull request")

        val result = run()

        assertTrue(result.success)
        assertTrue(result.content.contains("pushed"), result.content)
        assertTrue(result.content.endsWith("Hook note: remember to open a pull request"), result.content)
    }
}
