package pl.jclab.refio.core.security.sandbox

import pl.jclab.refio.core.security.Confinement
import java.nio.file.Path

/**
 * Tells the model when a failure of sandboxed code looks like the sandbox's doing.
 *
 * Decided from the exit code and the output alone, without reading the system log: the operating
 * system reports a blocked write or connection with a few fixed messages. Without the note a model
 * reads "Operation not permitted" as a broken runtime and retries the same thing.
 */
object SandboxDenialHint {

    /** Messages the operating system or common runtimes print when the sandbox blocks a call. */
    val MARKERS: List<String> = listOf(
        "Operation not permitted",
        "Read-only file system",
        "Permission denied",
        "Could not resolve host",
        "Temporary failure in name resolution",
        "Network is unreachable",
    )

    /**
     * The note to append to the tool result, or null when the run was not sandboxed, succeeded, or
     * failed without any sign of the sandbox.
     */
    fun note(confinement: Confinement?, exitCode: Int, output: String): String? {
        if (confinement == null || exitCode == 0) return null
        if (MARKERS.none { output.contains(it, ignoreCase = true) }) return null
        val network = if (confinement.networkBlocked) " and the network is off" else ""
        return "[sandbox] This code ran in Refio's sandbox: it may write only in " +
            confinement.writableRoots.joinToString(", ") + network + ". The error above looks like a " +
            "sandbox block. Do not retry the same thing: write files inside the project, and fetch web " +
            "data with fetch_webpage or http_request."
    }

    /**
     * The note for a terminal command that ran in the sandbox, or null as with [note]. A command
     * cannot be rewritten into staying inside the project the way a script can, so the note names
     * the settings the user can change instead.
     */
    fun commandNote(confinement: Confinement?, exitCode: Int, output: String): String? {
        if (confinement == null || exitCode == 0) return null
        if (MARKERS.none { output.contains(it, ignoreCase = true) }) return null
        val network = if (confinement.networkBlocked) " and the network is off" else ""
        return "[sandbox] This command ran in Refio's sandbox: it may write only in " +
            confinement.writableRoots.joinToString(", ") + network + ". The error above looks like a " +
            "sandbox block. Do not retry the same command. Build tools that write to their cache in the " +
            "home directory (Gradle, Maven, npm, Cargo) fail here; tell the user, who can add the command " +
            "to execution_isolation.excluded_commands to run it outside the sandbox, or a directory to " +
            "execution_isolation.extra_writable_roots."
    }

    /** The note for protected entries the code created and Refio removed after the run. */
    fun removedEntriesNote(removed: List<Path>, toolName: String = "run_code"): String? {
        if (removed.isEmpty()) return null
        val (subject, runner) = if (toolName == "run_code") "code" to "Code" else "command" to "A command"
        return "[sandbox] The $subject created ${removed.joinToString(", ")}, which Refio reads as " +
            "configuration or instructions. $runner run with $toolName may not create them, so they were removed."
    }
}
