package pl.jclab.refio.core.services.turn

import kotlinx.coroutines.CancellationException
import pl.jclab.refio.core.services.monitoring.GlobalMetrics

/** Who stopped a turn. Reported to `on_turn_end` hooks as `interruptedBy` (the lowercase name). */
enum class CancelSource {
    /** A person pressed Stop (IDE) or Esc (TUI). */
    USER,

    /** The client of an agent protocol session asked to cancel (ACP `session/cancel`). */
    CLIENT,

    /** The program is shutting down and ends every running turn. */
    SHUTDOWN,

    /** The turn was cancelled and nothing said by whom. */
    UNKNOWN;

    /** The value hooks receive. */
    val hookValue: String get() = name.lowercase()

    companion object {
        /**
         * The source of the cancellation [error] carries: a [TurnCancelledException] anywhere in its
         * cause chain, else the source of the pending cancellation request, else [UNKNOWN].
         */
        fun of(error: Throwable): CancelSource {
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth < MAX_CAUSE_DEPTH) {
                if (current is TurnCancelledException) return current.source
                current = current.cause
                depth++
            }
            return GlobalMetrics.cancellationSource() ?: UNKNOWN
        }

        private const val MAX_CAUSE_DEPTH = 8
    }
}

/** Cancels a turn and says who did it; pass it to `Job.cancel` in place of a bare cancel. */
class TurnCancelledException(val source: CancelSource) :
    CancellationException("Turn cancelled (${source.hookValue})")
