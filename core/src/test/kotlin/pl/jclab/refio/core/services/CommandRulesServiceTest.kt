package pl.jclab.refio.core.services

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.config.HierarchicalConfigLoader
import pl.jclab.refio.core.db.ApprovalStatus
import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.repositories.ConfigRepository
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.tools.security.CommandRule
import pl.jclab.refio.core.tools.security.CommandRuleDefaults
import pl.jclab.refio.core.tools.security.RuleAction
import pl.jclab.refio.core.tools.security.UserCommandBlockRules
import pl.jclab.refio.testutil.TestDatabase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandRulesServiceTest {

    private lateinit var db: TestDatabase.SharedInMemoryDb
    private lateinit var projectRoot: Path
    private lateinit var isolatedUserHome: String
    private var originalUserHome: String? = null

    private val taskRepository = TaskRepository()
    private val subtaskRepository = SubtaskRepository()

    /** A fixed "now": 2026-12-15T00:00:00Z. */
    private val now = 1_797_292_800_000L
    private val day = 24L * 60 * 60 * 1000

    @BeforeEach
    fun setup() {
        originalUserHome = System.getProperty("user.home")
        isolatedUserHome = Files.createTempDirectory("refio-command-rules-home").toString()
        System.setProperty("user.home", isolatedUserHome)
        HierarchicalConfigLoader.clearInstances()
        db = TestDatabase.createSharedInMemory()
        projectRoot = Files.createTempDirectory("refio-command-rules-project")
    }

    @AfterEach
    fun teardown() {
        db.keepAlive.close()
        originalUserHome?.let { System.setProperty("user.home", it) }
        HierarchicalConfigLoader.clearInstances()
        projectRoot.toFile().deleteRecursively()
        Path.of(isolatedUserHome).toFile().deleteRecursively()
    }

    private fun configService(projectId: String, root: Path? = null) =
        ConfigService(configRepository = ConfigRepository(), defaultProjectId = projectId, projectRoot = root)

    private fun service(projectId: String, root: Path? = null) = CommandRulesService(
        configService = configService(projectId, root),
        projectId = projectId,
        suggester = CommandRuleSuggester(subtaskRepository) { now },
    )

    private fun approveCommands(projectId: String, command: String, times: Int, status: ApprovalStatus, at: Long = now - day) {
        val task = taskRepository.create(name = "t", mode = TaskMode.AGENT, projectId = projectId, projectPath = "/work/$projectId")
        repeat(times) {
            val step = subtaskRepository.createNext(
                taskId = task.id,
                kind = SubtaskKind.RUN_TERMINAL_COMMAND,
                description = "run_terminal_command: $command",
                paramsJson = """{"command":"$command"}""",
            )
            subtaskRepository.recordApproval(step.id, status, at)
        }
    }

    // ---- Approved prefixes ----

    @Test
    fun `prefixes approved in one project do not apply in another`() {
        assertTrue(service("project-a").addApprovedPrefix(listOf("./gradlew", "test")))

        assertNotNull(service("project-a").approvingPrefix("./gradlew test"))
        assertNull(service("project-b").approvingPrefix("./gradlew test"))
        assertEquals(emptyList(), service("project-b").approvedPrefixes())
    }

    @Test
    fun `a banned prefix is refused and nothing is saved`() {
        val rules = service("project-a")
        assertFalse(rules.addApprovedPrefix(listOf("bash")))
        assertFalse(rules.addApprovedPrefix(listOf("git")))
        assertEquals(emptyList(), service("project-a").approvedPrefixes())
    }

    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS, disabledReason = "a chained line always asks there")
    @Test
    fun `a saved prefix covers a line whose other commands are on the list of allowed ones`() {
        val rules = service("project-a", projectRoot)
        rules.addApprovedPrefix(listOf("./gradlew", "test"))

        assertNotNull(rules.approvingPrefix("./gradlew test 2>&1 | tail -20", projectRoot, emptyList()))
        assertNull(rules.approvingPrefix("./gradlew test && cargo build", projectRoot, emptyList()))
        assertNotNull(rules.approvingPrefix("./gradlew test && cargo build", projectRoot, listOf(listOf("cargo", "build"))))
        assertEquals(listOf("cargo", "build"), rules.derivePrefix("./gradlew test && cargo build | tail", projectRoot, emptyList()))
    }

    @Test
    fun `a removed prefix asks again`() {
        val rules = service("project-a")
        rules.addApprovedPrefix(listOf("./gradlew", "test"))
        assertTrue(rules.removeApprovedPrefix(listOf("./gradlew", "test")))
        assertNull(service("project-a").approvingPrefix("./gradlew test"))
        assertFalse(rules.removeApprovedPrefix(listOf("./gradlew", "test")))
    }

    @Test
    fun `the project config file cannot add an approved prefix`() {
        val dir = projectRoot.resolve(".refio")
        Files.createDirectories(dir)
        Files.writeString(
            dir.resolve("config.yaml"),
            "tools:\n  approvedCommandPrefixes:\n    project-a:\n      - [\"bash\"]\n      - [\"./gradlew\", \"test\"]\n" +
                "  approved_command_prefixes: '{\"project-a\": [[\"./gradlew\", \"test\"]]}'\n"
        )
        val config = configService("project-a", projectRoot)
        config.materializeProjectConfig(force = true)

        val rules = CommandRulesService(config, "project-a")
        assertEquals(emptyList(), rules.approvedPrefixes())
        assertNull(rules.approvingPrefix("./gradlew test"))
    }

    // ---- User BLOCK rules ----

    @Test
    fun `a user block rule refuses a command the built-in rules let through`() {
        val rules = service("project-a")
        rules.setUserBlockRules(listOf(UserCommandBlockRules.rule("^cargo\\s+publish", "no publishing")))

        val matcher = CommandRuleDefaults.createDefaultMatcher { service("project-a").userBlockRules() }
        assertEquals(RuleAction.BLOCK, matcher.match("cargo publish").action)
        assertEquals(RuleAction.BLOCK, matcher.match("cargo build && cargo publish").action)
        assertFalse(rules.addApprovedPrefix(listOf("cargo", "publish")))
    }

    @Test
    fun `only block rules can be saved as the user's own rules`() {
        val allow = CommandRule("^cargo", RuleAction.ALLOW, "x")
        val refused = runCatching { service("project-a").setUserBlockRules(listOf(allow)) }
        assertTrue(refused.isFailure)
        assertEquals(emptyList(), service("project-a").userBlockRules())
    }

    @Test
    fun `a pattern that is not a valid or safe regular expression is named as a problem`() {
        assertNotNull(UserCommandBlockRules.problemWith("([a-z"))
        assertNotNull(UserCommandBlockRules.problemWith("(a+)+"))
        assertNotNull(UserCommandBlockRules.problemWith(" "))
        assertNull(UserCommandBlockRules.problemWith("^terraform\\s+destroy"))
    }

    // ---- Proposals from history ----

    @Test
    fun `a command approved three times by a person is proposed once with its count`() {
        approveCommands("project-a", "./gradlew test --info", 2, ApprovalStatus.APPROVED)
        approveCommands("project-a", "./gradlew test", 1, ApprovalStatus.APPROVED)
        approveCommands("project-a", "cargo build", 2, ApprovalStatus.APPROVED)

        val proposals = service("project-a").suggestPrefixes()

        assertEquals(1, proposals.size)
        assertEquals(listOf("./gradlew", "test"), proposals[0].prefix)
        assertEquals(3, proposals[0].count)
        assertEquals(setOf("./gradlew test --info", "./gradlew test"), proposals[0].examples.toSet())
    }

    @Test
    fun `commands passed by session trust or auto-approve are not counted`() {
        approveCommands("project-a", "./gradlew test", 2, ApprovalStatus.APPROVED)
        approveCommands("project-a", "./gradlew test", 5, ApprovalStatus.AUTO_APPROVED)

        assertEquals(emptyList(), service("project-a").suggestPrefixes())
    }

    @Test
    fun `approvals in another project or older than ninety days are not counted`() {
        approveCommands("project-b", "./gradlew test", 3, ApprovalStatus.APPROVED)
        approveCommands("project-a", "./gradlew test", 2, ApprovalStatus.APPROVED)
        approveCommands("project-a", "./gradlew test", 1, ApprovalStatus.APPROVED, at = now - 91 * day)

        assertEquals(emptyList(), service("project-a").suggestPrefixes())
        assertEquals(1, service("project-b").suggestPrefixes().size)
    }

    @Test
    fun `a proposal never contains a secret from the command line`() {
        approveCommands("project-a", "deploytool release --token=abc123secretvalue", 3, ApprovalStatus.APPROVED)
        approveCommands("project-a", "mytool sk-abcdefghijklmnopqrstuvwxyz", 3, ApprovalStatus.APPROVED)

        val proposals = service("project-a").suggestPrefixes()

        assertEquals(listOf(listOf("deploytool", "release")), proposals.map { it.prefix })
        assertTrue(proposals.flatMap { it.examples }.none { it.contains("abc123secretvalue") })
    }

    @Test
    fun `already approved prefixes are not proposed again`() {
        approveCommands("project-a", "./gradlew test", 3, ApprovalStatus.APPROVED)
        val rules = service("project-a")
        rules.addApprovedPrefix(listOf("./gradlew", "test"))

        assertEquals(emptyList(), rules.suggestPrefixes())
    }

    @Test
    fun `nothing is written until the user picks a proposal`() {
        approveCommands("project-a", "./gradlew test", 3, ApprovalStatus.APPROVED)
        val rules = service("project-a")

        assertEquals(1, rules.suggestPrefixes().size)
        assertEquals(emptyList(), service("project-a").approvedPrefixes())
    }
}
