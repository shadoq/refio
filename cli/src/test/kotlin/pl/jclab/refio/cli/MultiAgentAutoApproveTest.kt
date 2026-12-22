package pl.jclab.refio.cli

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.api.MultiAgentSessionRequest
import pl.jclab.refio.core.api.MultiAgentSessionResponse
import pl.jclab.refio.core.api.routers.MultiAgentRouter
import pl.jclab.refio.core.services.turn.CommandPrefixGate
import pl.jclab.refio.core.services.turn.ToolApprovalService
import pl.jclab.refio.core.tools.security.CommandPrefixPolicy
import pl.jclab.refio.core.services.turn.ToolApprovalService.ApprovalDecision
import pl.jclab.refio.core.services.turn.ToolApprovalService.ApprovalRequest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MultiAgentAutoApproveTest {

    @Test
    fun `auto approve reaches multi-agent runs`() = runBlocking {
        // Nobody clicks approve in a headless workflow. Without the pattern deciding, every agent's
        // command that needs approval waited out the timeout and was refused.
        val approvals = ToolApprovalService(approvalTimeoutMs = 2_000)
        val decisions = CopyOnWriteArrayList<ApprovalDecision>()
        val multiAgentRouter = mockk<MultiAgentRouter>()
        coEvery { multiAgentRouter.launchMultiAgentSession(any(), any()) } coAnswers {
            decisions += approvals.requestApproval(
                ApprovalRequest("r1", "t-coder", "run_terminal_command", mapOf("command" to "npm test"), "run the tests")
            )
            decisions += approvals.requestApproval(
                ApprovalRequest("r2", "t-reviewer", "run_terminal_command", mapOf("command" to "rm -rf build"), "clean up")
            )
            MultiAgentSessionResponse(sessionId = "s1", name = "w", status = "COMPLETED", agents = emptyList(), createdAt = 0)
        }
        val router = mockk<CoreApiRouter>()
        every { router.toolApprovalService } returns approvals
        every { router.multiAgentRouter } returns multiAgentRouter

        runMultiAgentSession(router, MultiAgentSessionRequest(name = "w", yamlDefinition = "name: w"), Regex("^npm "))

        assertEquals(ApprovalDecision.ApprovedByRule(pl.jclab.refio.core.services.turn.AutoApprover.RULE), decisions[0])
        assertTrue(decisions[1] is ApprovalDecision.NotPermitted, "a command outside the pattern is refused at once: ${decisions[1]}")
    }

    @Test
    fun `a prefix approved earlier in the TUI does not let a command outside the auto-approve pattern through`() = runBlocking {
        val approvals = ToolApprovalService(approvalTimeoutMs = 2_000)
        approvals.commandPrefixes = object : CommandPrefixGate {
            override fun approvingPrefix(command: String) = listOf("npm", "run", "build").takeIf { command.startsWith("npm run build") }
            override fun derivePrefix(command: String): List<String>? = null
            override fun addApprovedPrefix(prefix: List<String>) = false
            override fun blockMatcher() = CommandPrefixPolicy.builtInBlockMatcher
        }
        val listener = AutoApproveListener(approvals, Regex("^git status"), this)

        val decision = approvals.requestApproval(
            ApprovalRequest("r1", "t1", "run_terminal_command", mapOf("command" to "npm run build"), "build")
        )
        listener.job.cancel()

        assertTrue(decision is ApprovalDecision.NotPermitted, "--auto-approve is the only gate of a headless run: $decision")
    }

    @Test
    fun `without a pattern a headless run refuses at once what needs approval and keeps the approved prefixes`() = runBlocking {
        // Nobody can answer a prompt in a headless run. Waiting out the timeout ended the whole turn
        // as failed; a refusal tells the model and lets the turn go on.
        val approvals = ToolApprovalService(approvalTimeoutMs = 60_000)
        approvals.commandPrefixes = object : CommandPrefixGate {
            override fun approvingPrefix(command: String) = listOf("npm", "run", "build").takeIf { command.startsWith("npm run build") }
            override fun derivePrefix(command: String): List<String>? = null
            override fun addApprovedPrefix(prefix: List<String>) = false
            override fun blockMatcher() = CommandPrefixPolicy.builtInBlockMatcher
        }
        val listener = AutoApproveListener(approvals, null, this)

        val started = System.currentTimeMillis()
        val refused = approvals.requestApproval(
            ApprovalRequest("r1", "t1", "run_terminal_command", mapOf("command" to "rm -rf build"), "clean up")
        )
        val prefixed = approvals.requestApproval(
            ApprovalRequest("r2", "t1", "run_terminal_command", mapOf("command" to "npm run build"), "build")
        )
        listener.job.cancel()

        assertTrue(refused is ApprovalDecision.NotPermitted, "refused: $refused")
        assertTrue(System.currentTimeMillis() - started < 10_000, "refused without waiting for the timeout")
        assertTrue(prefixed is ApprovalDecision.ApprovedByRule, "a prefix the user approved still applies: $prefixed")
    }
}
