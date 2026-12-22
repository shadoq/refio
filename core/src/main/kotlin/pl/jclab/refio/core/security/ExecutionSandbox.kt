package pl.jclab.refio.core.security

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What a spawned process is allowed to do.
 *
 * [PathSandbox] constrains the paths Refio's own file tools touch. It cannot constrain a child
 * process: once arbitrary code runs, it reads and writes wherever the user can. This type is where
 * that limit is stated rather than assumed, so a real backend can be slotted in without the callers
 * changing.
 *
 * Nothing below the kernel boundary stops a determined attacker who already has code execution.
 * Everything here limits the blast radius of a model that is wrong, or of content that talked one
 * into running something. Calling it a security boundary would be worse than not having it.
 */
data class ExecutionPolicy(
    val intent: ExecutionIntent,
    /** Directory the process starts in. */
    val workingDirectory: Path,
    /**
     * Roots the process should be able to write to. Enforced by an OS sandbox backend for
     * [ExecutionIntent.MODEL_AUTHORED] and [ExecutionIntent.CONFINED_TOOLCHAIN]; advisory everywhere else.
     */
    val writableRoots: List<Path>,
    /**
     * Whether the process should reach the network. Enforced by an OS sandbox backend for
     * [ExecutionIntent.MODEL_AUTHORED] and [ExecutionIntent.CONFINED_TOOLCHAIN]; advisory everywhere else.
     */
    val networkAllowed: Boolean,
    /**
     * Paths inside a writable root that stay read-only, created or not: everything Refio later reads
     * as instructions, skills, hooks or configuration. Writing there would let the code run
     * something outside the sandbox on a later turn.
     */
    val protectedPaths: List<Path> = emptyList(),
    /** Paths the process may not read at all (credentials, Refio's own database). */
    val readDeniedPaths: List<Path> = emptyList(),
    /** Files under [readDeniedPaths] that stay readable because they hold nothing secret. */
    val readAllowedPaths: List<Path> = emptyList(),
) {
    companion object {
        /**
         * Entries of the project that Refio reads as instructions, skills, hooks or configuration,
         * so code the model wrote must not change or create them.
         */
        val PROTECTED_PROJECT_ENTRIES: List<String> = listOf(
            ".refio", ".git/hooks", ".git/config", ".idea", ".vscode", ".claude", ".agents",
            "AGENTS.md", ".aiignore",
        )

        /**
         * Entries of the home directory that hold logins and keys. A script that crunches data
         * needs none of them. The token files of git, package registries and build tools are listed
         * one by one, so their caches (`~/.gradle`, `~/.m2`, `~/.cargo`) stay readable for builds.
         */
        val DENIED_HOME_ENTRIES: List<String> = listOf(
            ".refio", ".ssh", ".aws", ".config/gcloud", ".azure", ".gnupg", ".netrc",
            ".docker/config.json", ".kube",
            ".git-credentials", ".config/gh", ".npmrc", ".pypirc",
            ".gradle/gradle.properties", ".m2/settings.xml", ".cargo/credentials", ".cargo/credentials.toml",
        )

        /**
         * The policy for a script the model wrote: it writes only in the project (and in
         * [extraWritableRoots] the user configured), never in [PROTECTED_PROJECT_ENTRIES], reads
         * nothing under [DENIED_HOME_ENTRIES] except `known_hosts` and public keys, and reaches the
         * network only when [networkAllowed]. Computed in one place so the macOS and Linux backends cannot drift apart on
         * what they protect.
         */
        fun forModelCode(
            projectRoot: Path,
            home: Path = Path.of(System.getProperty("user.home")),
            extraWritableRoots: List<Path> = emptyList(),
            networkAllowed: Boolean = false,
        ): ExecutionPolicy {
            val project = projectRoot.toAbsolutePath().normalize()
            val ssh = home.resolve(".ssh")
            val sshReadable = buildList {
                add(ssh.resolve("known_hosts"))
                if (Files.isDirectory(ssh)) {
                    Files.list(ssh).use { entries ->
                        entries.filter { it.fileName.toString().endsWith(".pub") }.sorted().forEach { add(it) }
                    }
                }
            }
            return ExecutionPolicy(
                intent = ExecutionIntent.MODEL_AUTHORED,
                workingDirectory = project,
                writableRoots = listOf(project) + extraWritableRoots.map { it.toAbsolutePath().normalize() },
                networkAllowed = networkAllowed,
                protectedPaths = PROTECTED_PROJECT_ENTRIES.map { project.resolve(it) },
                readDeniedPaths = DENIED_HOME_ENTRIES.map { home.resolve(it) },
                readAllowedPaths = sshReadable,
            )
        }

        /**
         * The policy for a terminal command or background process the model started, when the user
         * asked for every command to be sandboxed: the same limits as [forModelCode] (writes only in
         * the project and [extraWritableRoots], never in [PROTECTED_PROJECT_ENTRIES], no credential
         * reads), except that the network follows [networkAllowed], because a build usually
         * downloads its dependencies.
         *
         * The caches of build tools in the home directory (`~/.gradle`, `~/.m2`, `~/.cargo`, `~/.npm`,
         * `~/.konan`) stay read-only on purpose: the host later runs what is in them (wrapper
         * distributions, toolchains, dependency jars), so a writable cache would let a sandboxed
         * command plant code that runs outside the sandbox. A build that has to write there runs on
         * the host through `execution_isolation.excluded_commands`, or uses a cache inside the
         * project.
         *
         * @param workingDirectory where the command starts; the project root when null.
         */
        fun forProjectCommands(
            projectRoot: Path,
            networkAllowed: Boolean,
            home: Path = Path.of(System.getProperty("user.home")),
            extraWritableRoots: List<Path> = emptyList(),
            workingDirectory: Path? = null,
        ): ExecutionPolicy {
            val modelCode = forModelCode(projectRoot, home, extraWritableRoots)
            return modelCode.copy(
                intent = ExecutionIntent.CONFINED_TOOLCHAIN,
                workingDirectory = workingDirectory?.toAbsolutePath()?.normalize() ?: modelCode.workingDirectory,
                networkAllowed = networkAllowed,
            )
        }
    }
}

