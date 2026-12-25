package pl.jclab.refio.core.services.turn

import pl.jclab.refio.core.db.ConfigScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.debug.VerificationSummary
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.security.ChildEnvironment
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.ProcessTreeTracker
import pl.jclab.refio.core.tools.implementations.RunTerminalCommandTool
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.TimeUnit

private val logger = dualLogger("TurnVerifier")

/**
 * Raw result of one verification command execution.
 */
data class VerificationExecution(
    val exitCode: Int,
    /** Combined stdout + stderr of the command. */
    val output: String,
    val timedOut: Boolean = false,
    /**
     * True when the runner gave up before reading the command's output to the end, so [output] is
     * an unknown subset of what the command printed.
     */
    val outputTruncated: Boolean = false,
)

/**
 * Executes the verification command as an OS process. Injectable so unit tests can substitute a
 * fake and never spawn real processes.
 */
interface VerificationCommandRunner {
    fun run(command: String, workingDir: File, timeoutSeconds: Int): VerificationExecution
}

/**
 * The end of a command's output, at most [capacity] characters of it, with a note at the start when
 * the beginning was dropped.
 */
internal class OutputTail(private val capacity: Int) {
    private val text = StringBuilder()
    private var cut = false

    @Synchronized
    fun appendLine(line: String) {
        text.append(line).append('\n')
        // Trimmed in batches: dropping the start after every line would copy the whole tail each time.
        if (text.length > 2 * capacity) {
            trim()
        }
    }

    @Synchronized
    override fun toString(): String {
        trim()
        return if (cut) CUT_NOTE + text else text.toString()
    }

    private fun trim() {
        if (text.length > capacity) {
            text.delete(0, text.length - capacity)
            cut = true
        }
    }

    private companion object {
        const val CUT_NOTE = "[... earlier output cut ...]\n"
    }
}

/**
 * Default [VerificationCommandRunner]: runs the command through the agent's terminal shell with the
 * project root as working directory, merged stdout/stderr, and a hard timeout after which the
 * process tree is killed.
 */
