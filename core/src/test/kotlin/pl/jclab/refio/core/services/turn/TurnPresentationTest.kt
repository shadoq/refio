package pl.jclab.refio.core.services.turn

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.tools.DiffUtils

class TurnPresentationTest {
    @Test fun timingUsesSeparateIntervals() {
        val timing = ToolProfile(0)
        timing.mark("queue", 2_000_000)
        timing.mark("dbRunning", 122_002_000_000)
        assertEquals(122000L, timing.phases["dbRunning"])
        assertEquals(122002L, timing.totalMs)
    }

    @Test fun testCountsAreKeptWithoutModelCalls() {
        val memory = pl.jclab.refio.core.services.context.WorkingMemoryService()
        val entry = memory.extractKnowledge("run_terminal_command", emptyMap(),
            "details\n".repeat(500) + "# tests 8\n# pass 8\n# fail 0", 3).single()
        assertTrue(entry.value.contains("# pass 8"))
        assertTrue(entry.value.contains("# fail 0"))
    }

    @Test fun reverseEditsPreservesLineEndings() {
        val samples = listOf("", "a", "a\n", "a\r\n", "a\na\nb\n", "\nb\nc\n", "x\nb\nx")
        for (old in samples) for (new in samples) {
            var restored = new
            for (edit in DiffUtils.reviewRanges(old, new).asReversed()) {
                assertEquals(edit.inserted, restored.substring(edit.start, edit.end))
                restored = restored.replaceRange(edit.start, edit.end, edit.removed)
            }
            assertEquals(old, restored)
        }
    }

    @Test fun decisionsCannotOverwriteManualChanges() {
        val session = ReviewSession()
        session.record("x", "a\nb\nc", "more\nb\nd")
        val first = session.pending().single()
        assertFalse(session.decide(first, 0, true) { false })
        assertTrue(session.decide(first, 0, true) { it == "a\nb\nd" })
        assertFalse(session.decide(first, 0, true) { true })
        assertEquals(4, session.pending().single().ranges.single().start)
        session.record("x", "manual", "agent")
        assertEquals("manual", session.pending().single().original)
    }

    @Test fun acceptedHunksStayAccepted() {
        val session = ReviewSession()
        session.record("x", "a\nb\nc", "q\nb\nd")
        assertTrue(session.decide(session.pending().single(), 0, false) { true })
        session.record("x", "q\nb\nd", "q\nb\ne")
        assertEquals("q\nb\nc", session.pending().single().original)
    }

    @Test fun activityRetainsParallelOrderAndIgnoresDuplicates() {
        val a = TurnActivity()
        val x = a.begin("read")
        val y = a.begin("read")
        a.finish(y, true, null)
        a.finish(y, false, null)
        assertEquals(listOf("Running", "Done"), a.snapshot().map { it.result })
        a.finish(x, false, null)
        assertEquals(listOf("Failed", "Done"), a.snapshot().map { it.result })
    }

    @Test fun pauseIsCooperativeAndCancellable() = runTest {
        val pause = TurnPause()
        pause.toggle()
        assertEquals(TurnPause.State.REQUESTED, pause.status)
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { pause.checkpoint { false } }
        assertEquals(TurnPause.State.PAUSED, pause.status)
        pause.toggle()
        waiting.join()
        assertEquals(TurnPause.State.RUNNING, pause.status)
        pause.toggle()
        pause.checkpoint { true }
    }
}