/**
 * Why the process is being started. The two kinds carry very different risk and must not be handled
 * the same way, or isolation breaks the product.
 */
enum class ExecutionIntent {
    /**
     * The user's own toolchain: their build, their tests, their configured MCP servers. Runs on the
     * host under the approval gate, because the point is to exercise the real project with the real
     * JDK, Gradle and dependencies. A container image would never have the same ones, so a build
     * moved into one would either stop working or start lying.
     */
    PROJECT_TOOLCHAIN,

    /**
     * A script the model wrote itself (`run_code`). Nobody asked for this particular code to exist,
     * which is exactly where the risk sits, so this is what an isolation backend is for.
     */
    MODEL_AUTHORED,

    /**
     * The user's toolchain started by a command the model chose (`run_terminal_command`, a
     * background process), when the user set `execution_isolation.scope=all_commands`. Confined
     * like [MODEL_AUTHORED], with the policy of [ExecutionPolicy.forProjectCommands].
     */
    CONFINED_TOOLCHAIN,
}

/**
 * Which processes the OS sandbox confines. Opt-in for terminal commands, because a sandboxed build
 * can fail where the same build on the host works.
 */
enum class ExecutionIsolationScope {
    /** Only code the model wrote (`run_code`). Terminal commands run on the host. */
    MODEL_CODE,

    /** Code the model wrote, terminal commands and background processes, except the excluded commands. */
    ALL_COMMANDS;

    companion object {
        fun parse(raw: String?): ExecutionIsolationScope = when (raw?.trim()?.lowercase()) {
            "all_commands" -> ALL_COMMANDS
            else -> MODEL_CODE
        }
    }
}

