package pl.jclab.refio.core.services.turn

/** Per invocation. Only durations and fixed phase labels enter logs. */
internal class ToolProfile(private val start: Long) {
    private var last = start
    val phases = linkedMapOf<String, Long>()
    val totalMs get() = (last - start) / 1_000_000

    @Synchronized fun mark(phase: String, now: Long = System.nanoTime()) {
        phases[phase] = (now - last) / 1_000_000
        last = now
    }
}
