package pl.jclab.refio.core.services.hooks

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import pl.jclab.refio.core.logging.dualLogger
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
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
        /** True when the command ran past its time limit and was killed with its child processes. */
        val timedOut: Boolean = false,
        /** True when stdout was longer than [MAX_OUTPUT_BYTES] and [output] holds only its start. */
        val outputTruncated: Boolean = false,
    )

    /**
     * Runs [command] and waits for it at most [timeoutMs]. On timeout, and when the calling
     * coroutine is cancelled, the command and every process it started are killed. A process
     * that detached itself from the command (a double fork) is no longer its descendant and
     * survives. Each output stream keeps its first [MAX_OUTPUT_BYTES]; the rest is read and
     * dropped, so a chatty command never stalls on a full pipe.
     */
    suspend fun runCommand(
        command: String,
        variables: Map<String, String>,
        timeoutMs: Long = 30_000,
        stdin: String? = null,
        environment: Map<String, String> = emptyMap(),
    ): CommandResult {
        val substituted = substituteVariables(command, variables) { quoteForShell(it) }
        val process = try {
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
            processBuilder.start()
        } catch (e: Exception) {
            logger.warn { "[HOOK] Command could not start: ${e.message}" }
            return CommandResult(success = false, error = e.message ?: e.javaClass.simpleName)
        }

        // Feed stdin on its own thread: a hook that never reads it must not stall us once the
        // pipe buffer is full, and a hook that exits early closes the pipe under us.
        val stdinThread = daemonThread("hook-stdin") {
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
        // Read streams in separate threads to avoid deadlock when OS pipe buffer fills
        val stdoutReader = CappedReader(process.inputStream)
        val stderrReader = CappedReader(process.errorStream)
        val stdoutThread = daemonThread("hook-stdout") { stdoutReader.run() }
        val stderrThread = daemonThread("hook-stderr") { stderrReader.run() }

        try {
            val completed = runInterruptible(Dispatchers.IO) {
                process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            }
            if (!completed) {
                killTree(process)
                logger.warn { "[HOOK] Command timed out after ${timeoutMs}ms: $substituted" }
                return CommandResult(success = false, error = "Timeout after ${timeoutMs}ms", timedOut = true)
            }
        } finally {
            // Cancelled while waiting (the turn was stopped): the hook goes with it.
            if (process.isAlive) killTree(process)
        }

        stdinThread.join(STREAM_JOIN_MS)
        stdoutThread.join(STREAM_JOIN_MS)
        stderrThread.join(STREAM_JOIN_MS)

        val stdout = stdoutReader.text().trim()
        val stderr = stderrReader.text().trim()
        val exitCode = process.exitValue()
        val truncated = stdoutReader.truncated

        return if (exitCode != 0) {
            logger.warn { "[HOOK] Command exited with code $exitCode: $substituted, stderr: $stderr" }
            CommandResult(
                success = false, output = stdout, error = "Exit code $exitCode: $stderr",
                exitCode = exitCode, stderr = stderr, outputTruncated = truncated,
            )
        } else {
            CommandResult(success = true, output = stdout, exitCode = 0, stderr = stderr, outputTruncated = truncated)
        }
    }

    /** Kills the descendants first: once the shell is gone they are no longer its descendants. */
    private fun killTree(process: Process) {
        runCatching { process.descendants().forEach { it.destroyForcibly() } }
            .onFailure { logger.warn { "[HOOK] Could not kill the hook's child processes: ${it.message}" } }
        process.destroyForcibly()
    }

    private fun daemonThread(name: String, body: () -> Unit): Thread =
        Thread(body, name).apply {
            isDaemon = true
            start()
        }

    /** Keeps the first [MAX_OUTPUT_BYTES] of a stream and reads the rest to the end without keeping it. */
    private class CappedReader(private val stream: InputStream) {
        private val kept = ByteArrayOutputStream()
        @Volatile var truncated = false
            private set

        fun run() {
            try {
                stream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        val room = MAX_OUTPUT_BYTES - kept.size()
                        if (room > 0) {
                            synchronized(kept) { kept.write(buffer, 0, minOf(room, read)) }
                        }
                        if (read > room) truncated = true
                    }
                }
            } catch (_: IOException) {
                // The process was killed and its pipe closed; what was read so far stays.
            }
        }

        fun text(): String = synchronized(kept) { kept.toString(Charsets.UTF_8) }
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

        /** How much of each output stream (stdout, stderr) a hook's result keeps. */
        const val MAX_OUTPUT_BYTES = 64 * 1024

        /** How long to wait for the stream threads once the process has ended. */
        private const val STREAM_JOIN_MS = 5_000L
        private val PLACEHOLDER = Regex("""\{([A-Za-z0-9_]+)\}""")
        private const val WINDOWS_PLAIN_CHARS = "_-.:/\\=+,@"
    }
}
