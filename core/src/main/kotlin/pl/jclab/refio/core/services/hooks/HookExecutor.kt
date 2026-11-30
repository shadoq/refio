package pl.jclab.refio.core.services.hooks

import pl.jclab.refio.core.logging.dualLogger
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.TimeUnit

private val logger = dualLogger("HookExecutor")

/**
 * Runs hook commands. A command runs in [workingDir] (the project root when there is one), gets
 * the hook payload on stdin and `REFIO_*` variables in its environment. `{key}` placeholders in
 * the command are replaced with shell-quoted values, so a value can never break out into a
 * second command.
 */
class HookExecutor(
    private val workingDir: Path? = null,
    private val isWindows: Boolean = System.getProperty("os.name").lowercase().contains("win"),
) {

    data class CommandResult(
        val success: Boolean,
        val output: String? = null,
        val error: String? = null,
        /** The process exit code; null when the command timed out or could not start. */
        val exitCode: Int? = null,
        /** The command's stderr, trimmed; null when the command did not finish. */
        val stderr: String? = null,
    )

    fun runCommand(
        command: String,
        variables: Map<String, String>,
        timeoutMs: Long = 30_000,
        stdin: String? = null,
        environment: Map<String, String> = emptyMap(),
    ): CommandResult {
        val substituted = substituteVariables(command, variables) { quoteForShell(it) }
        return try {
            val processBuilder = if (isWindows) {
                ProcessBuilder("cmd", "/c", substituted)
            } else {
                ProcessBuilder("sh", "-c", substituted)
            }
            processBuilder.redirectErrorStream(false)
            workingDir?.let { processBuilder.directory(it.toFile()) }
            val env = processBuilder.environment()
            env.putAll(environment)
            workingDir?.let { env[ENV_PROJECT_DIR] = it.toAbsolutePath().toString() }

            val process = processBuilder.start()

            // Feed stdin on its own thread: a hook that never reads it must not stall us once the
            // pipe buffer is full, and a hook that exits early closes the pipe under us.
            val stdinThread = Thread {
                try {
                    process.outputStream.use { out ->
                        if (stdin != null) {
                            out.write(stdin.toByteArray(Charsets.UTF_8))
                        }
                    }
                } catch (_: IOException) {
                    // The hook did not read its input; that is its choice.
                }
            }
            stdinThread.start()

            // Read streams in separate threads to avoid deadlock when OS pipe buffer fills
            var stdout = ""
            var stderr = ""
            val stdoutThread = Thread {
                stdout = process.inputStream.bufferedReader().readText().trim()
            }
            val stderrThread = Thread {
                stderr = process.errorStream.bufferedReader().readText().trim()
            }
            stdoutThread.start()
            stderrThread.start()

            val completed = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)

            if (!completed) {
                process.destroyForcibly()
                stdinThread.interrupt()
                stdoutThread.interrupt()
                stderrThread.interrupt()
                logger.warn { "[HOOK] Command timed out after ${timeoutMs}ms: $substituted" }
                return CommandResult(success = false, error = "Timeout after ${timeoutMs}ms")
            }

            stdinThread.join(5000)
            stdoutThread.join(5000)
            stderrThread.join(5000)

            val exitCode = process.exitValue()

            if (exitCode != 0) {
                logger.warn { "[HOOK] Command exited with code $exitCode: $substituted, stderr: $stderr" }
                CommandResult(
                    success = false, output = stdout, error = "Exit code $exitCode: $stderr",
                    exitCode = exitCode, stderr = stderr,
                )
            } else {
                CommandResult(success = true, output = stdout, exitCode = 0, stderr = stderr)
            }
        } catch (e: Exception) {
            logger.warn { "[HOOK] Command execution failed: ${e.message}" }
            CommandResult(success = false, error = e.message)
        }
    }

    fun notify(
        message: String,
        variables: Map<String, String>,
        callback: (String) -> Unit
    ) {
        // A notice is text for a person, not a command: values go in as they are.
        val substituted = substituteVariables(message, variables) { it }
        try {
            callback(substituted)
        } catch (e: Exception) {
            logger.warn { "[HOOK] Notify callback failed: ${e.message}" }
        }
    }

    /**
     * Quotes [value] as a single argument. POSIX: always single quotes, with an embedded quote
     * written as `'\''`. Windows `cmd`: a value made only of plain characters is left as is
     * (so `echo {toolName}` prints the bare name), anything else is wrapped in double quotes
     * with inner double quotes doubled. `cmd` still expands `%NAME%` inside quotes,
     * so on Windows this is best effort; prefer reading values from stdin there.
     */
    internal fun quoteForShell(value: String): String {
        if (isWindows) {
            if (value.isNotEmpty() && value.all { it.isLetterOrDigit() || it in WINDOWS_PLAIN_CHARS }) {
                return value
            }
            return "\"" + value.replace("\"", "\"\"") + "\""
        }
        return "'" + value.replace("'", "'\\''") + "'"
    }

    /** Single pass, so a value that itself contains `{otherKey}` is never expanded again. */
    private fun substituteVariables(
        template: String,
        variables: Map<String, String>,
        transform: (String) -> String,
    ): String = PLACEHOLDER.replace(template) { match ->
        val value = variables[match.groupValues[1]]
        if (value == null) match.value else transform(value)
    }

    companion object {
        const val ENV_PROJECT_DIR = "REFIO_PROJECT_DIR"
        private val PLACEHOLDER = Regex("""\{([A-Za-z0-9_]+)\}""")
        private const val WINDOWS_PLAIN_CHARS = "_-.:/\\=+,@"
    }
}
