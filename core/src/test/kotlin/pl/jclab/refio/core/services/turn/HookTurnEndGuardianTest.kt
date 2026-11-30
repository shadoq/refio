package pl.jclab.refio.core.services.turn

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.api.TurnRunProfile
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.services.hooks.HookDecision
import pl.jclab.refio.core.services.hooks.HookService
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A `before_turn_end` hook can send the agent back to work a bounded number of times per turn, so a
 * hook that always blocks cannot loop forever. Its limit is its own: it does not use up the
 * completion judge's re-entries, and the judge's spent re-entries do not switch the hook off.
 */
class HookTurnEndGuardianTest {

    private val hookService = mockk<HookService>()

    private fun context(priorReentries: Int, priorHookReentries: Int = 0) = GuardianContext(
        taskId = "t1",
        mode = TaskMode.AGENT,
        runProfile = TurnRunProfile.DEFAULT,
        iteration = 4,
        maxIterations = 25,
        userRequest = "Fix the login bug",
        finalResponse = "Done.",
        toolsUsed = listOf("code_editing"),
        writeToolsExecutedInTurn = 1,
        verificationToolsExecutedAfterWrite = 0,
        priorReentries = priorReentries,
        toolsUsedSizeAtPriorReentry = 0,
        priorHookReentries = priorHookReentries,
    )

    @Test
    fun `a blocking hook sends the agent back with its reason`() = runBlocking {
        coEvery { hookService.decide("before_turn_end", any(), any(), any()) } returns
            HookDecision(blocked = true, reason = "Tests were not run")

        val decision = HookTurnEndGuardian(hookService).check(context(priorReentries = 0))

        assertIs<GuardianDecision.Reenter>(decision)
        assertTrue(decision.nudge.contains("Tests were not run"), decision.nudge)
    }

    @Test
    fun `an allowing hook lets the turn end`() = runBlocking {
        coEvery { hookService.decide("before_turn_end", any(), any(), any()) } returns HookDecision.ALLOW

        assertEquals(GuardianDecision.Pass, HookTurnEndGuardian(hookService).check(context(priorReentries = 0)))
    }

    @Test
    fun `a hook that always blocks sends the agent back at most its own limit`() = runBlocking {
        coEvery { hookService.decide("before_turn_end", any(), any(), any()) } returns
            HookDecision(blocked = true, reason = "never satisfied")
        val registry = GuardianRegistry(guardians = listOf(HookTurnEndGuardian(hookService)), maxReentries = 2)

        var hookReentries = 0
        while (true) {
            val decision = registry.runChecks(context(priorReentries = 0, priorHookReentries = hookReentries))
            if (decision !is GuardianDecision.Reenter) break
            assertFalse(decision.sharedBudget, "a hook re-entry is not charged to the judge's budget")
            hookReentries++
            check(hookReentries < 10) { "re-entry was not bounded" }
        }

        assertEquals(HookTurnEndGuardian.DEFAULT_MAX_BLOCKS, hookReentries)
    }

    @Test
    fun `the judge having used its re-entries does not switch the hook off`() = runBlocking<Unit> {
        coEvery { hookService.decide("before_turn_end", any(), any(), any()) } returns
            HookDecision(blocked = true, reason = "Tests were not run")
        val registry = GuardianRegistry(guardians = listOf(HookTurnEndGuardian(hookService)), maxReentries = 2)

        assertIs<GuardianDecision.Reenter>(registry.runChecks(context(priorReentries = 2)))
    }

    @Test
    fun `with the shared budget spent the judge is skipped while the hook still runs`() = runBlocking {
        coEvery { hookService.decide("before_turn_end", any(), any(), any()) } returns HookDecision.ALLOW
        var judgeAsked = false
        val judge = object : TurnCompletionGuardian {
            override val name = "judge"
            override suspend fun check(context: GuardianContext): GuardianDecision {
                judgeAsked = true
                return GuardianDecision.Reenter("keep going", "judge")
            }
        }
        val registry = GuardianRegistry(guardians = listOf(HookTurnEndGuardian(hookService), judge), maxReentries = 2)

        assertEquals(GuardianDecision.Pass, registry.runChecks(context(priorReentries = 2)))
        assertFalse(judgeAsked)
        coVerify(exactly = 1) { hookService.decide("before_turn_end", any(), any(), any()) }
    }

    @Test
    fun `hook re-entries are counted apart from the judge's`() {
        val state = TurnGuardianState()

        state.onReentry(usedToolsSize = 3, sharedBudget = false)
        state.onReentry(usedToolsSize = 4, sharedBudget = true)

        assertEquals(1, state.hookReentryCount)
        assertEquals(1, state.reentryCount)
    }
}
