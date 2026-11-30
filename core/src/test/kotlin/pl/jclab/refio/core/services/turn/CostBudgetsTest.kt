package pl.jclab.refio.core.services.turn

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** The cost limit of a message run as attempts is one ceiling for all of them, not one per attempt. */
class CostBudgetsTest {

    @Test
    fun `linked attempts are checked against what the task and all its attempts spent together`() {
        val costs = mapOf("task" to 0.10, "a1" to 0.40, "a2" to 0.30, "other" to 5.0)
        CostBudgets.link("a1", "task")
        CostBudgets.link("a2", "task")
        try {
            assertEquals("task", CostBudgets.ownerOf("a2"), "the limit of the user's task applies")
            assertEquals(0.80, CostBudgets.spent("a1") { costs.getValue(it) }, 1e-9)
            assertEquals(5.0, CostBudgets.spent("other") { costs.getValue(it) }, 1e-9, "an unlinked task counts alone")
        } finally {
            CostBudgets.unlink("a1")
            CostBudgets.unlink("a2")
        }
        assertEquals("a1", CostBudgets.ownerOf("a1"))
    }
}
