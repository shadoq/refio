package pl.jclab.refio.core.services.attempts

import pl.jclab.refio.core.logging.dualLogger
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

private val logger = dualLogger("GitWorktreeIsolation")

/** Runs git; separated so tests can check the setup without a repository of their own. */
fun interface GitRunner {
    fun run(dir: Path, args: List<String>): GitResult
}

data class GitResult(val exitCode: Int, val output: String, val error: String) {
    val ok: Boolean get() = exitCode == 0
}

/** Time limit of one git command whose output goes into a prompt: the user waits for it before the model starts. */
const val GIT_CONTEXT_TIMEOUT_SECONDS = 30L

/**
 * [GitRunner] over the `git` on the PATH.
 *
 * The output goes to a file, not a pipe: reading a pipe lasts until its last holder closes it, which
 * a hung git never does and a file system monitor git starts in the background does only when it
 * ends, so the time limit would never be looked at.
 */
class ProcessGitRunner(private val timeoutSeconds: Long = 300) : GitRunner {
    override fun run(dir: Path, args: List<String>): GitResult {
        val outFile = Files.createTempFile("refio-git", ".out")
        val errFile = Files.createTempFile("refio-git", ".err")
        var process: Process? = null
        try {
            process = ProcessBuilder(listOf("git") + args)
                .directory(dir.toFile())
                .redirectOutput(outFile.toFile())
                .redirectError(errFile.toFile())
                .start()
            process.outputStream.close()
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                return GitResult(-1, outFile.toFile().readText(), "git ${args.firstOrNull()} did not finish within $timeoutSeconds s")
            }
            return GitResult(process.exitValue(), outFile.toFile().readText(), Files.readString(errFile).trim())
        } catch (e: Exception) {
            return GitResult(-1, "", e.message ?: e.javaClass.simpleName)
        } finally {
            process?.takeIf { it.isAlive }?.let { hung ->
                hung.descendants().forEach { it.destroyForcibly() }
                hung.destroyForcibly().waitFor(KILL_GRACE_SECONDS, TimeUnit.SECONDS)
            }
            // Windows refuses to delete a file that a process git left running still holds.
            listOf(outFile, errFile).forEach { file -> runCatching { Files.deleteIfExists(file) } }
        }
    }

    private companion object {
        const val KILL_GRACE_SECONDS = 5L
    }
}

/**
 * Each attempt works in its own `git worktree`, so attempts can run at the same time. A worktree
 * starts from `HEAD` plus the project's uncommitted changes and untracked files, committed there as
 * the attempt's starting point; the attempt's change is the diff against that commit, and the
 * chosen one is brought into the project with `git apply`.
 */
