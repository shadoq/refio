package pl.jclab.refio.core.session

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.TaskStatus
import pl.jclab.refio.core.debug.TurnStopReason
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.longtask.LongTaskSpec
import pl.jclab.refio.core.services.longtask.LongTaskState
import pl.jclab.refio.core.services.longtask.LongTaskStatus
import kotlin.test.assertEquals

/**
 * History shows how each task ended. A task the user stopped must read as cancelled, not as failed:
 * Stop between two rounds of a long task ends the loop without an exception, so the turn result is
 * all the IDE has to go by.
 */
class TaskStatusAfterTurnTest {

    private fun result(success: Boolean, incomplete: Boolean = false, stopReason: TurnStopReason = TurnStopReason.UNKNOWN) =
        TurnResult(success = success, response = "", iterations = 1, tokensIn = 0, tokensOut = 0, cost = 0.0, incomplete = incomplete, stopReason = stopReason)

    @Test
    fun `a turn or loop the user stopped is cancelled, not failed`() {
        assertEquals(TaskStatus.CANCELED, taskStatusAfter(result(success = false, stopReason = TurnStopReason.CANCELLED)))
    }

    @Test
    fun `a loop that ran out of rounds is incomplete and a delivered one succeeded`() {
        assertEquals(TaskStatus.INCOMPLETE, taskStatusAfter(result(success = false, incomplete = true, stopReason = TurnStopReason.COMPLETED)))
        assertEquals(TaskStatus.SUCCESS, taskStatusAfter(result(success = true, stopReason = TurnStopReason.COMPLETED)))
        assertEquals(TaskStatus.FAILED, taskStatusAfter(result(success = false, stopReason = TurnStopReason.EXCEPTION)))
    }

    // With /until or /goal the outcome is the loop's: the last turn ending cleanly says nothing when
    // the tests still fail, so only a loop that reached its condition is a success (and exits 0 headless).
    @Test
    fun `a message that ran in rounds takes the loop's outcome, not its last turn's`() {
        val cleanTurn = result(success = true, stopReason = TurnStopReason.COMPLETED)
        val spec = LongTaskSpec(untilCommand = "npm test", goal = null, maxRounds = 12, maxMinutes = 240, maxNoProgressRounds = 3, checkTimeoutSeconds = 600)

        LongTaskStatus.values().forEach { status ->
            val expected = when (status) {
                LongTaskStatus.SUCCEEDED -> TaskStatus.SUCCESS
                LongTaskStatus.CANCELLED -> TaskStatus.CANCELED
                else -> TaskStatus.INCOMPLETE
            }
            assertEquals(expected, taskStatusAfter(cleanTurn, LongTaskState(taskId = "t1", spec = spec, status = status)), "loop $status")
        }
        assertEquals(TaskStatus.SUCCESS, taskStatusAfter(cleanTurn, loop = null), "a single turn keeps its own outcome")
    }
}
