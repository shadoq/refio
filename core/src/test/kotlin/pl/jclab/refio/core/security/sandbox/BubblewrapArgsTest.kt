package pl.jclab.refio.core.security.sandbox

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.security.ExecutionPolicy
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The `bwrap` command line built for code the model wrote. Built and checked on any Unix; nothing
 * here starts bwrap, so the tests run where it is not installed.
 */
@DisabledOnOs(OS.WINDOWS)
class BubblewrapArgsTest {

    @TempDir
    lateinit var root: Path

    private val bwrap = Path.of("/usr/bin/bwrap")
    private val project: Path get() = Files.createDirectories(root.resolve("project"))
    private val home: Path get() = Files.createDirectories(root.resolve("home"))
    private val runTemp: Path get() = Files.createDirectories(root.resolve("run-temp"))
    private val command = listOf("/bin/sh", "-c", "python3 script.py")

    private fun real(path: Path): String = canonicalPath(path).toString()

    private fun args(policy: ExecutionPolicy = ExecutionPolicy.forModelCode(project, home)) =
        BubblewrapExecutionSandbox(bwrap).commandLine(command, policy, runTemp)

    /** Index of the three-word mount option [option] [source] [target], or -1. */
    private fun List<String>.indexOfMount(option: String, source: String, target: String = source): Int =
        indices.firstOrNull { i -> i + 2 < size && this[i] == option && this[i + 1] == source && this[i + 2] == target } ?: -1

    @Test
    fun `project and temp dir are bound writable over a read-only root`() {
        val args = args()

        val readOnlyRoot = args.indexOfMount("--ro-bind", "/")
        val projectBind = args.indexOfMount("--bind", real(project))
        val tempBind = args.indexOfMount("--bind", real(runTemp))
        assertTrue(readOnlyRoot >= 0, "$args")
        assertTrue(projectBind > readOnlyRoot, "the project bind has to come after the read-only root: $args")
        assertTrue(tempBind > readOnlyRoot, "$args")
        assertEquals(2, args.count { it == "--bind" }, "nothing else is writable: $args")
        assertEquals(listOf("--chdir", real(project), "--") + command, args.takeLast(3 + command.size))
    }

    @Test
    fun `missing refio directory is created before it is bound read-only`() {
        val refio = project.resolve(".refio")
        assertFalse(Files.exists(refio))

        BubblewrapExecutionSandbox(bwrap, tempRoot = root.resolve("tmp-root"))
            .prepare(command, ExecutionPolicy.forModelCode(project, home))
            .use { prepared ->
                assertTrue(Files.isDirectory(refio), "created before the start, so a hook cannot appear in it")
                val args = prepared.processBuilder.command()
                val refioBind = args.indexOfMount("--ro-bind", real(refio))
                assertTrue(refioBind > args.indexOfMount("--bind", real(project)), "read-only over the writable project: $args")
            }
    }

    @Test
    fun `existing git hooks and config are bound read-only, missing ones are not mounted`() {
        Files.createDirectories(project.resolve(".git/hooks"))
        Files.writeString(project.resolve(".git/config"), "[core]\n")

        val args = args()

        assertTrue(args.indexOfMount("--ro-bind", real(project.resolve(".git/hooks"))) >= 0, "$args")
        assertTrue(args.indexOfMount("--ro-bind", real(project.resolve(".git/config"))) >= 0, "$args")
        assertFalse(args.any { it.endsWith("/.idea") }, "a missing entry cannot be mounted: $args")
    }

    @Test
    fun `blocked network unshares the network namespace`() {
        val blocked = args()
        val allowed = args(ExecutionPolicy.forModelCode(project, home).copy(networkAllowed = true))

        assertTrue("--unshare-net" in blocked, "$blocked")
        assertFalse("--unshare-net" in allowed, "$allowed")
    }

