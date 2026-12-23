package pl.jclab.refio.core.services.turn

import pl.jclab.refio.core.tools.base.ChangeSummary
import java.util.concurrent.atomic.AtomicLong

class TurnActivity {
    data class Entry(val id: Long, val tool: String, val result: String)
    private val sequence = AtomicLong()
    private val entries = linkedMapOf<Long, Entry>()

    @Synchronized fun begin(tool: String): Long {
        val id = sequence.incrementAndGet()
        entries[id] = Entry(id, tool, "Running")
        if (entries.size > 64) entries.remove(entries.keys.first())
        return id
    }

    @Synchronized fun finish(id: Long, success: Boolean, change: ChangeSummary?) {
        val entry = entries[id]?.takeIf { it.result == "Running" } ?: return
        val status = when {
            !success -> "Failed"
            change == null -> "Done"
            else -> "+${change.addedLines} -${change.removedLines}"
        }
        entries[id] = entry.copy(result = status)
    }

    @Synchronized fun snapshot() = entries.values.toList()
}