class ProcessVerificationCommandRunner(
    /** Takes secret-looking variables out of the environment; null leaves it as it is. */
    private val childEnvironment: ChildEnvironment? = null,
    /**
     * Wraps the command in the shell it runs in. By default that is the agent's own terminal
     * (PowerShell on Windows): a check must accept every command the agent runs without trouble,
     * and cmd.exe rejected even `./gradlew build`.
     */
    private val shellCommand: (command: String) -> List<String> = { command -> RunTerminalCommandTool.shellCommand(command) },
) : VerificationCommandRunner {

    override fun run(command: String, workingDir: File, timeoutSeconds: Int): VerificationExecution {
        val process = ProcessBuilder(shellCommand(command))
            .directory(workingDir)
            .redirectErrorStream(true)
            .also { childEnvironment?.scrub(it.environment()) }
            .start()
        // A build tool may leave a daemon running with our output pipe inherited (Gradle does).
        // Its handle has to be taken while the command is alive: once the shell exits, the
        // daemon no longer shows up among its descendants and nothing could stop it.
        val processTree = ProcessTreeTracker(process, threadName = "verify-descendants")
        // Drain output on a separate thread so a chatty build cannot deadlock on a full pipe
        // buffer while we block in waitFor. The tail is synchronized: the reader may still be
        // appending when this thread snapshots the text (see [awaitReader]), and Thread.join with a
        // timeout neither reports success nor establishes happens-before, so an unsynchronized
        // builder would yield an arbitrarily mangled excerpt.
        val output = OutputTail(MAX_OUTPUT_CHARS)
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    output.appendLine(line)
                }
            } catch (e: IOException) {
                // Expected when [awaitReader] closes the pipe to unblock a reader that outlived
                // the process; anything already drained stays in `output`.
                logger.debug { "[VERIFY] output reader stopped: ${e.message}" }
            }
        }
        reader.isDaemon = true
        reader.start()
        val finished = try {
            process.waitFor(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            // The caller was stopped (a long task cancelled during its check): the command goes too.
            processTree.close()
            processTree.destroyTree()
            throw e
        }
        processTree.close()
        if (!finished) {
            processTree.destroyTree()
            process.waitFor(KILL_GRACE_SECONDS, TimeUnit.SECONDS)
        }
        val fullyDrained = awaitReader(reader, processTree)
        return VerificationExecution(
            exitCode = if (finished) process.exitValue() else -1,
            output = output.toString(),
            timedOut = !finished,
            outputTruncated = !fullyDrained,
        )
    }

    /**
     * Wait for the drain thread to finish and report whether it did.
     *
     * The process having exited does NOT close the pipe: a grandchild that inherited the write end
     * (a backgrounded server, a detached build daemon) keeps it open, and the reader then blocks in
     * read() indefinitely. The surviving tree is killed so the pipe closes. Closing our end of the
     * pipe instead is not an option: on Windows that close waits for the blocked read() and hung
     * the check for as long as the Gradle daemon lived. We never wait on the second join for long,
     * and report the output as incomplete rather than pretending it is whole.
     */
    private fun awaitReader(reader: Thread, processTree: ProcessTreeTracker): Boolean {
        reader.join(READER_JOIN_MS)
        if (!reader.isAlive) {
            return true
        }
        processTree.destroyTree()
        reader.join(READER_KILL_JOIN_MS)
        logger.warn {
            "[VERIFY] output reader did not finish within ${READER_JOIN_MS}ms - the command left the " +
                "pipe open (a surviving background child, now killed); reported output may be incomplete"
        }
        return false
    }

    companion object {
        /**
         * Most of a command's output kept in memory, its end. A hung test that logs in a loop can
         * print gigabytes before the timeout, and callers only ever use the end of the output.
         */
        const val MAX_OUTPUT_CHARS = 1_000_000

        /** Grace period for a killed process to actually die before we stop waiting on it. */
        private const val KILL_GRACE_SECONDS = 5L

        /** How long to wait for the drain thread after the process exits. */
        private const val READER_JOIN_MS = 2000L

        /** Extra wait after killing the surviving tree, to let the unblocked reader publish its last line. */
        private const val READER_KILL_JOIN_MS = 1000L
    }
}

/**
 * Deterministic post-turn verification: after the agent finishes a turn that wrote files, the
 * LOOP CODE (not the model) runs the project's build/test command. The exit code is a hard fact:
 * it either confirms the deliverable or produces a concrete error list the model must repair.
 *
 * The command comes from `verify.command` (project-scope config); when absent it is autodetected
 * from project marker files (Gradle / npm / Cargo), and when nothing is detected verification is
 * silently skipped. `verify.enabled=false` disables the whole step.
 *
 * A detected command runs the repository's own build scripts, so it runs only in a project the user
 * trusts; elsewhere verification is skipped with a reason, as for an unrecognized project.
 */
