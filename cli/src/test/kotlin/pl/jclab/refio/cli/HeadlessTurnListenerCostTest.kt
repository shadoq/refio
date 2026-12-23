package pl.jclab.refio.cli

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.services.TurnResult
import java.io.ByteArrayOutputStream
import java.io.PrintStream

class HeadlessTurnListenerCostTest {

    // What the turn loop itself spent; model calls made by tools are not in it.
    private val loopOnly = TurnResult(
        success = true, response = "done", iterations = 2, tokensIn = 1_000, tokensOut = 200, cost = 0.07,
    )

    private fun summaryLine(listener: HeadlessTurnListener, duringTurn: () -> Unit = {}): String {
        val captured = ByteArrayOutputStream()
        val original = System.err
        System.setErr(PrintStream(captured, true, Charsets.UTF_8))
        try {
            listener.onTurnStarted("task", TaskMode.AGENT, "run", null, 0)
            duringTurn()
            listener.onTurnCompleted("task", loopOnly, "run", null, 0)
        } finally {
            System.setErr(original)
        }
        return captured.toString(Charsets.UTF_8).lines().single { it.startsWith("■ turn complete") }
    }

    @Test
    fun `the summary line counts model calls made inside tools`() {
        var spend = TaskSpend(tokens = 0, costUsd = 0.0)
        val line = summaryLine(HeadlessTurnListener { spend }) { spend = TaskSpend(tokens = 9_000, costUsd = 0.25) }

        assertTrue(line.endsWith("tokens=9000, cost=\$0.2500"), line)
    }

    @Test
    fun `a resumed task reports this turn only, not what earlier turns spent`() {
        var spend = TaskSpend(tokens = 50_000, costUsd = 2.0)
        val line = summaryLine(HeadlessTurnListener { spend }) { spend = TaskSpend(tokens = 59_000, costUsd = 2.25) }

        assertTrue(line.endsWith("tokens=9000, cost=\$0.2500"), line)
    }

    @Test
    fun `without a task record the turn loop's own numbers are shown`() {
        val line = summaryLine(HeadlessTurnListener { null })

        assertTrue(line.endsWith("tokens=1200, cost=\$0.0700"), line)
    }
}
