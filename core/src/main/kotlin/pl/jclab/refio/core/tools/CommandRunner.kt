package pl.jclab.refio.core.tools

import java.nio.file.Path

/**
 * Runs a shell command for `run_terminal_command` somewhere other than a local process, such as in
 * the terminal of an IDE connected over the Agent Client Protocol. The tool has already checked the
 * command against its rules and the approval has already happened; the runner only executes.
 */
fun interface CommandRunner {
    /** Runs [request]; null means this runner does not take it and the tool starts a local process. */
    suspend fun run(request: CommandRunRequest): CommandRunResult?
}

data class CommandRunRequest(
    /** The command as the model wrote it. */
    val command: String,
    /** [command] wrapped in the platform shell: the program first, then its arguments. */
    val shellCommand: List<String>,
    /** Absolute project root the command runs in. */
    val workingDirectory: Path,
    val timeoutSeconds: Long,
    /** Output beyond this many characters is not needed; the tool cuts it anyway. */
    val maxOutputChars: Int,
    /** Task whose turn runs the command, when known. */
    val taskId: String?,
)

data class CommandRunResult(
    val output: String,
    /** Null when the command ended on a signal or never reported an exit code. */
    val exitCode: Int?,
    val timedOut: Boolean = false,
    /** True when the runner itself dropped part of the output. */
    val outputTruncated: Boolean = false,
)
