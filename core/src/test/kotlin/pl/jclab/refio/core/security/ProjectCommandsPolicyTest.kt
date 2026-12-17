package pl.jclab.refio.core.security

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The policy of a terminal command the user asked to sandbox. Build caches in the home directory
 * stay read-only, because the host later runs what is in them.
 */
class ProjectCommandsPolicyTest {

    @TempDir
    lateinit var root: Path

    private val project: Path get() = Files.createDirectories(root.resolve("project"))

    /** A home with every build-tool cache a developer machine usually has. */
    private fun homeWithBuildCaches(): Path {
        val home = Files.createDirectories(root.resolve("home"))
        listOf(
            ".gradle/caches", ".gradle/wrapper/dists", ".gradle/init.d", ".m2/repository", ".npm/_cacache",
            ".cache/pip", ".cargo/registry", ".cargo/bin", ".konan/dependencies", ".ssh",
        ).forEach { Files.createDirectories(home.resolve(it)) }
        Files.writeString(home.resolve(".gradle/gradle.properties"), "org.gradle.jvmargs=-Xmx1g\n")
        return home
    }

    @Test
    fun `no directory of the home is writable, build caches included`() {
        val home = homeWithBuildCaches()

        val policy = ExecutionPolicy.forProjectCommands(project, networkAllowed = true, home = home)

        assertEquals(listOf(project.toAbsolutePath().normalize()), policy.writableRoots)
        assertFalse(policy.writableRoots.any { it.startsWith(home) }, "${policy.writableRoots}")
    }

    @Test
    fun `a home directory is writable only when the user listed it in extra writable roots`() {
        val home = homeWithBuildCaches()
        val gradleCaches = home.resolve(".gradle/caches")

        val policy = ExecutionPolicy.forProjectCommands(
            project, networkAllowed = true, home = home, extraWritableRoots = listOf(gradleCaches),
        )

        assertEquals(listOf(project.toAbsolutePath().normalize(), gradleCaches.toAbsolutePath().normalize()), policy.writableRoots)
    }

    @Test
    fun `protected project entries and denied credentials are the same as for model code`() {
        val home = homeWithBuildCaches()

        val commands = ExecutionPolicy.forProjectCommands(project, networkAllowed = true, home = home)
        val modelCode = ExecutionPolicy.forModelCode(project, home)

        assertEquals(modelCode.protectedPaths, commands.protectedPaths)
        assertTrue(project.resolve(".git/hooks") in commands.protectedPaths)
        assertEquals(modelCode.readDeniedPaths, commands.readDeniedPaths)
        assertEquals(modelCode.readAllowedPaths, commands.readAllowedPaths)
        assertTrue(home.resolve(".ssh") in commands.readDeniedPaths)
    }

    @Test
    fun `tokens of git, package registries and build tools are not readable, while their caches are`() {
        val home = homeWithBuildCaches()

        val denied = ExecutionPolicy.forModelCode(project, home).readDeniedPaths
        listOf(
            ".git-credentials", ".npmrc", ".gradle/gradle.properties", ".m2/settings.xml",
            ".cargo/credentials", ".cargo/credentials.toml", ".config/gh", ".pypirc",
        ).forEach { assertTrue(home.resolve(it) in denied, "$it must be hidden: $denied") }
        assertFalse(home.resolve(".gradle") in denied, "the build cache itself stays readable")
    }

    @Test
    fun `the network is open unless no-egress closes it`() {
        val home = homeWithBuildCaches()

        assertTrue(ExecutionPolicy.forProjectCommands(project, networkAllowed = true, home = home).networkAllowed)
        assertFalse(ExecutionPolicy.forProjectCommands(project, networkAllowed = false, home = home).networkAllowed)
        assertFalse(ExecutionPolicy.forModelCode(project, home).networkAllowed, "model code gets the network only when asked")
    }

    @Test
    fun `a command starts where it was asked to, and is marked as a confined toolchain run`() {
        val home = homeWithBuildCaches()
        val module = Files.createDirectories(project.resolve("app"))

        val policy = ExecutionPolicy.forProjectCommands(project, networkAllowed = true, home = home, workingDirectory = module)

        assertEquals(ExecutionIntent.CONFINED_TOOLCHAIN, policy.intent)
        assertEquals(module.toAbsolutePath().normalize(), policy.workingDirectory)
    }
}
