package pl.jclab.refio.core.services.attempts

import java.nio.file.Path

/** What one attempt changed: a unified diff to compare attempts by, and the files it touched. */
data class AttemptChanges(
    val diff: String,
    val files: List<String>,
    /** Where the attempt's change is kept for the user to look at after the run. */
    val savedAt: Path?,
)

/** The isolation could not be set up, e.g. the project is too large to copy. */
class AttemptSetupException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** An isolation that shares the project could not undo an attempt: later attempts would start on top of it. */
class AttemptRestoreException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Keeps the attempts of one message from overwriting each other's files. Call order: [prepare]
 * once, then for each attempt its run followed by [collect], then [apply] for the chosen one (or
 * none), and [cleanup] always.
 */
interface AttemptIsolation {
    /** Short name for the summary and the logs. */
    val name: String

    /** Whether attempts may run at the same time. */
    val parallel: Boolean

    /** Sets up [count] attempts and returns the directory each one works in, in order. */
    fun prepare(count: Int): List<Path>

    /** Records what attempt [index] changed; an isolation that shares the project also undoes it here. */
    fun collect(index: Int): AttemptChanges

    /** Brings the change of attempt [index] into the project. */
    fun apply(index: Int)

    /** Removes what [prepare] set up; the saved changes stay. */
    fun cleanup()
}
