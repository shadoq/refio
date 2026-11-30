package pl.jclab.refio.core.services.turn

import java.util.concurrent.ConcurrentHashMap

/**
 * Tasks that spend from another task's cost budget. A message run as several attempts runs each
 * attempt as a task of its own; linked here, every attempt is checked against the cost limit of
 * the user's task and against what that task and all its attempts have spent together, so the
 * limit stays one ceiling for the whole message instead of one per attempt.
 */
object CostBudgets {
    private val owners = ConcurrentHashMap<String, String>()

    /** [taskId] spends from [ownerId]'s budget until [unlink]. */
    fun link(taskId: String, ownerId: String) {
        owners[taskId] = ownerId
    }

    fun unlink(taskId: String) {
        owners.remove(taskId)
    }

    /** The task whose limit applies to [taskId]: its owner when linked, else itself. */
    fun ownerOf(taskId: String): String = owners[taskId] ?: taskId

    /** What [taskId]'s budget has spent so far: its owner plus every task linked to that owner. */
    fun spent(taskId: String, costOf: (String) -> Double): Double {
        val owner = ownerOf(taskId)
        val linked = owners.entries.filter { it.value == owner }.map { it.key }
        return costOf(owner) + linked.sumOf(costOf)
    }
}
