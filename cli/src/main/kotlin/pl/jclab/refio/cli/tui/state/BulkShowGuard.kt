package pl.jclab.refio.cli.tui.state

/**
 * `a` / `n` on the Models tab change every listed model. Without a filter that is hundreds of models,
 * the most expensive ones included, so a list longer than [LIMIT] needs the same key pressed twice
 * within [WINDOW_MS]; the first press only says what the second would do.
 */
internal class BulkShowGuard(private val now: () -> Long = System::currentTimeMillis) {

    private var armed: Boolean? = null
    private var armedAt = 0L

    /** True when the change may run now; false arms it for a second press. */
    fun confirm(shown: Boolean, count: Int): Boolean {
        if (count <= LIMIT) return true
        val t = now()
        if (armed == shown && t - armedAt <= WINDOW_MS) {
            armed = null
            return true
        }
        armed = shown
        armedAt = t
        return false
    }

    companion object {
        const val LIMIT = 20
        const val WINDOW_MS = 3_000L
    }
}
