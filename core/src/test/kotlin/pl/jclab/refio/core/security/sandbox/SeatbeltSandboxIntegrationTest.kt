package pl.jclab.refio.core.security.sandbox

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.security.ExecutionPolicy
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The macOS profile on the real kernel: what code the model wrote can and cannot do. Skipped where
 * `sandbox-exec` does not work (another OS, or Refio's tests themselves running inside a sandbox).
 * A fake home directory is used, so the user's real keys are never touched.
 */
@EnabledOnOs(OS.MAC)
class SeatbeltSandboxIntegrationTest {

    @TempDir
    lateinit var root: Path

    private lateinit var project: Path
    private lateinit var home: Path

    @BeforeEach
    fun setUp() {
        assumeTrue(
            ExecutionSandboxes.detect().backendName == SeatbeltExecutionSandbox.NAME,
            "sandbox-exec not usable here: ${ExecutionSandboxes.detect().reason}",
        )
        project = Files.createDirectories(root.resolve("project"))
        home = Files.createDirectories(root.resolve("home"))
    }

    private data class Run(val exitCode: Int, val output: String)

    private fun run(script: String, policy: ExecutionPolicy = ExecutionPolicy.forModelCode(project, home)): Run {
        val sandbox = SeatbeltExecutionSandbox(tempRoot = root.resolve("tmp-root"))
        return sandbox.prepare(listOf("/bin/sh", "-c", script), policy).use { prepared ->
            val process = prepared.processBuilder.redirectErrorStream(true).start()
            val finished = process.waitFor(30, TimeUnit.SECONDS)
            if (!finished) process.destroyForcibly()
            assertTrue(finished, "the sandboxed script did not finish in 30 s")
            Run(process.exitValue(), process.inputStream.bufferedReader().readText())
        }
    }

    @Test
    fun `model code can write a file in the project`() {
        val result = run("echo ok > written.txt && cat written.txt")

        assertEquals(0, result.exitCode, result.output)
        assertEquals("ok\n", Files.readString(project.resolve("written.txt")))
    }

    @Test
    fun `model code can use its own temp dir`() {
        val result = run("echo ok > \"\$TMPDIR/scratch.txt\" && cat \"\$TMPDIR/scratch.txt\"")

        assertEquals(0, result.exitCode, result.output)
    }

    @Test
    fun `model code cannot write to the home directory`() {
        val result = run("echo x > '${home.resolve("planted.txt")}'")

        assertNotEquals(0, result.exitCode)
        assertTrue(result.output.contains("Operation not permitted"), result.output)
        assertFalse(Files.exists(home.resolve("planted.txt")))
    }

    @Test
    fun `model code cannot create the refio directory of the project`() {
        val result = run("mkdir -p .refio && echo 'hooks: []' > .refio/config.yaml")

        assertNotEquals(0, result.exitCode)
        assertFalse(Files.exists(project.resolve(".refio")), result.output)
    }

    @Test
    fun `model code cannot move git away to plant fresh hooks`() {
        Files.createDirectories(project.resolve(".git"))

        val result = run("mv .git .git-old && mkdir -p .git/hooks")

        assertNotEquals(0, result.exitCode)
        assertTrue(Files.isDirectory(project.resolve(".git")), result.output)
        assertFalse(Files.exists(project.resolve(".git-old")), result.output)
    }

    @Test
    fun `model code cannot read a file in a denied credential directory`() {
        val ssh = Files.createDirectories(home.resolve(".ssh"))
        Files.writeString(ssh.resolve("id_test"), "synthetic-private-key")
        Files.writeString(ssh.resolve("known_hosts"), "example.invalid ssh-ed25519 AAAA")

        val secret = run("cat '${ssh.resolve("id_test")}'")
        val knownHosts = run("cat '${ssh.resolve("known_hosts")}'")

        assertNotEquals(0, secret.exitCode)
        assertFalse(secret.output.contains("synthetic-private-key"), secret.output)
        assertEquals(0, knownHosts.exitCode, knownHosts.output)
    }

    @Test
    fun `model code cannot open a connection when the network is blocked`() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 3000
            val port = server.localPort

            val result = run("/usr/bin/curl -sS -m 5 http://127.0.0.1:$port/")

            assertNotEquals(0, result.exitCode, result.output)
            val accepted = try {
                server.accept().close()
                true
            } catch (timeout: SocketTimeoutException) {
                false
            }
            assertFalse(accepted, "the connection reached the listener: ${result.output}")
        }
    }

    @Test
    fun `a sandboxed terminal command writes in the project but not into a build cache of the home`() {
        val gradleCaches = Files.createDirectories(home.resolve(".gradle/caches"))
        val policy = ExecutionPolicy.forProjectCommands(project, networkAllowed = false, home = home)

        val inProject = run("mkdir -p build && echo ok > build/out.txt", policy)
        val inCache = run("echo x > '${gradleCaches.resolve("planted.jar")}'", policy)

        assertEquals(0, inProject.exitCode, inProject.output)
        assertNotEquals(0, inCache.exitCode)
        assertFalse(Files.exists(gradleCaches.resolve("planted.jar")), inCache.output)
    }
}
