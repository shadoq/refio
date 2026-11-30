package pl.jclab.refio.core.services.turn

import pl.jclab.refio.core.services.hooks.HookInput
import pl.jclab.refio.core.services.hooks.HookService

/**
 * Runs the `before_turn_end` hooks when the agent is about to finish its turn. A hook that blocks
 * sends the agent back to work with the hook's reason as the instruction. Hook re-entries have
 * their own limit of [maxBlocks] per turn, apart from the completion judge's: a hook that always
 * blocks cannot keep a turn going forever, and it does not use up the judge's re-entries (nor do
 * the judge's re-entries switch the hook off).
 */
class HookTurnEndGuardian(
    private val hookService: HookService,
    private val maxBlocks: Int = DEFAULT_MAX_BLOCKS,
) : TurnCompletionGuardian {

    override val name: String = "before_turn_end_hook"

    override val hasOwnReentryLimit: Boolean = true

    override suspend fun check(context: GuardianContext): GuardianDecision {
        if (context.priorHookReentries >= maxBlocks) {
            return GuardianDecision.Pass
        }
        val decision = hookService.decide(
            "before_turn_end",
            mapOf(
                "taskId" to context.taskId,
                "mode" to context.mode.name,
                "iteration" to context.iteration.toString(),
            ),
            listener = context.listener,
            input = HookInput(userInput = context.userRequest, finalResponse = context.finalResponse),
        )
        if (!decision.blocked) {
            return GuardianDecision.Pass
        }
        val reason = decision.reason ?: "no reason given"
        return GuardianDecision.Reenter(
            nudge = "A project hook did not let the turn end yet: $reason\n" +
                "Address this before you finish, then give your final answer again.",
            reason = "before_turn_end hook: $reason",
            sharedBudget = false,
        )
    }

    companion object {
        /** How many times per turn `before_turn_end` hooks may send the agent back to work. */
        const val DEFAULT_MAX_BLOCKS = 3
    }
}
