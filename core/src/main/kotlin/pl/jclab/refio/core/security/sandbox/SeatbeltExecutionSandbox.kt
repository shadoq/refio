package pl.jclab.refio.core.security.sandbox

import pl.jclab.refio.core.security.Confinement
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.security.ExecutionSandbox
import pl.jclab.refio.core.security.IsolationLevel
import pl.jclab.refio.core.security.PreparedProcess
import java.nio.file.Path

/**
 * A Seatbelt profile ready for `sandbox-exec -p`: the rule text and the values of the parameters it
 * refers to. Every path travels as a parameter and never as a literal in [text], so a quote or a
 * parenthesis in a folder name cannot change the rules.
 */
data class SeatbeltProfile(
    val text: String,
    val parameters: List<Pair<String, String>>,
)

/**
 * Runs code the model wrote under macOS `sandbox-exec` with a profile that denies everything by
 * default: writes only in the writable roots and the run's own temp dir, never in the protected
 * entries of the project, no reads of credentials, no network.
 *
 * Limits damage done by a wrong model or injected content; it is not a security boundary against
 * a determined attacker.
 *
 * @param tempRoot where the private temp dir of each run is created.
 */
class SeatbeltExecutionSandbox(
    private val executable: Path = EXECUTABLE,
    private val tempRoot: Path = Path.of(System.getProperty("java.io.tmpdir")),
) : ExecutionSandbox {

    override val isolationLevel: IsolationLevel = IsolationLevel.OS_SANDBOX

    override fun prepare(command: List<String>, policy: ExecutionPolicy): PreparedProcess {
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
            // The profile denies creating a protected entry, so nothing has to be cleaned up after.
            return PreparedProcess(processBuilder, confinement, onClose = { deleteRunTempDir(tempDir) })
        } catch (e: RuntimeException) {
            deleteRunTempDir(tempDir)
            throw e
        }
    }

    /** Prefer [prepare]: a process started from this builder leaves its temp dir behind. */
    override fun newProcessBuilder(command: List<String>, policy: ExecutionPolicy): ProcessBuilder =
        prepare(command, policy).processBuilder

    /** The full `sandbox-exec` command line that runs [command] under [policy]. */
    fun commandLine(command: List<String>, policy: ExecutionPolicy, tempDir: Path): List<String> {
        val profile = profile(policy, tempDir)
        return buildList {
            add(executable.toString())
            add("-p")
            add(profile.text)
            profile.parameters.forEach { (name, value) -> add("-D$name=$value") }
            add("--")
            addAll(command)
        }
    }

    companion object {
        const val NAME = "seatbelt"
        val EXECUTABLE: Path = Path.of("/usr/bin/sandbox-exec")

        private const val BASE_PROFILE_RESOURCE = "/sandbox/macos-base.sb"

        private val baseProfile: String by lazy {
            val stream = SeatbeltExecutionSandbox::class.java.getResourceAsStream(BASE_PROFILE_RESOURCE)
                ?: error("Missing resource $BASE_PROFILE_RESOURCE")
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

        /** Canonical writable roots of a run: the policy's roots plus its private [tempDir]. */
        fun writableRoots(policy: ExecutionPolicy, tempDir: Path): List<Path> =
            (policy.writableRoots.map(::canonicalPath) + listOf(canonicalPath(tempDir))).distinct()

        /** Builds the profile for [policy]; [tempDir] is the run's private temp dir. */
        fun profile(policy: ExecutionPolicy, tempDir: Path): SeatbeltProfile {
            val parameters = mutableListOf<Pair<String, String>>()
            fun param(prefix: String, index: Int, path: Path): String {
                val name = "${prefix}_$index"
                parameters += name to path.toString()
                return "(param \"$name\")"
            }

            val roots = writableRoots(policy, tempDir)
            // A protected entry may be a symlink: protect the link (so it cannot be replaced) and
            // what it points to (so it cannot be written through).
            val protected = policy.protectedPaths
                .flatMap { listOf(lexicalCanonicalPath(it), canonicalPath(it)) }
                .distinct()
            // Renaming a directory that holds a protected entry would move the entry away and let
            // the code create a fresh one, so those directories and the roots stay where they are.
            val unlinkGuards = (roots + protected.flatMap { entry ->
                val root = roots.firstOrNull { entry.startsWith(it) && entry != it } ?: return@flatMap emptyList()
                generateSequence(entry.parent) { it.parent }.takeWhile { it != root && it.startsWith(root) }.toList()
            }).distinct()
            val readDenied = policy.readDeniedPaths.map(::canonicalPath).distinct()
            val readAllowed = policy.readAllowedPaths.map(::canonicalPath).distinct()

            val rules = buildString {
                appendLine()
                appendLine("; Writable roots of this run.")
                append("(allow file-write*")
                roots.forEachIndexed { i, root -> append(" (subpath ${param("WRITABLE_ROOT", i, root)})") }
                appendLine(")")
                if (protected.isNotEmpty()) {
                    appendLine("; Entries Refio reads as instructions or configuration: never written or created.")
                    protected.forEachIndexed { i, entry ->
                        val ref = param("PROTECTED", i, entry)
                        appendLine("(deny file-write* (literal $ref) (subpath $ref))")
                    }
                }
                appendLine("; Neither the roots nor the directories holding protected entries can be renamed or removed.")
                unlinkGuards.forEachIndexed { i, dir ->
                    appendLine("(deny file-write-unlink (literal ${param("UNLINK_GUARD", i, dir)}))")
                }
                if (readDenied.isNotEmpty()) {
                    appendLine("; Credentials and Refio's own data: neither read nor written.")
                    readDenied.forEachIndexed { i, entry ->
                        val ref = param("READ_DENIED", i, entry)
                        appendLine("(deny file-read* file-write* (literal $ref) (subpath $ref))")
                    }
                }
                if (readAllowed.isNotEmpty()) {
                    appendLine("; Files under a denied directory that hold nothing secret.")
                    readAllowed.forEachIndexed { i, entry ->
                        appendLine("(allow file-read* (literal ${param("READ_ALLOWED", i, entry)}))")
                    }
                }
                if (policy.networkAllowed) {
                    appendLine("; Network allowed for this run.")
                    appendLine("(allow network*)")
                    appendLine("(allow mach-lookup (global-name \"com.apple.dnssd.service\") (global-name \"com.apple.mDNSResponder\"))")
                }
            }
            return SeatbeltProfile(baseProfile + rules, parameters)
        }
    }
}
