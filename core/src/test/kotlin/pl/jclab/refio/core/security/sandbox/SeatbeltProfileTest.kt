package pl.jclab.refio.core.security.sandbox

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.security.ExecutionPolicy
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What the macOS profile allows code the model wrote to do, read from the profile text and its
 * parameters. Whether macOS honours the profile is checked in [SeatbeltSandboxIntegrationTest].
 */
@DisabledOnOs(OS.WINDOWS)
class SeatbeltProfileTest {

    @TempDir
    lateinit var root: Path

    private val project: Path get() = Files.createDirectories(root.resolve("project"))
    private val home: Path get() = Files.createDirectories(root.resolve("home"))
    private val runTemp: Path get() = Files.createDirectories(root.resolve("run-temp"))

    private fun profile(policy: ExecutionPolicy = ExecutionPolicy.forModelCode(project, home)) =
        SeatbeltExecutionSandbox.profile(policy, runTemp)

    private fun SeatbeltProfile.valuesOf(prefix: String): List<String> =
        parameters.filter { it.first.startsWith("${prefix}_") }.map { it.second }

    private fun real(path: Path): String = canonicalPath(path).toString()

    @Test
    fun `model code may write only under the project and its own temp dir`() {
        val profile = profile()

        assertEquals(listOf(real(project), real(runTemp)), profile.valuesOf("WRITABLE_ROOT"))
        val allowWrites = profile.text.lines().filter { it.startsWith("(allow file-write*") }
        assertEquals(1, allowWrites.size, "one allow rule for writes, made of the roots only: ${profile.text}")
        assertEquals(
            "(allow file-write* (subpath (param \"WRITABLE_ROOT_0\")) (subpath (param \"WRITABLE_ROOT_1\")))",
            allowWrites.single(),
        )
        assertTrue(profile.text.contains("(deny default)"), "everything not allowed is denied")
    }

    @Test
    fun `refio config, git hooks and git config stay read-only inside a writable project`() {
        Files.createDirectories(project.resolve(".refio"))
        Files.createDirectories(project.resolve(".git/hooks"))
        Files.writeString(project.resolve(".git/config"), "[core]\n")

        val profile = profile()
        val protected = profile.valuesOf("PROTECTED")

        listOf(".refio", ".git/hooks", ".git/config", "AGENTS.md", ".claude").forEach { entry ->
            assertTrue(real(project.resolve(entry)) in protected, "$entry must be protected: $protected")
        }
        protected.indices.forEach { i ->
            assertTrue(
                profile.text.contains("(deny file-write* (literal (param \"PROTECTED_$i\")) (subpath (param \"PROTECTED_$i\")))"),
                "protected entry $i has a deny rule",
            )
        }
        val lastAllow = profile.text.indexOf("(allow file-write*")
        val firstDeny = profile.text.indexOf("(deny file-write* (literal (param \"PROTECTED_0\")")
        assertTrue(lastAllow in 0 until firstDeny, "the deny has to come after the allow: the later rule wins")
    }

    @Test
    fun `creating a missing protected directory is denied too`() {
        assertFalse(Files.exists(project.resolve(".refio")))

        val profile = profile()

        assertTrue(
            real(project.resolve(".refio")) in profile.valuesOf("PROTECTED"),
            "a protected entry that does not exist yet is still in the profile, so mkdir is denied",
        )
    }

    @Test
    fun `renaming the directory that holds git hooks is denied, so fresh hooks cannot be planted`() {
        Files.createDirectories(project.resolve(".git"))

        val guards = profile().valuesOf("UNLINK_GUARD")

        assertTrue(real(project.resolve(".git")) in guards, "guards: $guards")
        assertTrue(real(project) in guards, "the project root itself cannot be moved away: $guards")
    }

    @Test
    fun `paths reach the profile as parameters so a quote in a folder name cannot change the rules`() {
        val hostile = Files.createDirectories(root.resolve("a\"b) (allow file-write* (subpath \""))
        val policy = ExecutionPolicy.forModelCode(hostile, home)

        val profile = SeatbeltExecutionSandbox.profile(policy, runTemp)

        assertFalse(profile.text.contains(hostile.toString()), "no path is pasted into the rules")
        assertFalse(profile.text.contains(root.toString()), "no path is pasted into the rules")
        assertTrue(real(hostile) in profile.valuesOf("WRITABLE_ROOT"))
        val commandLine = SeatbeltExecutionSandbox(Path.of("/usr/bin/sandbox-exec"))
            .commandLine(listOf("/bin/sh", "-c", "true"), policy, runTemp)
        assertTrue("-DWRITABLE_ROOT_0=${real(hostile)}" in commandLine, "the path travels as one -D argument")
        assertEquals(listOf("--", "/bin/sh", "-c", "true"), commandLine.takeLast(4))
    }

    @Test
    fun `ssh keys are unreadable but known_hosts and public keys stay readable`() {
        val ssh = Files.createDirectories(home.resolve(".ssh"))
        Files.writeString(ssh.resolve("id_test"), "synthetic-private-key")
        Files.writeString(ssh.resolve("id_test.pub"), "synthetic-public-key")
        Files.writeString(ssh.resolve("known_hosts"), "example.invalid ssh-ed25519 AAAA")

        val profile = profile()

        assertTrue(real(ssh) in profile.valuesOf("READ_DENIED"))
        assertTrue(real(home.resolve(".refio")) in profile.valuesOf("READ_DENIED"), "Refio's own database too")
        val allowed = profile.valuesOf("READ_ALLOWED")
        assertTrue(real(ssh.resolve("known_hosts")) in allowed, "allowed: $allowed")
        assertTrue(real(ssh.resolve("id_test.pub")) in allowed, "allowed: $allowed")
        assertFalse(real(ssh.resolve("id_test")) in allowed, "the private key stays denied: $allowed")
        val deny = profile.text.indexOf("(deny file-read* file-write* (literal (param \"READ_DENIED_0\"))")
        val allow = profile.text.indexOf("(allow file-read* (literal (param \"READ_ALLOWED_0\")))")
        assertTrue(deny in 0 until allow, "the exception has to follow the deny to win over it")
    }

    @Test
    fun `blocked network leaves no network allow rule in the profile`() {
        val blocked = profile()
        val allowed = profile(ExecutionPolicy.forModelCode(project, home).copy(networkAllowed = true))

        assertFalse(blocked.text.contains("(allow network"), blocked.text)
        assertTrue(allowed.text.contains("(allow network*)"), "the switch is real, not a constant")
    }

    @Test
    fun `tmp and private tmp are treated as the same root`() {
        val target = Files.createDirectories(root.resolve("real-project"))
        val link = root.resolve("linked-project")
        assumeTrue(runCatching { Files.createSymbolicLink(link, target) }.isSuccess, "symlinks not available")

        val profile = SeatbeltExecutionSandbox.profile(ExecutionPolicy.forModelCode(link, home), runTemp)

        assertEquals(real(target), profile.valuesOf("WRITABLE_ROOT").first(), "Seatbelt matches real paths only")
        assertTrue(real(target.resolve(".refio")) in profile.valuesOf("PROTECTED"))
    }
}