    @Test
    fun `bwrap is taken from system directories and never from the project`() {
        val planted = project.resolve("bwrap")

        assertNull(ExecutionSandboxes.findBubblewrap { it == planted })
        assertEquals(Path.of("/usr/local/bin/bwrap"), ExecutionSandboxes.findBubblewrap { it == Path.of("/usr/local/bin/bwrap") })
        assertEquals(Path.of("/usr/bin/bwrap"), ExecutionSandboxes.findBubblewrap { true }, "/usr/bin comes first")
        assertEquals(bwrap.toString(), args().first())
    }

    @Test
    fun `every run dies with its parent and gets its own session`() {
        val args = args()

        assertTrue("--die-with-parent" in args, "$args")
        assertTrue("--new-session" in args, "without it the code could push keystrokes into the terminal: $args")
        assertTrue("--unshare-pid" in args, "$args")
        assertTrue("--unshare-user" in args, "$args")
    }

    @Test
    fun `credential directories are hidden and only known_hosts comes back`() {
        val ssh = Files.createDirectories(home.resolve(".ssh"))
        Files.writeString(ssh.resolve("id_test"), "synthetic-private-key")
        Files.writeString(ssh.resolve("known_hosts"), "example.invalid ssh-ed25519 AAAA")
        Files.writeString(home.resolve(".netrc"), "machine example.invalid login x password y")

        val args = args()

        val tmpfs = args.indices.firstOrNull { args[it] == "--tmpfs" && args[it + 1] == real(ssh) } ?: -1
        assertTrue(tmpfs >= 0, "$args")
        assertTrue(args.indexOfMount("--ro-bind", real(ssh.resolve("known_hosts"))) > tmpfs, "$args")
        assertTrue(args.indexOfMount("--ro-bind", "/dev/null", real(home.resolve(".netrc"))) >= 0, "a file is covered by an empty one: $args")
        assertFalse(args.any { it.endsWith("id_test") }, "$args")
    }

    @Test
    fun `credentials stay hidden when the project is the home directory`() {
        val ssh = Files.createDirectories(home.resolve(".ssh"))
        Files.writeString(ssh.resolve("known_hosts"), "example.invalid ssh-ed25519 AAAA")

        val args = BubblewrapExecutionSandbox(bwrap).commandLine(command, ExecutionPolicy.forModelCode(home, home), runTemp)

        val homeBind = args.indexOfMount("--bind", real(home))
        val tmpfs = args.indices.firstOrNull { args[it] == "--tmpfs" && args[it + 1] == real(ssh) } ?: -1
        assertTrue(homeBind >= 0, "$args")
        assertTrue(tmpfs > homeBind, "a later bind of the home would uncover ~/.ssh again: $args")
        assertTrue(args.indexOfMount("--ro-bind", real(ssh.resolve("known_hosts"))) > tmpfs, "$args")
    }

    @Test
    fun `protected entry created during the run is removed afterwards, one that existed is kept`() {
        Files.createDirectories(project.resolve(".vscode"))
        val prepared = BubblewrapExecutionSandbox(bwrap, tempRoot = root.resolve("tmp-root"))
            .prepare(command, ExecutionPolicy.forModelCode(project, home))

        // What the code would have done inside the sandbox:
        Files.createDirectories(project.resolve(".idea"))
        Files.writeString(project.resolve(".idea/workspace.xml"), "<x/>")
        Files.writeString(project.resolve(".vscode/settings.json"), "{}")

        val removed = prepared.use { it.removeCreatedProtectedEntries() }

        assertEquals(listOf(canonicalPath(project.resolve(".idea"))), removed)
        assertFalse(Files.exists(project.resolve(".idea")))
        assertTrue(Files.exists(project.resolve(".vscode/settings.json")), "an entry the user already had is not touched")
    }

    @Test
    fun `temp dir of a run is deleted when the prepared process is closed`() {
        val prepared = BubblewrapExecutionSandbox(bwrap, tempRoot = root.resolve("tmp-root"))
            .prepare(command, ExecutionPolicy.forModelCode(project, home))
        val tempDir = Path.of(prepared.processBuilder.environment().getValue("TMPDIR"))
        Files.writeString(tempDir.resolve("left-over.txt"), "x")

        prepared.close()

        assertFalse(Files.exists(tempDir))
    }
}