/** How much the active backend can actually enforce. */
enum class IsolationLevel {
    /** The process runs with the user's full rights. */
    NONE,

    /**
     * Code the model wrote runs under the operating system's sandbox (`sandbox-exec` on macOS,
     * `bwrap` on Linux): writes only in its writable roots, no network, credentials unreadable.
     * The user's own toolchain still runs on the host, unless the user asked for every command
     * to be sandboxed.
     */
    OS_SANDBOX,
}

/**
 * What a sandbox backend actually enforces for one process, so the caller can tell the model what
 * happened when the process hits a wall.
 *
 * @param writableRoots canonical roots the process may write to, its private temp dir included.
 * @param backend short name of the mechanism (`seatbelt`, `bubblewrap`).
 */
data class Confinement(
    val writableRoots: List<Path>,
    val networkBlocked: Boolean,
    val backend: String,
)

/**
 * A process ready to start, plus what has to happen after it ends.
 *
 * Close it once the process is gone (also after a timeout): a backend uses that to delete the
 * private temp dir of the run.
 *
 * @param confinement null when the process runs on the host without isolation.
 * @param absentProtectedPaths protected paths that did not exist before the start and that the
 *        backend cannot stop the process from creating; see [removeCreatedProtectedEntries].
 */
class PreparedProcess(
    val processBuilder: ProcessBuilder,
    val confinement: Confinement? = null,
    private val absentProtectedPaths: List<Path> = emptyList(),
    private val onClose: () -> Unit = {},
) : AutoCloseable {

    private val closed = AtomicBoolean(false)

    /**
     * Deletes the protected entries the process created although they did not exist before it
     * started, and returns them. A symlink is removed as a link; its target is never touched.
     */
    fun removeCreatedProtectedEntries(): List<Path> =
        absentProtectedPaths
            .filter { Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
            .onEach { deleteRecursively(it) }

    override fun close() {
        if (closed.compareAndSet(false, true)) onClose()
    }

    companion object {
        /** Deletes [path] and everything below it without following symbolic links. */
        fun deleteRecursively(path: Path) {
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
            Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes) =
                    FileVisitResult.CONTINUE.also { Files.delete(file) }

                override fun postVisitDirectory(dir: Path, exc: IOException?) =
                    FileVisitResult.CONTINUE.also {
                        if (exc != null) throw exc
                        Files.delete(dir)
                    }
            })
        }
    }
}

/** Raised when [ExecutionIsolationMode.REQUIRED] is set and no backend can honour the policy. */
class ExecutionIsolationUnavailable(message: String) : Exception(message)

/**
 * Starts processes under an [ExecutionPolicy].
 *
 * It gives the places that spawn processes (`run_code`, `run_terminal_command`, background
 * processes, the MCP stdio transport) one contract to hold, so a backend is a change in one
 * implementation instead of a change spread across the callers.
 */
interface ExecutionSandbox {

    /** What this backend can enforce. */
    val isolationLevel: IsolationLevel

    /**
     * Build a process for [command] under [policy].
     *
     * @throws ExecutionIsolationUnavailable when the configured mode demands isolation this
     *         backend cannot provide. Refusing is the point of that mode: without a way to fail
     *         closed, the setting is a convenience and not a control.
     */
    fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder

    /**
     * Build a process for [command] under [policy], with whatever the backend has to undo after it
     * ends. A backend that changes the command line, the environment or creates a temp dir
     * overrides this; callers that can close the result use it instead of [newProcessBuilder].
     *
     * @throws ExecutionIsolationUnavailable as [newProcessBuilder].
     */
    fun prepare(command: List<String>, policy: ExecutionPolicy): PreparedProcess =
        PreparedProcess(newProcessBuilder(command, policy))

    /**
     * True when a process under [policy] has to be started by this sandbox, confined or refused,
     * and so must not be handed to another runner such as the terminal of an IDE.
     */
    fun requiresLocalProcess(policy: ExecutionPolicy): Boolean = false
}
