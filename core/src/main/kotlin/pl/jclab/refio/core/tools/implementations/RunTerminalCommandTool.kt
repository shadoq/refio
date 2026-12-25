package pl.jclab.refio.core.tools.implementations

import pl.jclab.refio.core.security.ChildEnvironment
import pl.jclab.refio.core.security.Confinement
import pl.jclab.refio.core.security.ExecutionIntent
import pl.jclab.refio.core.security.ExecutionIsolationMode
import pl.jclab.refio.core.security.ExecutionIsolationUnavailable
import pl.jclab.refio.core.security.ExecutionSandbox
import pl.jclab.refio.core.security.HostExecutionSandbox
import pl.jclab.refio.core.security.PreparedProcess
import pl.jclab.refio.core.security.sandbox.CommandIsolationPolicy
import pl.jclab.refio.core.security.sandbox.SandboxDenialHint
import pl.jclab.refio.core.tools.CommandRunRequest
import pl.jclab.refio.core.tools.CommandRunResult
import pl.jclab.refio.core.tools.CommandRunner
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult
import pl.jclab.refio.core.tools.security.CommandLimits
import pl.jclab.refio.core.tools.security.CommandRuleMatcher
import pl.jclab.refio.core.tools.security.HeadTailOutputBuffer
import pl.jclab.refio.core.tools.security.RuleAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.ProcessTreeTracker
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private val logger = dualLogger("RunTerminalCommandTool")

/**
 * Run Terminal Command Tool - executes shell commands
 *
 * Parameters:
 * - command: Shell command to execute
 *
 * Security:
 * - Command rule matcher (regex-based ALLOW/BLOCK/ASK) validates commands
 * - Execution timeout enforced
 * - Output size limits
 * - Runs in project root directory
 */
