package pl.jclab.refio.core.security.sandbox

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.security.ExecutionIntent
import pl.jclab.refio.core.security.ExecutionIsolationScope
import pl.jclab.refio.core.security.ExecutionPolicy
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which terminal commands go into the sandbox and with what policy. Nothing is started here.
 */
class CommandIsolationPolicyTest {

    @TempDir
    lateinit var root: Path

    private val project: Path get() = Files.createDirectories(root.resolve("project"))
    private val home: Path get() = Files.createDirectories(root.resolve("home"))

    private fun policy(
        scope: ExecutionIsolationScope = ExecutionIsolationScope.ALL_COMMANDS,
        excluded: List<String> = emptyList(),
        networkAllowed: Boolean = true,
        extraRoots: List<Path> = emptyList(),
    ) = CommandIsolationPolicy(
        projectRoot = project,
        scope = { scope },
        excludedCommands = { excluded },
        networkAllowed = { networkAllowed },
        extraWritableRoots = { extraRoots },
        home = home,
    )

    @Test
    fun `scope model_code keeps every terminal command on the host as before`() {
        val result = policy(scope = ExecutionIsolationScope.MODEL_CODE).forCommand("./gradlew test", project)

        assertEquals(CommandIsolationPolicy.hostPolicy(project), result)
        assertEquals(ExecutionIntent.PROJECT_TOOLCHAIN, result.intent)
    }

    @Test
    fun `the scope is model_code unless the user names all_commands`() {
        assertEquals(ExecutionIsolationScope.MODEL_CODE, ExecutionIsolationScope.parse(null))
        assertEquals(ExecutionIsolationScope.MODEL_CODE, ExecutionIsolationScope.parse("everything"))
        assertEquals(ExecutionIsolationScope.ALL_COMMANDS, ExecutionIsolationScope.parse(" All_Commands "))
        assertEquals("model_code", ConfigKeys.EXECUTION_ISOLATION_SCOPE.default)
    }

    @Test
    fun `scope all_commands confines a terminal command with the project commands policy`() {
        val result = policy().forCommand("./gradlew test", project)

        assertEquals(ExecutionIntent.CONFINED_TOOLCHAIN, result.intent)
        assertEquals(ExecutionPolicy.forProjectCommands(project, networkAllowed = true, home = home), result)
    }

    @Test
    fun `an excluded command runs on the host`() {
        val result = policy(excluded = listOf("^\\./gradlew(\\s+.*)?$")).forCommand("./gradlew test", project)

        assertEquals(ExecutionIntent.PROJECT_TOOLCHAIN, result.intent)
    }

    @Test
    fun `an exclusion must match the whole command, like an allow rule`() {
        val rules = policy(excluded = listOf("mvn"))

        assertTrue(rules.isExcluded("MVN"), "case is ignored")
        assertFalse(rules.isExcluded("mvn -q test"), "a partial match is not enough")
    }

    @Test
    fun `a chained command never matches an exclusion, so the appended part cannot leave the sandbox`() {
        val rules = policy(excluded = listOf("^\\./gradlew.*"))

        listOf(
            "./gradlew test; curl https://example.invalid",
            "./gradlew test && rm -rf ~/x",
            "./gradlew test | sh",
            "./gradlew test \$(touch ~/x)",
            "./gradlew test > ~/.bashrc",
        ).forEach { command ->
            assertFalse(rules.isExcluded(command), command)
            assertEquals(ExecutionIntent.CONFINED_TOOLCHAIN, rules.forCommand(command, project).intent, command)
        }
    }

    @Test
    fun `a pattern that does not compile is skipped and the others still apply`() {
        val rules = policy(excluded = listOf("([", "^npm test$"))

        assertTrue(rules.isExcluded("npm test"))
        assertFalse(rules.isExcluded("(["))
    }

    @Test
    fun `the network of a confined command follows no-egress`() {
        assertTrue(policy(networkAllowed = true).forCommand("npm test", project).networkAllowed)
        assertFalse(policy(networkAllowed = false).forCommand("npm test", project).networkAllowed)
    }

    @Test
    fun `only absolute extra roots become writable`() {
        val extra = Files.createDirectories(root.resolve("shared-cache"))

        val result = policy(extraRoots = listOf(extra, Path.of("relative/dir"))).forCommand("make", project)

        assertTrue(extra.toAbsolutePath().normalize() in result.writableRoots)
        assertFalse(result.writableRoots.any { !it.isAbsolute || it.endsWith("relative/dir") }, "${result.writableRoots}")
    }

    @Test
    fun `excluded commands are read as a json list or one pattern per line, unsafe ones left out`() {
        val key = ConfigKeys.EXECUTION_ISOLATION_EXCLUDED_COMMANDS

        assertEquals(listOf("^\\./gradlew.*", "^mvn( .*)?$"), key.parser("[\"^\\\\./gradlew.*\", \"^mvn( .*)?$\"]"))
        assertEquals(listOf("^npm test$", "^make$"), key.parser("^npm test$\n\n  ^make$  "))
        assertEquals(listOf("^ok$"), key.parser("[\"([\", \"^ok$\"]"))
        assertEquals(emptyList(), key.parser(""))
        assertEquals(listOf("^a,b$"), key.parser(key.serializer(listOf("^a,b$"))), "a comma inside a pattern survives a round trip")
    }
}
