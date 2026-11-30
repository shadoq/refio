package pl.jclab.refio.core.services.turn

import java.util.concurrent.ConcurrentHashMap

/** The judge's verdict on a goal, with its reason when it gave one (what is missing, or why it is met). */
data class GoalVerdict(val met: Boolean, val reason: String?)

/**
 * The last verdict of the end-of-turn judge on a task's goal (`/goal`), kept until a long task reads
 * it after the round. Only a judge that actually compared the transcript with the goal records one;
 * a turn that ended without that comparison leaves nothing, so the goal is not taken as met.
 */
object GoalVerdicts {
    private val verdicts = ConcurrentHashMap<String, GoalVerdict>()
    private val reasons = ConcurrentHashMap<String, String>()
    private val awaited: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun record(taskId: String, met: Boolean) {
        verdicts[taskId] = GoalVerdict(met, reasons.remove(taskId))
    }

    /** The reason the judge gave in its last call on [taskId]; [record] attaches it to the verdict. */
    fun noteReason(taskId: String, reason: String?) {
        if (reason.isNullOrBlank()) {
            reasons.remove(taskId)
        } else {
            reasons[taskId] = reason
        }
    }

    /**
     * A long task will read the verdict on [taskId]'s next turn. Until it does, even a turn that
     * ends on a question gets judged: nobody answers that question before the round's check.
     */
    fun await(taskId: String) {
        verdicts.remove(taskId)
        reasons.remove(taskId)
        awaited.add(taskId)
    }

    fun isAwaited(taskId: String): Boolean = taskId in awaited

    /** The verdict recorded since the last [take] or [clear], or null when none was. Ends the wait. */
    fun take(taskId: String): Boolean? = takeVerdict(taskId)?.met

    /** Like [take], with the judge's reason. */
    fun takeVerdict(taskId: String): GoalVerdict? {
        awaited.remove(taskId)
        reasons.remove(taskId)
        return verdicts.remove(taskId)
    }

    fun clear(taskId: String) {
        verdicts.remove(taskId)
        reasons.remove(taskId)
        awaited.remove(taskId)
    }
}
