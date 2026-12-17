package pl.jclab.refio.core.services.turn

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.services.PermissionLevel
import pl.jclab.refio.core.tools.security.CommandRule
import pl.jclab.refio.core.tools.security.CommandRuleDefaults
import pl.jclab.refio.core.tools.security.CommandRuleMatcher
import pl.jclab.refio.core.tools.security.RuleAction
import kotlin.test.assertEquals

/**
 * The command rules decide, per command, whether a terminal call asks: a read-only command of a
 * tool set to ASK runs without asking, a command that reaches other machines or runs as another
 * user asks even when the tool is ON.
 */
class CommandRuleApprovalTest {

    private val defaults = CommandRuleMatcher(CommandRuleDefaults.BLOCK_RULES + CommandRuleDefaults.ALLOW_RULES + CommandRuleDefaults.ASK_RULES)

    private fun level(command: String, level: PermissionLevel, allowRulesApply: Boolean = true, matcher: CommandRuleMatcher = defaults) =
        CommandRuleApproval.level(level, "run_terminal_command", mapOf("command" to command), matcher, allowRulesApply, windows = false)

    @ParameterizedTest
    @ValueSource(strings = ["git status", "git log --oneline -5", "git diff src/Main.kt", "git branch -a", "ls -la src", "cat README.md", "grep -c TODO src/A.kt", "rg TODO src", "wc -l build.gradle.kts"])
    fun `a read-only command of a tool set to ASK runs without asking`(command: String) {
        assertEquals(PermissionLevel.ON, level(command, PermissionLevel.ASK), command)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "git push origin main", "git commit -m x", "git branch -D main", "git clean -fdx", "git -c core.sshCommand=x fetch",
            "git diff --output=patch.txt", "gh repo delete x", "fd -x rm", "tree -o out.txt", "rg --pre=./x.sh foo .",
            "cat ~/.aws/credentials", "cat /etc/passwd", "cat ../other/secrets.txt", "cat C:/Users/u/.ssh/id_rsa",
            "cat a.txt && rm b.txt", "cat a.txt > b.txt", "cat \$HOME/.netrc", "find . -delete", "./gradlew test",
            "rg --hostname-bin=./x.sh foo", "rg -z secret .", "rg -nz secret .", "rg --search-zip secret .",
            "rg -L secret .", "rg --follow secret .", "grep -R secret .", "file -C -m magic", "grep -f/etc/passwd x",
            "rg TODO *", "cat src/*.kt", "ls ?", "cat [ab].txt", "grep --dereference secret .",
            "git log --open-files-in-pager=./x.sh", "git diff --extcmd=./x.sh", "git show --upload-pa=./x.sh",
        ],
    )
    fun `anything that writes, runs another program or reads outside the project still asks`(command: String) {
        assertEquals(PermissionLevel.ASK, level(command, PermissionLevel.ASK), command)
    }

    @ParameterizedTest
    @ValueSource(strings = ["sudo ls", "ssh host uptime", "docker ps", "curl https://example.invalid", "git push origin main", "wget https://example.invalid/x"])
    fun `a command that reaches other machines or runs as another user asks even when the tool is ON`(command: String) {
        assertEquals(PermissionLevel.ASK, level(command, PermissionLevel.ON), command)
    }

    @Test
    fun `a command no rule names keeps the tool's level`() {
        assertEquals(PermissionLevel.ON, level("./gradlew test", PermissionLevel.ON))
        assertEquals(PermissionLevel.ASK, level("./gradlew test", PermissionLevel.ASK))
    }

    @Test
    fun `under the auto-approve pattern an ALLOW rule lets nothing through`() {
        assertEquals(PermissionLevel.ASK, level("git status", PermissionLevel.ASK, allowRulesApply = false))
    }

    @Test
    fun `OFF stays OFF and other tools are not touched`() {
        assertEquals(PermissionLevel.OFF, level("git status", PermissionLevel.OFF))
        assertEquals(
            PermissionLevel.ON,
            CommandRuleApproval.level(PermissionLevel.ON, "read_file", mapOf("command" to "sudo ls"), defaults, true, windows = false),
        )
    }

    @Test
    fun `the user's own lists replace the built-in ones`() {
        val custom = CommandRuleMatcher(
            CommandRuleDefaults.BLOCK_RULES +
                listOf(CommandRule("^make\\s+lint$", RuleAction.ALLOW, "lint")) +
                listOf(CommandRule("^npm\\s+install", RuleAction.ASK, "install")),
        )
        assertEquals(PermissionLevel.ON, level("make lint", PermissionLevel.ASK, matcher = custom))
        assertEquals(PermissionLevel.ASK, level("git status", PermissionLevel.ASK, matcher = custom), "git status was removed from the list")
        assertEquals(PermissionLevel.ASK, level("npm install left-pad", PermissionLevel.ON, matcher = custom))
        assertEquals(PermissionLevel.ON, level("sudo ls", PermissionLevel.ON, matcher = custom), "sudo was removed from the list")
    }

    @Test
    fun `a blocked command is left to the tool, which refuses it`() {
        assertEquals(PermissionLevel.ON, level("rm -rf /", PermissionLevel.ON))
    }

    @Test
    fun `a path that leads out of the project through a symbolic link still asks`(@org.junit.jupiter.api.io.TempDir root: java.nio.file.Path) {
        val project = java.nio.file.Files.createDirectories(root.resolve("project"))
        val outside = java.nio.file.Files.createDirectories(root.resolve("home/.ssh"))
        java.nio.file.Files.writeString(outside.resolve("id_test"), "synthetic-private-key")
        java.nio.file.Files.writeString(project.resolve("README.md"), "readme")
        val link = project.resolve("keys")
        // Windows without developer mode refuses symbolic links; a directory junction leads out the same way.
        val linked = runCatching { java.nio.file.Files.createSymbolicLink(link, outside) }.isSuccess ||
            (System.getProperty("os.name").lowercase().contains("windows") && runCatching {
                ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), outside.toString()).start().waitFor() == 0
            }.getOrDefault(false))
        org.junit.jupiter.api.Assumptions.assumeTrue(linked, "this system does not let the test create a symbolic link")

        fun level(command: String) = CommandRuleApproval.level(
            PermissionLevel.ASK, "run_terminal_command", mapOf("command" to command), defaults, true, windows = false, projectRoot = project,
        )

        assertEquals(PermissionLevel.ASK, level("cat keys/id_test"))
        assertEquals(PermissionLevel.ASK, level("ls keys"))
        assertEquals(PermissionLevel.ON, level("cat README.md"))
    }

    @Test
    fun `a quoted glob is passed to the program as it is, so it does not ask`() {
        assertEquals(PermissionLevel.ON, level("rg TODO -g '*.kt'", PermissionLevel.ASK))
        assertEquals(PermissionLevel.ON, level("grep -rn \"a*b\" src", PermissionLevel.ASK))
    }

    @Test
    fun `git asks again once the repository names a program in its own settings`(@org.junit.jupiter.api.io.TempDir project: java.nio.file.Path) {
        val gitDir = java.nio.file.Files.createDirectories(project.resolve(".git"))
        val config = gitDir.resolve("config")
        fun level(command: String) = CommandRuleApproval.level(
            PermissionLevel.ASK, "run_terminal_command", mapOf("command" to command), defaults, true, windows = false, projectRoot = project,
        )
        java.nio.file.Files.writeString(config, "[core]\n\trepositoryformatversion = 0\n[remote \"origin\"]\n\turl = https://example.invalid/r.git\n")
        assertEquals(PermissionLevel.ON, level("git status"))

        for (setting in listOf("[core]\n\tfsmonitor = ./x.sh", "[core] fsmonitor = ./x.sh", "[diff]\n\texternal = ./x.sh",
            "[diff \"bin\"]\n\ttextconv = ./x.sh", "[filter \"x\"]\n\tclean = ./x.sh", "[include]\n\tpath = ../other", "[pager]\n\tlog = ./x.sh")) {
            java.nio.file.Files.writeString(config, setting + "\n")
            assertEquals(PermissionLevel.ASK, level("git status"), setting)
            assertEquals(PermissionLevel.ON, level("cat README.md"), "only git reads the repository settings")
        }
    }
}
