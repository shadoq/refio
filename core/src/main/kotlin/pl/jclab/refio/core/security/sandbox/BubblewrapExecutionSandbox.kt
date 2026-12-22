package pl.jclab.refio.core.security.sandbox

import pl.jclab.refio.core.security.Confinement
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.security.ExecutionSandbox
import pl.jclab.refio.core.security.IsolationLevel
import pl.jclab.refio.core.security.PreparedProcess
import java.nio.file.Files
import java.nio.file.Path

/**
 * Runs code the model wrote under Linux `bwrap` (bubblewrap): the whole file system read-only,
 * the writable roots and the run's own temp dir bound writable, protected entries of the project
 * bound read-only again, credential directories hidden behind an empty tmpfs, and its own user,
 * PID and (when the network is blocked) network namespace.
 *
 * Protected entries that do not exist when the run starts cannot be mounted read-only; the run
 * reports them through [PreparedProcess.removeCreatedProtectedEntries] instead. The one exception
 * is `.refio`, created before the start, because a hook written there would run in this session.
 *
 * Without seccomp, Unix sockets of the host stay reachable through the file system (for example
 * the Docker socket). Limits damage done by a wrong model or injected content; it is not a
 * security boundary against a determined attacker.
 *
 * @param executable `bwrap` from a system directory, see [ExecutionSandboxes.findBubblewrap].
 * @param tempRoot where the private temp dir of each run is created.
 */
class BubblewrapExecutionSandbox(
    private val executable: Path,
    private val tempRoot: Path = Path.of(System.getProperty("java.io.tmpdir")),
) : ExecutionSandbox {

    override val isolationLevel: IsolationLevel = IsolationLevel.OS_SANDBOX

    override fun prepare(command: List<String>, policy: ExecutionPolicy): PreparedProcess {
        createRefioDirectory(policy)
        val tempDir = createRunTempDir(tempRoot)
        try {
            val processBuilder = ProcessBuilder(commandLine(command, policy, tempDir))
                .directory(policy.workingDirectory.toFile())
            pointTempVariablesAt(processBuilder.environment(), tempDir)
            val confinement = Confinement(
                writableRoots = writableRoots(policy, tempDir),
                networkBlocked = !policy.networkAllowed,
                backend = NAME,
            )
            val absent = policy.protectedPaths.map(::lexicalCanonicalPath).filterNot { Files.exists(it) }
            return PreparedProcess(processBuilder, confinement, absent, onClose = { deleteRunTempDir(tempDir) })
        } catch (e: RuntimeException) {
            deleteRunTempDir(tempDir)
            throw e
        }
    }

    /** Prefer [prepare]: a process started from this builder leaves its temp dir behind. */
    override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder =
        prepare(command, policy).processBuilder

    /** The full `bwrap` command line that runs [command] under [policy]. Only existing paths are mounted. */
    fun commandLine(command: List<String>, policy: ExecutionPolicy, tempDir: Path): List<String> = buildList {
        add(executable.toString())
        add("--new-session")
        add("--die-with-parent")
        add("--unshare-user")
        add("--unshare-pid")
        if (!policy.networkAllowed) add("--unshare-net")
        addAll(listOf("--ro-bind", "/", "/", "--dev", "/dev", "--proc", "/proc"))
        writableRoots(policy, tempDir).forEach { root -> addAll(listOf("--bind", root.toString(), root.toString())) }
        // Hidden after the writable binds: a later bind of a root that holds a credential
        // directory (a project in the home directory itself) would uncover it again.
        policy.readDeniedPaths.map(::canonicalPath).distinct().filter { Files.exists(it) }.forEach { denied ->
            if (Files.isDirectory(denied)) {
                addAll(listOf("--tmpfs", denied.toString()))
            } else {
                addAll(listOf("--ro-bind", "/dev/null", denied.toString()))
            }
        }
        policy.readAllowedPaths.map(::canonicalPath).distinct().filter { Files.isRegularFile(it) }.forEach { allowed ->
            addAll(listOf("--ro-bind", allowed.toString(), allowed.toString()))
        }
        policy.protectedPaths.map(::canonicalPath).distinct().filter { Files.exists(it) }.forEach { entry ->
            addAll(listOf("--ro-bind", entry.toString(), entry.toString()))
        }
        addAll(listOf("--chdir", canonicalPath(policy.workingDirectory).toString()))
        add("--")
        addAll(command)
    }

    companion object {
        const val NAME = "bubblewrap"

        private const val REFIO_DIRECTORY = ".refio"

        /** Canonical writable roots of a run: the policy's roots plus its private [tempDir]. */
        fun writableRoots(policy: ExecutionPolicy, tempDir: Path): List<Path> =
            (policy.writableRoots.map(::canonicalPath) + listOf(canonicalPath(tempDir))).distinct()

        /** Creates the protected `.refio` of the project when it is missing, so it can be mounted read-only. */
        private fun createRefioDirectory(policy: ExecutionPolicy) {
            policy.protectedPaths
                .filter { it.fileName?.toString() == REFIO_DIRECTORY }
                .filterNot { Files.exists(it) }
                .forEach { Files.createDirectories(it) }
        }
    }
}
