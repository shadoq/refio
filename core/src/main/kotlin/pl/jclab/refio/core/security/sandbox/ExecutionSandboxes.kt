package pl.jclab.refio.core.security.sandbox

import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.security.ExecutionIntent
import pl.jclab.refio.core.security.ExecutionIsolationMode
import pl.jclab.refio.core.security.ExecutionIsolationUnavailable
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.security.ExecutionSandbox
import pl.jclab.refio.core.security.HostExecutionSandbox
import pl.jclab.refio.core.security.IsolationLevel
import pl.jclab.refio.core.security.PreparedProcess
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private val logger = dualLogger("ExecutionSandboxes")

/**
 * Which OS sandbox this machine offers for code the model wrote, and why not when it offers none.
 *
 * @param backend null when nothing works here; [reason] then says why, in words a user can act on.
 * @param backendName `seatbelt` or `bubblewrap`, null with [backend].
 */
data class SandboxDetection(
    val backend: ExecutionSandbox?,
    val backendName: String?,
    val reason: String,
)

/**
 * Finds the sandbox backend of this machine. The answer is worked out once per process: it costs
 * one short probe process and does not change while Refio runs.
 */
object ExecutionSandboxes {

    /** What `sandbox-exec` exits with when the caller is already inside a sandbox and cannot nest one. */
    const val ALREADY_SANDBOXED_EXIT_CODE = 71

    /** The only places `bwrap` is taken from: never from `PATH`, which a project can put first. */
    val BUBBLEWRAP_LOCATIONS: List<Path> = listOf(Path.of("/usr/bin/bwrap"), Path.of("/usr/local/bin/bwrap"))

    private const val PROBE_TIMEOUT_SECONDS = 10L

    private val detected: SandboxDetection by lazy {
        detect(
            osName = System.getProperty("os.name") ?: "",
            probe = ::runProbe,
            isExecutable = { Files.isExecutable(it) },
        ).also { logger.info { "[EXECUTION_ISOLATION] backend=${it.backendName ?: "none"}: ${it.reason}" } }
    }

    /** The backend of this machine, probed on first use and remembered for the life of the process. */
    fun detect(): SandboxDetection = detected

    /**
     * Probes for a backend.
     *
     * @param probe runs a command and returns its exit code, or null when it could not be started
     *        or did not finish in time.
     */
    fun detect(
        osName: String,
        probe: (List<String>) -> Int?,
        isExecutable: (Path) -> Boolean,
    ): SandboxDetection {
        val os = osName.lowercase()
        return when {
            os.contains("mac") || os.contains("darwin") -> detectSeatbelt(probe, isExecutable)
            os.contains("linux") -> detectBubblewrap(probe, isExecutable)
            else -> SandboxDetection(
                null, null,
                "no sandbox backend on this operating system ($osName); code runs with your full rights",
            )
        }
    }

    /** The first system location of `bwrap` that holds an executable, or null. */
    fun findBubblewrap(isExecutable: (Path) -> Boolean): Path? = BUBBLEWRAP_LOCATIONS.firstOrNull(isExecutable)

    private fun detectSeatbelt(probe: (List<String>) -> Int?, isExecutable: (Path) -> Boolean): SandboxDetection {
        val executable = SeatbeltExecutionSandbox.EXECUTABLE
        if (!isExecutable(executable)) {
            return SandboxDetection(null, null, "$executable is missing")
        }
        return when (val exit = probe(listOf(executable.toString(), "-p", "(version 1)(allow default)", "/usr/bin/true"))) {
            0 -> SandboxDetection(SeatbeltExecutionSandbox(executable), SeatbeltExecutionSandbox.NAME, "sandbox-exec works")
            ALREADY_SANDBOXED_EXIT_CODE -> SandboxDetection(
                null, null,
                "Refio itself already runs inside a sandbox (started from another sandboxed tool), " +
                    "and macOS cannot nest a second one",
            )
            null -> SandboxDetection(null, null, "sandbox-exec could not be started or did not finish")
            else -> SandboxDetection(null, null, "sandbox-exec failed its self-test with exit code $exit")
        }
    }