class GitWorktreeIsolation(
    private val projectRoot: Path,
    /** Where each attempt's patch is kept after the run, e.g. `.refio/attempts/<taskId>`. */
    private val savedDir: Path,
    private val git: GitRunner = ProcessGitRunner(),
    private val tempParent: Path? = null,
    /** Most bytes of git-ignored files copied into each worktree. */
    private val maxIgnoredBytes: Long = DEFAULT_MAX_IGNORED_BYTES,
) : AttemptIsolation {
    override val name = "worktree"
    override val parallel = true

    private lateinit var top: Path
    private lateinit var relative: Path
    private var base: Path? = null
    private val worktrees = mutableListOf<Path>()
    private val patches = mutableMapOf<Int, Path>()

    override fun prepare(count: Int): List<Path> {
        top = topLevel(projectRoot, git) ?: throw AttemptSetupException("$projectRoot is not inside a git repository")
        relative = top.relativize(projectRoot.toRealPath())
        val baseDir = (tempParent?.let { Files.createTempDirectory(it, "refio-attempts-") } ?: Files.createTempDirectory("refio-attempts-"))
        base = baseDir
        val userPatch = git(top, "diff", "--binary", "HEAD").output.takeIf { it.isNotBlank() }?.let { text ->
            baseDir.resolve("uncommitted.patch").also { Files.writeString(it, text) }
        }
        val untracked = git(top, "ls-files", "--others", "--exclude-standard", "-z").output
            .split('\u0000').filter { it.isNotBlank() }
        val ignored = ignoredToCopy()
        return (1..count).map { number ->
            val tree = baseDir.resolve("attempt-$number")
            git(top, "worktree", "add", "--detach", tree.toString(), "HEAD")
            worktrees.add(tree)
            userPatch?.let { git(tree, "apply", "--binary", "--whitespace=nowarn", it.toString()) }
            untracked.forEach { path -> copy(top.resolve(path), tree.resolve(path)) }
            // Git leaves ignored files out of a worktree, yet builds often need them (local.properties,
            // .env); they stay out of the starting commit and so out of the attempt's change.
            ignored.forEach { path -> copy(top.resolve(path), tree.resolve(path)) }
            // An ignored project config would otherwise be missing from the attempt.
            val config = projectRoot.resolve(".refio").resolve("config.yaml")
            if (Files.isRegularFile(config)) {
                copy(config, tree.resolve(relative).resolve(".refio").resolve("config.yaml"))
            }
            git(tree, "add", "-A")
            git(
                tree, "-c", "user.name=Refio", "-c", "user.email=refio@localhost", "-c", "commit.gpgsign=false",
                "commit", "-q", "--no-verify", "--allow-empty", "-m", "refio attempt start",
            )
            tree.resolve(relative)
        }
    }

    override fun collect(index: Int): AttemptChanges {
        val tree = worktrees[index]
        git(tree, "add", "-A")
        val diff = git(tree, "diff", "--cached", "--binary", "HEAD", "--", ".", EXCLUDE_REFIO).output
        val files = git(tree, "diff", "--cached", "--name-only", "HEAD", "--", ".", EXCLUDE_REFIO).output
            .lines().filter { it.isNotBlank() }
        Files.createDirectories(savedDir)
        val patch = savedDir.resolve("attempt-${index + 1}.patch")
        Files.writeString(patch, diff)
        patches[index] = patch
        return AttemptChanges(diff, files, patch)
    }

    override fun apply(index: Int) {
        val patch = patches[index] ?: throw IllegalStateException("attempt ${index + 1} was not collected")
        if (Files.size(patch) == 0L) {
            return
        }
        val result = git.run(top, listOf("apply", "--binary", "--whitespace=nowarn", patch.toString()))
        if (!result.ok) {
            throw IllegalStateException("git apply of attempt ${index + 1} failed: ${result.error.take(500)}")
        }
    }

    override fun cleanup() {
        worktrees.forEach { tree ->
            val result = git.run(top, listOf("worktree", "remove", "--force", tree.toString()))
            if (!result.ok) {
                logger.warn { "[ATTEMPTS] could not remove worktree $tree: ${result.error}" }
            }
        }
        if (worktrees.isNotEmpty()) {
            git.run(top, listOf("worktree", "prune"))
        }
        base?.let { dir -> runCatching { dir.toFile().deleteRecursively() } }
    }

    /** Runs a setup step that must succeed. */
    private fun git(dir: Path, vararg args: String): GitResult {
        val result = git.run(dir, args.toList())
        if (!result.ok) {
            throw AttemptSetupException("git ${args.first()} failed in $dir: ${result.error.take(500)}")
        }
        return result
    }

    /**
     * The git-ignored files a worktree gets: everything ignored outside build and tool directories,
     * smallest first, until [maxIgnoredBytes].
     */
    private fun ignoredToCopy(): List<String> {
        val candidates = git(top, "ls-files", "--others", "--ignored", "--exclude-standard", "-z").output
            .split('\u0000')
            .filter { it.isNotBlank() }
            .filter { path -> path.split('/').dropLast(1).none { it in SequentialCopyIsolation.SKIPPED_DIRS } }
            .mapNotNull { path -> top.resolve(path).takeIf { Files.isRegularFile(it) }?.let { path to Files.size(it) } }
            .sortedBy { it.second }
        var total = 0L
        return candidates.takeWhile { (_, size) -> (total + size <= maxIgnoredBytes).also { if (it) total += size } }.map { it.first }
    }

    private fun copy(from: Path, to: Path) {
        if (!Files.isRegularFile(from)) {
            return
        }
        Files.createDirectories(to.parent)
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        /** The attempt's own long-task notes stay out of its change. */
        private const val EXCLUDE_REFIO = ":(exclude,glob)**/.refio/**"

        const val DEFAULT_MAX_IGNORED_BYTES = 50L * 1024 * 1024

        /** The top of the git repository [dir] is in, or null when it is not in one. */
        fun topLevel(dir: Path, git: GitRunner = ProcessGitRunner()): Path? {
            val result = git.run(dir, listOf("rev-parse", "--show-toplevel"))
            if (!result.ok) {
                return null
            }
            return runCatching { Path.of(result.output.trim()).toRealPath() }.getOrNull()
        }
    }
}
