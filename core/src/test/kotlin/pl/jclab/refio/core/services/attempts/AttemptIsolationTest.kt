package pl.jclab.refio.core.services.attempts

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Attempts must not see each other's files, and the project must end up with the change of
 * exactly one attempt: nothing of the others, and nothing lost of what the user had before.
 */
class AttemptIsolationTest {

    @TempDir
    lateinit var tmp: Path

    private val project get() = tmp.resolve("project")
    private val saved get() = tmp.resolve("saved")

    private fun write(root: Path, path: String, text: String) {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    private fun read(path: String): String? = project.resolve(path).takeIf { Files.exists(it) }?.let(Files::readString)

    @Test
    fun `sequential attempts each start from the original project and the chosen one is applied`() {
        write(project, "src/A.kt", "a1")
        write(project, "src/Old.kt", "old")
        write(project, "build/out.bin", "ignored")
        val isolation = SequentialCopyIsolation(project, saved, maxCopyBytes = 10_000_000, tempParent = tmp)
        val dirs = isolation.prepare(2)
        assertEquals(listOf(project, project), dirs)

        // Attempt 1 edits, adds and deletes.
        write(project, "src/A.kt", "a-attempt1")
        write(project, "src/New.kt", "new")
        Files.delete(project.resolve("src/Old.kt"))
        val first = isolation.collect(0)
        assertEquals("a1", read("src/A.kt"), "attempt 2 must start from the original")
        assertEquals("old", read("src/Old.kt"))
        assertEquals(null, read("src/New.kt"))
        assertEquals(setOf("src/A.kt", "src/New.kt", "src/Old.kt"), first.files.toSet())
        assertTrue(first.diff.contains("a-attempt1"), first.diff)

        write(project, "src/A.kt", "a-attempt2")
        isolation.collect(1)
        assertEquals("a1", read("src/A.kt"))

        isolation.apply(0)
        isolation.cleanup()

        assertEquals("a-attempt1", read("src/A.kt"))
        assertEquals("new", read("src/New.kt"))
        assertEquals(null, read("src/Old.kt"))
        assertEquals("ignored", read("build/out.bin"), "build output is not touched")
        assertTrue(Files.exists(saved.resolve("attempt-2/files/src/A.kt")), "a losing attempt stays saved")
    }

    @Test
    fun `a source package named build is undone like any code, a module's build output is left alone`() {
        write(project, "core/build.gradle.kts", "plugins {}")
        write(project, "core/build/classes/A.class", "compiled")
        write(project, "core/src/com/acme/build/Config.java", "v1")
        val isolation = SequentialCopyIsolation(project, saved, maxCopyBytes = 10_000_000, tempParent = tmp)
        isolation.prepare(2)

        write(project, "core/src/com/acme/build/Config.java", "attempt 1")
        write(project, "core/build/classes/A.class", "recompiled")
        val first = isolation.collect(0)
        isolation.cleanup()

        assertEquals(listOf("core/src/com/acme/build/Config.java"), first.files)
        assertEquals("v1", read("core/src/com/acme/build/Config.java"), "attempt 2 must not start on attempt 1's edit")
        assertEquals("recompiled", read("core/build/classes/A.class"), "build output is not put back")
    }

    @Test
    fun `sequential attempts refuse a project larger than the copy limit`() {
        write(project, "big.txt", "x".repeat(2_000))
        val isolation = SequentialCopyIsolation(project, saved, maxCopyBytes = 1_000, tempParent = tmp)

        val error = runCatching { isolation.prepare(2) }.exceptionOrNull()

        assertTrue(error is AttemptSetupException, "got $error")
    }

    @Test
    fun `worktree attempts start with the user's uncommitted work and apply only the chosen change`() {
        val git = ProcessGitRunner()
        assumeTrue(git.run(tmp, listOf("--version")).ok, "git is not installed")
        Files.createDirectories(project)
        fun sh(vararg args: String) = assertTrue(git.run(project, args.toList()).ok, "git ${args.joinToString(" ")}")
        sh("init", "-q")
        // A global core.autocrlf=true (common on Windows) would check the worktree out with CRLF.
        sh("config", "core.autocrlf", "false")
        write(project, "A.txt", "committed\n")
        sh("add", "-A")
        sh("-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "init")
        // Work the user has not committed: an edit and a new file.
        write(project, "A.txt", "committed\nuser edit\n")
        write(project, "Untracked.txt", "mine\n")

        val isolation = GitWorktreeIsolation(project, saved, git, tempParent = tmp)
        val dirs = isolation.prepare(2)
        assertEquals("committed\nuser edit\n", Files.readString(dirs[0].resolve("A.txt")), "the attempt sees the user's edit")
        assertTrue(Files.exists(dirs[1].resolve("Untracked.txt")))

        write(dirs[0], "A.txt", "committed\nuser edit\nattempt one\n")
        write(dirs[0], ".refio/progress.md", "notes of the attempt")
        write(dirs[1], "B.txt", "attempt two\n")
        val first = isolation.collect(0)
        isolation.collect(1)
        assertEquals(listOf("A.txt"), first.files, "the attempt's own notes are not part of its change")

        isolation.apply(0)
        isolation.cleanup()

        assertEquals("committed\nuser edit\nattempt one\n", read("A.txt"), "the user's edit is kept, not doubled")
        assertEquals("mine\n", read("Untracked.txt"))
        assertFalse(Files.exists(project.resolve("B.txt")), "the other attempt is not applied")
        assertFalse(Files.exists(dirs[0]), "worktrees are removed")
        assertTrue(Files.exists(saved.resolve("attempt-2.patch")))
    }

    @Test
    fun `a sequential attempt whose change cannot be saved is still undone before the next one`() {
        write(project, "src/A.kt", "a1")
        // A file where the saved changes should go: saving the attempt's change fails halfway.
        Files.createDirectories(tmp)
        Files.writeString(saved, "not a directory")
        val isolation = SequentialCopyIsolation(project, saved.resolve("x"), maxCopyBytes = 10_000_000, tempParent = tmp)
        isolation.prepare(2)

        write(project, "src/A.kt", "a-attempt1")
        write(project, "src/New.kt", "new")
        val error = runCatching { isolation.collect(0) }.exceptionOrNull()

        assertTrue(error != null && error !is AttemptRestoreException, "saving failed but the project was put back: $error")
        assertEquals("a1", read("src/A.kt"), "attempt 2 must not start on top of attempt 1")
        assertEquals(null, read("src/New.kt"))
    }

    @Test
    fun `worktree attempts get the ignored files a build needs, but not build output`() {
        val git = ProcessGitRunner()
        assumeTrue(git.run(tmp, listOf("--version")).ok, "git is not installed")
        Files.createDirectories(project)
        fun sh(vararg args: String) = assertTrue(git.run(project, args.toList()).ok, "git ${args.joinToString(" ")}")
        sh("init", "-q")
        write(project, ".gitignore", "local.properties\nbuild/\nbig.bin\n")
        write(project, "A.txt", "committed\n")
        sh("add", "-A")
        sh("-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "init")
        write(project, "local.properties", "sdk.dir=/sdk\n")
        write(project, "build/out.bin", "output")
        write(project, "big.bin", "x".repeat(2_000))

        val isolation = GitWorktreeIsolation(project, saved, git, tempParent = tmp, maxIgnoredBytes = 1_000)
        try {
            val dirs = isolation.prepare(1)
            assertEquals("sdk.dir=/sdk\n", Files.readString(dirs[0].resolve("local.properties")))
            assertFalse(Files.exists(dirs[0].resolve("build/out.bin")), "build output is not copied")
            assertFalse(Files.exists(dirs[0].resolve("big.bin")), "files over the size cap are not copied")
            val change = isolation.collect(0)
            assertTrue(change.files.isEmpty(), "copied ignored files are not the attempt's change: ${change.files}")
        } finally {
            isolation.cleanup()
        }
    }

    // Both run outside the temp dir: a process left behind would keep it from being deleted.
    @Test
    fun `a git command that hangs is given up at its time limit`() {
        val git = ProcessGitRunner(timeoutSeconds = 2)
        assumeTrue(ProcessGitRunner().run(Path.of("."), listOf("--version")).ok, "git is not installed")

        val result = git.run(Path.of("."), listOf("-c", "alias.hang=!sleep 15", "hang"))

        assertFalse(result.ok, "a command that did not finish must not count as done")
        assertTrue("did not finish within 2 s" in result.error, result.error)
    }

    @Test
    fun `a process git leaves running does not hold up its result`() {
        val git = ProcessGitRunner()
        assumeTrue(git.run(Path.of("."), listOf("--version")).ok, "git is not installed")

        val started = System.nanoTime()
        val result = git.run(Path.of("."), listOf("-c", "alias.leave=!sleep 15 & echo done", "leave"))
        val seconds = (System.nanoTime() - started) / 1_000_000_000

        assertEquals("done", result.output.trim(), result.error)
        assertTrue(seconds < 12, "waited $seconds s for a process git does not wait for")
    }

    @Test
    fun `a directory outside git cannot use worktrees`() {
        Files.createDirectories(project)
        val isolation = GitWorktreeIsolation(project, saved, tempParent = tmp)

        val error = runCatching { isolation.prepare(2) }.exceptionOrNull()

        assertTrue(error is AttemptSetupException, "got $error")
    }
}