    private fun detectBubblewrap(probe: (List<String>) -> Int?, isExecutable: (Path) -> Boolean): SandboxDetection {
        val executable = findBubblewrap(isExecutable)
            ?: return SandboxDetection(
                null, null,
                "bubblewrap is not installed (looked for ${BUBBLEWRAP_LOCATIONS.joinToString(" and ")}); " +
                    "install the bubblewrap package",
            )
        val command = listOf(executable.toString(), "--unshare-user", "--unshare-net", "--ro-bind", "/", "/", "true")
        return when (val exit = probe(command)) {
            0 -> SandboxDetection(BubblewrapExecutionSandbox(executable), BubblewrapExecutionSandbox.NAME, "bwrap works")
            null -> SandboxDetection(null, null, "$executable could not be started or did not finish")
            else -> SandboxDetection(
                null, null,
                "$executable cannot create a user namespace here (exit code $exit): typical for Ubuntu " +
                    "24.04+ with the AppArmor user-namespace restriction, WSL1, or Flatpak/Snap",
            )
        }
    }

    private fun runProbe(command: List<String>): Int? = try {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start()
        if (process.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.exitValue()
        } else {
            process.destroyForcibly()
            null
        }
    } catch (e: java.io.IOException) {
        logger.debug { "[EXECUTION_ISOLATION] probe ${command.first()} could not start: ${e.message}" }
        null
    }
}

/**
 * The [ExecutionSandbox] every tool gets: it decides per call whether a process runs under the
 * OS sandbox or on the host.
 *
 * Code the model wrote ([ExecutionIntent.MODEL_AUTHORED]) is confined, and so are terminal commands
 * the user asked to confine ([ExecutionIntent.CONFINED_TOOLCHAIN]). The user's toolchain otherwise
 * goes to [host] unchanged, because a build moved into a sandbox can break in ways that look like
 * bugs in the project. For a confined intent the mode decides: `off` runs it on the host, `auto`
 * confines it where a backend exists and otherwise warns once, `required` refuses it where none
 * exists.
 *
 * @param mode read on every call, so run-scope overrides apply.
 * @param detection the backend of this machine; [ExecutionSandboxes.detect] in production.
 * @param warn where the once-per-session warning goes.
 */