class TurnVerifier(
    private val configService: ConfigService,
    private val projectRoot: Path?,
    private val runner: VerificationCommandRunner = ProcessVerificationCommandRunner(),
    /** Whether the project's own commands may run; asked only before a detected command. */
    private val projectTrusted: () -> Boolean = { configService.isProjectTrusted() },
) {

    /** Result of the pre-write baseline run, kept per task for the lifetime of this verifier. */
    private enum class Baseline { PASSED, FAILED }

    private data class Diagnostics(val command: String, val errors: Set<String>)
    private val before = java.util.concurrent.ConcurrentHashMap<String, Diagnostics>()
    private val baselines = java.util.concurrent.ConcurrentHashMap<String, Baseline>()

    /** Per task, why the last run differed from the detected command (see [WrapperScriptLauncher]). */
    private val launchNotes = java.util.concurrent.ConcurrentHashMap<String, String>()

    sealed class Outcome {
        /** True when the verification command actually executed (whatever it returned). */
        open val executed: Boolean get() = true

        /**
         * Verification did not run (disabled, no project root, no command found, or the command
         * could not be started).
         */
        data class Skipped(val reason: String) : Outcome() {
            override val executed: Boolean get() = false
        }

        /** The verification command exited 0. */
        object Passed : Outcome()

        /**
         * The verification command failed and the failure is the turn's to repair (the baseline
         * passed, or no baseline was captured); [errors] holds only the extracted error lines.
         */
        data class Failed(
            val exitCode: Int,
            val errors: List<String>,
            val timedOut: Boolean = false,
        ) : Outcome()

        /**
         * The verification command executed and failed, but it was already failing on the
         * unmodified project. Reported as an executed failure; not sent back for repair, because
         * the turn cannot be expected to fix a project that was broken before it started.
         */
        data class PreExistingFailure(
            val exitCode: Int,
            val timedOut: Boolean = false,
        ) : Outcome()
    }

    /** Maximum repair rounds (fail -> feed errors back -> re-verify) before giving up. */
    fun maxRepairRounds(taskId: String): Int =
        configService.getTyped(ConfigKeys.VERIFY_MAX_REPAIR_ROUNDS, taskId)

    /**
     * Capture the verification result of the UNMODIFIED project, called once per task right
     * before the turn's first file write executes. Without this baseline a verification failure
     * cannot be attributed: a project whose build/test command was already failing (missing test
     * script, broken fixture, red build) would blame the agent for an environmental problem and
     * push it into a repair loop it can never win. No-op when verification is disabled, no
     * command resolves, or a baseline for this task already exists.
     */
    suspend fun captureBaseline(taskId: String) {
        if (baselines.containsKey(taskId)) {
            return
        }
        if (!configService.getTyped(ConfigKeys.VERIFY_ENABLED, taskId)) {
            return
        }
        val root = projectRoot?.toFile() ?: return
        val command = launchCommand(taskId, root, resolveCommand(taskId, root) ?: return)
        val timeoutSeconds = configService.getTyped(ConfigKeys.TOOL_EXECUTION_TIMEOUT, taskId)
        logger.info { "[VERIFY_BASELINE] taskId=$taskId running '$command' before first write (timeout=${timeoutSeconds}s)" }
        val execution = runOrNull(command, root, timeoutSeconds)
        if (execution == null) {
            // The untouched project could not produce a green run either, so a later failure is
            // just as unattributable as after a red baseline.
            baselines[taskId] = Baseline.FAILED
            return
        }
        val baseline = if (!execution.timedOut && execution.exitCode == 0) Baseline.PASSED else Baseline.FAILED
        if (baseline == Baseline.FAILED && !execution.outputTruncated && !execution.timedOut) {
            val errors = diagnostics(execution.output)
            if (errors.isNotEmpty()) before[taskId] = Diagnostics(command, errors.keys)
        }
        baselines[taskId] = baseline
        logger.info {
            "[VERIFY_BASELINE] taskId=$taskId baseline=$baseline " +
                "(exit=${execution.exitCode}, timedOut=${execution.timedOut})"
        }
    }

    /**
     * Run the verification command for the project, if one is enabled and resolvable.
     */
    suspend fun verify(taskId: String): Outcome {
        if (!configService.getTyped(ConfigKeys.VERIFY_ENABLED, taskId)) {
            return Outcome.Skipped("verification disabled via verify.enabled")
        }
        val root = projectRoot?.toFile()
            ?: return Outcome.Skipped("no project root available")
        val resolved = resolveCommand(taskId, root)
            ?: return Outcome.Skipped(
                if (autodetectCommand(root) != null || projectCommandWithheld(taskId)) UNTRUSTED_SKIP_REASON
                else "no verify.command configured and no known project marker detected"
            )
        val command = launchCommand(taskId, root, resolved)
        val timeoutSeconds = configService.getTyped(ConfigKeys.TOOL_EXECUTION_TIMEOUT, taskId)
        logger.info { "[VERIFY] taskId=$taskId running '$command' in ${root.absolutePath} (timeout=${timeoutSeconds}s)" }
        val execution = runOrNull(command, root, timeoutSeconds)
            ?: return Outcome.Skipped("verification command '$command' could not be started")
        if (!execution.timedOut && execution.exitCode == 0) {
            logger.info { "[VERIFY] taskId=$taskId passed (exit 0)" }
            return Outcome.Passed
        }
        if (baselines[taskId] == Baseline.FAILED) {
            val previous = before[taskId]
            if (previous?.command == command && !execution.timedOut && !execution.outputTruncated) {
                val added = diagnostics(execution.output).filterKeys { it !in previous.errors }
                if (added.isNotEmpty()) return Outcome.Failed(execution.exitCode, added.values.take(MAX_ERROR_LINES))
            }
            logger.warn {
                "[VERIFY] taskId=$taskId failed (exit=${execution.exitCode}) but the pre-write " +
                    "baseline was already failing - no repair round, attribution uncertain"
            }
            return Outcome.PreExistingFailure(exitCode = execution.exitCode, timedOut = execution.timedOut)
        }
        val errors = extractErrorLines(execution.output).ifEmpty {
            listOf(
                if (execution.timedOut) {
                    "Verification command '$command' timed out after ${timeoutSeconds}s."
                } else {
                    "Verification command '$command' exited with code ${execution.exitCode} (no recognizable error lines in output)."
                }
            )
        } + if (execution.outputTruncated) {
            // The model is told to repair exactly this list. If we could not read the command's
            // output to the end, a silently short list reads as "these are all the failures".
            listOf(TRUNCATED_OUTPUT_NOTE)
        } else {
            emptyList()
        }
        logger.warn {
            "[VERIFY] taskId=$taskId failed (exit=${execution.exitCode}, timedOut=${execution.timedOut}, " +
                "truncated=${execution.outputTruncated}, errors=${errors.size})"
        }
        return Outcome.Failed(exitCode = execution.exitCode, errors = errors, timedOut = execution.timedOut)
    }

    /**
     * The exported summary for [outcome], after [attempts] executed runs this turn. A skip never
     * erases an earlier executed run: when [previous] exists it is kept as the last real state.
     */
    fun summarize(
        taskId: String,
        outcome: Outcome,
        attempts: Int,
        previous: VerificationSummary? = null,
    ): VerificationSummary {
        val baseline = when (baselines[taskId]) {
            Baseline.PASSED -> VerificationSummary.RESULT_PASSED
            Baseline.FAILED -> VerificationSummary.RESULT_FAILED
            null -> null
        }
        return when (outcome) {
            is Outcome.Skipped ->
                previous ?: VerificationSummary.NOT_RUN.copy(baseline = baseline, notRunReason = outcome.reason)
            Outcome.Passed -> VerificationSummary(
                ran = true, attempts = attempts, result = VerificationSummary.RESULT_PASSED,
                exitCode = 0, baseline = baseline, note = launchNotes[taskId],
            )
            is Outcome.Failed -> VerificationSummary(
                ran = true, attempts = attempts, result = VerificationSummary.RESULT_FAILED,
                exitCode = outcome.exitCode, timedOut = outcome.timedOut, baseline = baseline,
                note = launchNotes[taskId],
            )
            is Outcome.PreExistingFailure -> VerificationSummary(
                ran = true, attempts = attempts, result = VerificationSummary.RESULT_FAILED,
                exitCode = outcome.exitCode, timedOut = outcome.timedOut, baseline = baseline,
                attributionUncertain = true, note = launchNotes[taskId],
            )
        }
    }

    /** Runs the command off the caller's thread; null when the process could not be started. */
    private suspend fun runOrNull(command: String, root: File, timeoutSeconds: Int): VerificationExecution? =
        try {
            withContext(Dispatchers.IO) { runner.run(command, root, timeoutSeconds) }
        } catch (e: IOException) {
            logger.warn { "[VERIFY] '$command' could not be started: ${e.message}" }
            null
        }

    /**
     * The command line actually started for [command]: a detected command whose wrapper script has
     * no exec bit runs through `sh` (see [WrapperScriptLauncher]); the user's own `verify.command`
     * runs exactly as written.
     */
    private fun launchCommand(taskId: String, root: File, command: String): String {
        if (configService.getTyped(ConfigKeys.VERIFY_COMMAND, taskId).isNotBlank()) {
            launchNotes.remove(taskId)
            return command
        }
        val launch = WrapperScriptLauncher.launch(command, root)
        if (launch.note == null) {
            launchNotes.remove(taskId)
        } else {
            launchNotes[taskId] = launch.note
            logger.warn { "[VERIFY] taskId=$taskId ${launch.note}: running '${launch.command}' instead of '$command'" }
        }
        return launch.command
    }

    /**
     * The command to run: explicit `verify.command` wins; otherwise autodetected from project
     * marker files, in a trusted project only; null when neither yields a command.
     */
    /**
     * True when the configured `verify.command` comes from the project file (project-scoped rows)
     * and this process does not trust the project. Those rows live in the database every Refio
     * process shares, so a run that trusted the project (`--trust`) may have written them.
     */
    private fun projectCommandWithheld(taskId: String): Boolean {
        val origin = configService.getConfigWithPrecedence(ConfigKeys.VERIFY_COMMAND.key, taskId) ?: return false
        return origin.scope == ConfigScope.PROJECT && origin.value.isNotBlank() && !projectTrusted()
    }

    internal fun resolveCommand(taskId: String, root: File): String? {
        val configured = configService.getTyped(ConfigKeys.VERIFY_COMMAND, taskId)
        if (configured.isNotBlank()) {
            if (projectCommandWithheld(taskId)) {
                logger.info { "[VERIFY] verify.command from the project file not run: the project is not trusted" }
                return null
            }
            return configured
        }
        val detected = autodetectCommand(root) ?: return null
        if (!projectTrusted()) {
            logger.info { "[VERIFY] '$detected' not run: the project is not trusted" }
            return null
        }
        return detected
    }

    companion object {
        /** Why a detected verification command did not run. */
        const val UNTRUSTED_SKIP_REASON =
            "the project is not trusted, so its build scripts were not run for verification (trust it with /trust or --trust)"

        /** Cap on error lines fed back to the model; full build output never enters the context. */
        const val MAX_ERROR_LINES = 50

        /** Appended to the error list when the command's output could not be read to the end. */
        const val TRUNCATED_OUTPUT_NOTE =
            "Note: the verification output could not be read to the end (the command left a " +
                "background process holding its output stream), so this error list may be incomplete."

        /**
         * Autodetect the verification command from well-known project marker files.
         * Returns null when the project type is not recognized (verification then skips).
         */
        fun autodetectCommand(root: File): String? = when {
            File(root, "build.gradle").exists() || File(root, "build.gradle.kts").exists() ->
                "./gradlew build -q"
            File(root, "package.json").exists() -> "npm test --silent"
            File(root, "Cargo.toml").exists() -> "cargo build -q"
            else -> null
        }

        /**
         * Extract only the error lines from build output (Kotlin "e: ", javac/cargo "error:",
         * Gradle test "FAILED"), capped at [MAX_ERROR_LINES].
         */
        // A task summary ("BUILD FAILED") is not a test id. Ignore shifted compiler line numbers.
        internal fun diagnostics(output: String): Map<String, String> = output.lineSequence()
            .map(String::trim)
            .filter { line ->
                line.startsWith("e: ") || line.contains(": error:") ||
                    line.startsWith("FAILED ") && "::" in line ||
                    line.endsWith(" FAILED") && (" > " in line || "Test" in line) && !line.startsWith("> Task")
            }
            .associateBy { it.replace(Regex(""":\d+(:\d+)?: """), ": ").substringBefore(" - ") }

        fun extractErrorLines(output: String): List<String> =
            output.lineSequence()
                .map { it.trim() }
                .filter { line ->
                    line.startsWith("e: ") || line.contains("error:") || line.contains("FAILED")
                }
                .take(MAX_ERROR_LINES)
                .toList()
    }
}