class RunTerminalCommandTool(
    private val sandbox: PathSandbox,
    private val limits: CommandLimits,
    private val commandRuleMatcher: CommandRuleMatcher,
    /**
     * Starts the process under an execution policy. This tool runs the user's own toolchain - their
     * build, their tests, their commands - so by default the intent is
     * [ExecutionIntent.PROJECT_TOOLCHAIN] and the approval gate stays the control here. Only when the
     * user opted in through [commandIsolationPolicy] is a command confined in the OS sandbox, with
     * the real JDK and dependencies still in reach.
     */
    private val executionSandbox: ExecutionSandbox = HostExecutionSandbox { ExecutionIsolationMode.OFF },
    /**
     * Runs the command elsewhere, e.g. in the terminal of an IDE connected over ACP. Null, or a
     * runner that declines a command, means a local process as before.
     */
    private val commandRunner: CommandRunner? = null,
    /** Takes secret-looking variables out of the command's environment. */
    private val childEnvironment: ChildEnvironment = ChildEnvironment(),
    /**
     * Decides whether a command runs on the host or confined, see [CommandIsolationPolicy]. Null
     * keeps every command on the host.
     */
    private val commandIsolationPolicy: CommandIsolationPolicy? = null,
) : Tool {

    override val name = "run_terminal_command"
    override val description = "Execute a shell command in the project directory."
    override val mode = ToolMode.WRITE
    override val category = ToolCategory.EXECUTION
    override val selectionHint =
        "OS-level commands: git, gradle, npm, docker, build/test runners. " +
        "Avoid inline `python -c \"...\"` on Windows — prefer run_code when available."

    override fun validateParams(params: Map<String, Any>) {
        if (params["command"] == null || (params["command"] as? String).isNullOrBlank()) {
            throw IllegalArgumentException("Parameter 'command' is required and cannot be empty")
        }
    }

    override suspend fun execute(params: Map<String, Any>): ToolResult = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()

        try {
            // Extract parameters with safe casting
            val command = params["command"] as? String
                ?: return@withContext ToolResult.error("Missing required parameter: 'command'")

            // Optional timeout override from LLM (clamped to safe bounds)
            val effectiveTimeout = (params["timeout_seconds"] as? Number)?.toLong()
                ?.coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS)
                ?: limits.timeoutSeconds

            // Check command rules (regex-based ALLOW/BLOCK/ASK)
            val ruleResult = commandRuleMatcher.match(command)
            when (ruleResult.action) {
                RuleAction.BLOCK -> {
                    val desc = ruleResult.matchedRule?.description ?: "blocked by security policy"
                    logger.warn { "Blocked command by rule: reason='$desc', command='$command'" }
                    return@withContext ToolResult.error("Command blocked: $desc")
                }
                RuleAction.ALLOW -> {
                    logger.debug { "Command allowed by rule: ${ruleResult.matchedRule?.description}, command='$command'" }
                }
                RuleAction.ASK -> {
                    // ASK is handled at TurnToolExecutor level (PermissionLevel.ASK).
                    // At tool level, we allow execution — the approval already happened.
                    logger.debug { "Command ASK rule (pre-approved): ${ruleResult.matchedRule?.description}, command='$command'" }
                }
            }

            // Prepare shell command
            val shellCommand = getShellCommand(command)
            val workingDir = sandbox.resolve(".").toAbsolutePath()

            logger.info { "Executing command: '$command', workingDir='$workingDir', shell=${shellCommand[0]}" }

            val policy = commandIsolationPolicy?.forCommand(command, workingDir)
                ?: CommandIsolationPolicy.hostPolicy(workingDir)
            // A command that has to be confined (or refused) never goes to an IDE terminal, which
            // would run it on the host: it runs here instead.
            val keepLocal = executionSandbox.requiresLocalProcess(policy)
            val delegated = if (keepLocal) null else commandRunner?.run(
                CommandRunRequest(
                    command = command,
                    shellCommand = shellCommand,
                    workingDirectory = workingDir,
                    timeoutSeconds = effectiveTimeout,
                    maxOutputChars = limits.maxOutputSize,
                    taskId = params[ToolInternalParams.TASK_ID] as? String,
                )
            )
            if (delegated != null) {
                return@withContext delegatedResult(command, delegated, effectiveTimeout, (System.currentTimeMillis() - startTime).toInt())
            }

            // Execute command
            val prepared = executionSandbox.prepare(shellCommand, policy)
            try {
                return@withContext runPrepared(prepared, command, effectiveTimeout, startTime)
            } finally {
                prepared.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExecutionIsolationUnavailable) {
            // A deliberate refusal, not a broken command: say so plainly, or the model keeps retrying.
            logger.warn { "[EXECUTION_ISOLATION] Refused to run a terminal command: ${e.message}" }
            return@withContext ToolResult.error(e.message ?: "Command refused: no isolation backend available.")
        } catch (e: Exception) {
            logger.error(e) { "Failed to execute command" }
            return@withContext ToolResult.error("Command execution failed: ${e.message}")
        }
    }

    /** Runs a process [prepared] for [command] and builds the tool result. */
    private fun runPrepared(prepared: PreparedProcess, command: String, effectiveTimeout: Long, startTime: Long): ToolResult {
        val confinement = prepared.confinement
        val processBuilder = prepared.processBuilder.redirectErrorStream(true)
        // Force UTF-8 stdio for child processes (e.g. `python -c`) so non-ASCII output
        // is not mangled by the platform default code page before the JVM reads UTF-8.
        processBuilder.environment().apply {
            put("PYTHONUTF8", "1")
            put("PYTHONIOENCODING", "utf-8")
        }
        val removedVariables = childEnvironment.scrub(processBuilder.environment())
        if (removedVariables.isNotEmpty()) {
            logger.debug { "Removed from the command's environment: ${removedVariables.joinToString(", ")}" }
        }
        val process = processBuilder.start()

        // Retain the descendant tree while the process is alive. A backgrounded child (e.g.
        // `python app.py &`) shares stdout with the shell; a non-interactive `sh -c` has no job
        // control, so `kill %1` in the command is a no-op and the child survives as an orphan
        // holding the stdout pipe open. The tracker lets us reap that orphan later even after it
        // reparents away from the shell on exit.
        val processTree = ProcessTreeTracker(process, threadName = "rtc-descendants")

        // Drain stdout/stderr on a dedicated thread so we never block the coroutine indefinitely.
        // Decode as UTF-8 explicitly: the Windows console emits OEM/ANSI bytes that the JVM
        // (default UTF-8 since JEP 400) would otherwise turn into replacement characters.
        // Output over the limit keeps its beginning and its end: a long build prints its errors last.
        val outputBuffer = HeadTailOutputBuffer(limits.maxOutputSize)
        val reader = thread(isDaemon = true, name = "rtc-reader") {
            try {
                process.inputStream.bufferedReader(Charsets.UTF_8).use { br ->
                    val buffer = CharArray(READER_CHUNK_CHARS)
                    while (true) {
                        val read = br.read(buffer)
                        if (read < 0) {
                            break
                        }
                        synchronized(outputBuffer) {
                            outputBuffer.append(buffer, 0, read)
                        }
                    }
                }
            } catch (streamClosed: Exception) {
                // Stream was closed (e.g. process tree destroyed) - stop draining.
            }
        }

        fun snapshotOutput(): String = synchronized(outputBuffer) { outputBuffer.text() }
        fun outputLength(): Int = synchronized(outputBuffer) { outputBuffer.totalChars.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }

        // Wait for the shell to finish within the wall-clock timeout.
        val completed = process.waitFor(effectiveTimeout, TimeUnit.SECONDS)
        processTree.close()

        if (!completed) {
            // Timeout: kill the whole tree (shell + any orphaned child) so nothing lingers,
            // then collect whatever output was captured before the deadline.
            processTree.destroyTree()
            reader.join(READER_FINAL_GRACE_MS)
            val truncatedPartial = snapshotOutput()
            val partialLength = outputLength()
            val duration = (System.currentTimeMillis() - startTime).toInt()
            val removedOnTimeout = removeCreatedProtectedEntries(prepared)

            logger.warn { "Command timed out after ${effectiveTimeout}s: $command, partial output=$partialLength chars; process tree killed" }

            val message = buildString {
                append("Command timed out after $effectiveTimeout seconds; process tree killed ")
                append("(a backgrounded server may have kept output open).")
                if (truncatedPartial.isNotBlank()) {
                    append("\n\nPartial output before timeout:\n")
                    append(truncatedPartial)
                }
                SandboxDenialHint.removedEntriesNote(removedOnTimeout, name)?.let { append("\n\n").append(it) }
            }

            return ToolResult(
                success = false,
                output = message,
                exitCode = -1,
                durationMs = duration,
                metadata = mapOf(
                    "command" to command,
                    "timed_out" to true,
                    "timeout_seconds" to effectiveTimeout,
                    "partial_output_length" to partialLength
                ) + sandboxMetadata(confinement, removedOnTimeout)
            )
        }

        // The shell exited, but a backgrounded orphan may still hold the stdout pipe open,
        // which would block the reader forever. Give the reader a short grace to flush buffered
        // output; if it is still blocked, reap the surviving tree so the pipe closes.
        reader.join(READER_DRAIN_GRACE_MS)
        val orphanReaped = reader.isAlive
        if (orphanReaped) {
            logger.warn { "Command exited but left a child holding stdout open: $command; killing surviving process tree" }
            processTree.destroyTree()
            reader.join(READER_FINAL_GRACE_MS)
        }

        // Already cut to the output limit, beginning and end kept.
        val truncatedOutput = snapshotOutput()
        val outputLength = outputLength()
        val exitCode = process.exitValue()
        val duration = (System.currentTimeMillis() - startTime).toInt()
        val removedProtected = removeCreatedProtectedEntries(prepared)
        val denialNote = SandboxDenialHint.commandNote(confinement, exitCode, truncatedOutput)
        val sandboxNotes = listOfNotNull(denialNote, SandboxDenialHint.removedEntriesNote(removedProtected, name))
        val shownOutput = if (sandboxNotes.isEmpty()) {
            truncatedOutput
        } else {
            truncatedOutput + "\n\n" + sandboxNotes.joinToString("\n")
        }

        logger.info { "Command completed: exitCode=$exitCode, output=$outputLength chars, ${duration}ms" }

        return ToolResult(
            success = exitCode == 0,
            output = shownOutput,
            error = if (exitCode == 0) null else describeFailure(command, exitCode, shownOutput),
            exitCode = exitCode,
            durationMs = duration,
            metadata = mapOf(
                "command" to command,
                "exit_code" to exitCode,
                "output_length" to outputLength,
                "truncated" to (outputLength > limits.maxOutputSize),
                "orphan_reaped" to orphanReaped
            ) + sandboxMetadata(confinement, removedProtected) +
                (if (confinement != null) mapOf("sandbox_denial_likely" to (denialNote != null)) else emptyMap())
        )
    }

    /** Deletes protected entries a sandboxed command created; logged, because Refio reads them as configuration. */
    private fun removeCreatedProtectedEntries(prepared: PreparedProcess): List<java.nio.file.Path> =
        prepared.removeCreatedProtectedEntries().also { removed ->
            if (removed.isNotEmpty()) {
                logger.warn { "[EXECUTION_ISOLATION] A sandboxed command created protected entries, removed: $removed" }
            }
        }

    /** Metadata of a sandboxed run; empty for a run on the host, so its result stays as before. */
    private fun sandboxMetadata(confinement: Confinement?, removed: List<java.nio.file.Path>): Map<String, Any> {
        if (confinement == null) return emptyMap()
        return buildMap {
            put("sandboxed", true)
            put("sandbox_backend", confinement.backend)
            if (removed.isNotEmpty()) put("protected_entries_removed", removed.map { it.toString() })
        }
    }

    /** The tool result for a command a [CommandRunner] ran, cut to the same output limit as a local run. */
    private fun delegatedResult(command: String, run: CommandRunResult, timeoutSeconds: Long, durationMs: Int): ToolResult {
        val cut = run.output.length > limits.maxOutputSize
        val output = HeadTailOutputBuffer.cut(run.output, limits.maxOutputSize)
        if (run.timedOut) {
            logger.warn { "Command timed out after ${timeoutSeconds}s in the client terminal: $command" }
            val message = buildString {
                append("Command timed out after $timeoutSeconds seconds; the terminal was killed.")
                if (output.isNotBlank()) {
                    append("\n\nPartial output before timeout:\n").append(output)
                }
            }
            return ToolResult(
                success = false,
                output = message,
                exitCode = -1,
                durationMs = durationMs,
                metadata = mapOf("command" to command, "timed_out" to true, "timeout_seconds" to timeoutSeconds, "client_terminal" to true)
            )
        }
        val exitCode = run.exitCode ?: -1
        logger.info { "Command completed in the client terminal: exitCode=$exitCode, output=${run.output.length} chars, ${durationMs}ms" }
        return ToolResult(
            success = exitCode == 0,
            output = output,
            error = if (exitCode == 0) null else describeFailure(command, exitCode, output),
            exitCode = exitCode,
            durationMs = durationMs,
            metadata = mapOf(
                "command" to command,
                "exit_code" to exitCode,
                "output_length" to run.output.length,
                "truncated" to (cut || run.outputTruncated),
                "client_terminal" to true
            )
        )
    }

    /**
     * Get shell command for current OS
     */
    /**
     * Builds the failure text for a command that exited non-zero.
     *
     * A non-zero exit is not always a malfunction: `grep -c` exits 1 while printing a perfectly
     * valid count of `0`. Passing the raw output on as the failure reason turns that answer into
     * a bare "Error: 0" and drops the exit code, the one value that tells the two cases apart.
     */
    private fun describeFailure(command: String, exitCode: Int, output: String): String = buildString {
        append("Command exited with code ").append(exitCode).append(": ").append(command)
        if (output.isNotBlank()) {
            append("\nOutput:\n").append(output)
        }
    }

    private fun getShellCommand(command: String): List<String> = shellCommand(command)

    override fun getParameterSchema(): Map<String, Any> {
        return mapOf(
            "type" to "object",
            "properties" to mapOf(
                "command" to mapOf(
                    "type" to "string",
                    "description" to "Shell command to execute (runs in project root directory)"
                ),
                "timeout_seconds" to mapOf(
                    "type" to "integer",
                    "description" to "Timeout in seconds (default: ${limits.timeoutSeconds}, max: $MAX_TIMEOUT_SECONDS)."
                )
            ),
            "required" to listOf("command")
        )
    }

    companion object {
        /**
         * Windows blocks script files by default, and many tools install one (`npm.ps1`), so local
         * scripts are allowed for this process. Unsigned scripts marked as downloaded stay blocked,
         * and a group policy still has the last word.
         */
        internal val WINDOWS_POWERSHELL: List<String> =
            listOf("powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "RemoteSigned")

        /**
         * How the agent's terminal runs [command]: PowerShell with UTF-8 output on Windows, sh
         * elsewhere. A long task's end command runs the same way, so a command that works for the
         * agent also works as the check.
         */
        fun shellCommand(command: String, osName: String = System.getProperty("os.name")): List<String> =
            if (osName.lowercase().contains("windows")) {
                WINDOWS_POWERSHELL + listOf("-Command", escapeQuotesForWindowsArgument(WINDOWS_UTF8_PREFIX + command))
            } else {
                listOf("/bin/sh", "-c", command)
            }

        /**
         * Java wraps a Windows argument containing spaces in quotes but leaves the double quotes
         * inside it as they are, so the receiving process drops them while splitting its command
         * line: `"a|b"` reached PowerShell as `a|b`, a pipeline. Escaping them by the Windows
         * splitting rules (a quote becomes `\"`, backslashes right before it are doubled) delivers
         * the command intact. A trailing backslash is left alone: Java already doubles it before
         * the closing quote it adds.
         */
        internal fun escapeQuotesForWindowsArgument(argument: String): String {
            val escaped = StringBuilder(argument.length + 16)
            var backslashes = 0
            for (char in argument) {
                when (char) {
                    '\\' -> backslashes++
                    '"' -> {
                        escaped.append("\\".repeat(backslashes * 2 + 1)).append('"')
                        backslashes = 0
                    }
                    else -> {
                        escaped.append("\\".repeat(backslashes)).append(char)
                        backslashes = 0
                    }
                }
            }
            escaped.append("\\".repeat(backslashes))
            return escaped.toString()
        }

        const val MIN_TIMEOUT_SECONDS = 30L
        const val MAX_TIMEOUT_SECONDS = 600L

        // Read buffer size for draining process output.
        private const val READER_CHUNK_CHARS = 8192

        // Grace given to the reader to flush buffered output after the shell exits, before we
        // treat a still-blocked reader as a sign of a surviving orphan and reap the tree.
        private const val READER_DRAIN_GRACE_MS = 2000L

        // Grace given to the reader to reach EOF after the process tree has been destroyed.
        private const val READER_FINAL_GRACE_MS = 3000L

        /**
         * Forces UTF-8 for PowerShell output so non-ASCII (e.g. Polish) characters are not
         * mangled by the console's default OEM/ANSI code page before the JVM reads them as UTF-8.
         * The [Console]::OutputEncoding assignment is wrapped in try/catch because it can throw
         * when stdout is redirected; $OutputEncoding alone still covers the pipeline to native tools.
         *
         * Files written through the shell get UTF-8 too: Windows PowerShell writes `>`, `>>`,
         * Out-File, Set-Content and Add-Content as UTF-16 by default, which Python and Node cannot
         * read. PowerShell 5.1 can only write UTF-8 with a byte order mark; that still decodes,
         * UTF-16 does not.
         */
        private const val WINDOWS_UTF8_PREFIX =
            "\$OutputEncoding = [System.Text.Encoding]::UTF8; " +
            "try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch {}; " +
            "\$PSDefaultParameterValues['Out-File:Encoding'] = 'utf8'; " +
            "\$PSDefaultParameterValues['Set-Content:Encoding'] = 'utf8'; " +
            "\$PSDefaultParameterValues['Add-Content:Encoding'] = 'utf8'; "
    }
}