class IsolatingExecutionSandbox(
    private val mode: () -> ExecutionIsolationMode,
    private val detection: () -> SandboxDetection = ExecutionSandboxes::detect,
    private val warn: (String) -> Unit = { message -> logger.warn { message } },
) : ExecutionSandbox {

    private val host = HostExecutionSandbox(mode)
    private val unconfined = HostExecutionSandbox { ExecutionIsolationMode.OFF }
    private val warnedModelCode = AtomicBoolean(false)
    private val warnedCommands = AtomicBoolean(false)

    /** [IsolationLevel.OS_SANDBOX] when code the model writes will be confined under the current mode. */
    override val isolationLevel: IsolationLevel
        get() = if (mode() != ExecutionIsolationMode.OFF && detection().backend != null) {
            IsolationLevel.OS_SANDBOX
        } else {
            IsolationLevel.NONE
        }

    override fun prepare(command: List<String>, policy: ExecutionPolicy): PreparedProcess {
        if (policy.intent == ExecutionIntent.PROJECT_TOOLCHAIN) return host.prepare(command, policy)
        val resolvedMode = mode()
        if (resolvedMode == ExecutionIsolationMode.OFF) return unconfined.prepare(command, policy)
        val found = detection()
        val backend = found.backend
        if (backend != null) return backend.prepare(command, policy)
        val modelCode = policy.intent == ExecutionIntent.MODEL_AUTHORED
        if (resolvedMode == ExecutionIsolationMode.REQUIRED) {
            throw ExecutionIsolationUnavailable(
                if (modelCode) {
                    "general.execution_isolation=required, but code the model wrote cannot be sandboxed " +
                        "here: ${found.reason}. Refusing to run it. Set general.execution_isolation=auto " +
                        "to run it without a sandbox, at your own risk."
                } else {
                    "general.execution_isolation=required and execution_isolation.scope=all_commands, but " +
                        "terminal commands cannot be sandboxed here: ${found.reason}. Refusing to run it. " +
                        "Set execution_isolation.scope=model_code or general.execution_isolation=auto to " +
                        "run commands without a sandbox, or add this command to " +
                        "execution_isolation.excluded_commands."
                }
            )
        }
        // Once per session, not per call: a warning on every invocation is a warning nobody reads.
        val warned = if (modelCode) warnedModelCode else warnedCommands
        if (warned.compareAndSet(false, true)) {
            warn(
                if (modelCode) {
                    "[EXECUTION_ISOLATION] Code the model writes runs without a sandbox: ${found.reason}. " +
                        "It can read and write outside the project with your rights. Set " +
                        "general.execution_isolation=required to refuse instead, or =off to silence this."
                } else {
                    "[EXECUTION_ISOLATION] execution_isolation.scope=all_commands, but terminal commands run " +
                        "without a sandbox: ${found.reason}. Set general.execution_isolation=required to " +
                        "refuse them instead, or execution_isolation.scope=model_code to silence this."
                }
            )
        }
        return unconfined.prepare(command, policy)
    }

    /**
     * For callers that cannot close a [PreparedProcess]. Every such caller starts the user's
     * toolchain on the host; a confined process started this way would leave its temp dir behind.
     */
    override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder =
        if (policy.intent == ExecutionIntent.PROJECT_TOOLCHAIN) {
            host.newProcessBuilder(command, policy)
        } else {
            prepare(command, policy).processBuilder
        }

    /**
     * A confined intent stays local when it will really be confined, or refused in `required`
     * mode: another runner (an IDE terminal) would run it on the host without either.
     */
    override fun requiresLocalProcess(policy: ExecutionPolicy): Boolean {
        if (policy.intent == ExecutionIntent.PROJECT_TOOLCHAIN) return false
        val resolvedMode = mode()
        if (resolvedMode == ExecutionIsolationMode.OFF) return false
        return detection().backend != null || resolvedMode == ExecutionIsolationMode.REQUIRED
    }
}

/**
 * [path] as the kernel sees it: symbolic links resolved, also for a path that does not exist yet
 * (its nearest existing ancestor is resolved and the rest appended). Seatbelt matches real paths
 * only, so `/tmp/x` has to become `/private/tmp/x` before it reaches a profile.
 */
internal fun canonicalPath(path: Path): Path {
    val absolute = path.toAbsolutePath().normalize()
    var existing: Path? = absolute
    while (existing != null && !Files.exists(existing)) {
        existing = existing.parent
    }
    if (existing == null) return absolute
    return existing.toRealPath().resolve(existing.relativize(absolute)).normalize()
}

/**
 * [path] with its parent canonical but its own last name kept: the link itself when [path] is a
 * symbolic link, which [canonicalPath] would replace by its target.
 */
internal fun lexicalCanonicalPath(path: Path): Path {
    val absolute = path.toAbsolutePath().normalize()
    val parent = absolute.parent ?: return absolute
    return canonicalPath(parent).resolve(absolute.fileName)
}

/** Creates the private temp dir of one run under [tempRoot] and returns its canonical path. */
internal fun createRunTempDir(tempRoot: Path): Path =
    canonicalPath(Files.createTempDirectory(Files.createDirectories(tempRoot), "refio-run-"))

/** Points every temp-dir variable a runtime reads at [tempDir]. */
internal fun pointTempVariablesAt(environment: MutableMap<String, String>, tempDir: Path) {
    val value = tempDir.toString()
    environment["TMPDIR"] = value
    environment["TMP"] = value
    environment["TEMP"] = value
}

/** Deletes a run's temp dir; a failure is logged, because the run itself already finished. */
internal fun deleteRunTempDir(tempDir: Path) {
    try {
        PreparedProcess.deleteRecursively(tempDir)
    } catch (e: java.io.IOException) {
        logger.warn { "[EXECUTION_ISOLATION] Could not delete the run's temp dir $tempDir: ${e.message}" }
    }
}
