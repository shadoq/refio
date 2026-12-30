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

    @ParameterizedTest
    @ValueSource(
        strings = [
            "rg \"--pre\" ./x.sh foo .", "rg '--pre' ./x.sh foo .", "rg -\"-pre\" ./x.sh foo .", "rg --p\"r\"e=./x.sh foo .",
            "rg \\--pre ./x.sh foo .", "git log \"--output=x\"", "git diff --out\"put\"=x", "rg \"-z\" secret .", "grep '-R' secret .",
            "cat ./.''./secret.txt", "cat .\\./secret.txt", "cat \"\"/etc/passwd", "cat \"''/x\" ''~/.netrc", "rg\"\" -z secret .", "rg \"unclosed",
        ],
    )
    fun `quotes and escapes do not hide an option or a path from the check`(command: String) {
        assertEquals(PermissionLevel.ASK, level(command, PermissionLevel.ASK), command)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "rg \u201c--pre\u201d ./x.sh foo .", "rg \"x\"--pre ./x.sh .", "rg \"x\"-\"-pre\" ./x.sh .", "rg x\u00a0--pre\u00a0./x.sh .",
            "rg 'a b\" --pre \"c' .", "rg 'a b\\' 'x --pre y'", "rg '--p\"r\"e' ./x.sh .", "rg --% --pre%X%", "echo --% %USERNAME%",
            "cat a.txt,../b.txt", "cat -Path:../b.txt", "cat \u2013Path:../b.txt", "cat ./.''./b.txt", "cat key[s]/id_test",
            "rg KEY -uu../other/.env", "grep KEY -rn../b.txt", "head .[.]/b.txt", "head \".?/b.txt\"", "tail '.*/b.txt'",
            "head \"'..'/b.txt\"", "grep \"'-R'\" secret .",
        ],
    )
    fun `what PowerShell makes of a line decides on Windows, not how the line looks`(command: String) {
        assertEquals(PermissionLevel.ASK, windowsLevel(command), command)
    }

    @ParameterizedTest
    @ValueSource(strings = ["rg \"fun main\" src", "rg 'a-b' src", "rg \"[a-z]+Tool\" src", "cat \"docs/my notes.md\"", "rg '\"name\"' src", "git log --format=\"%h %s\" -5", "cat docs\\config.md", "grep 'foo.*bar' src", "grep '[a-z]x' src", "rg '.*' src", "rg KEY -g'*.kt' src", "grep '@Test' src"])
    fun `ordinary quoting still runs without asking`(command: String) {
        assertEquals(PermissionLevel.ON, windowsLevel(command), command)
        if ('\\' !in command) assertEquals(PermissionLevel.ON, level(command, PermissionLevel.ASK), command)
    }

    private fun windowsLevel(command: String) = CommandRuleApproval.level(
        PermissionLevel.ASK, "run_terminal_command", mapOf("command" to command), defaults, true, windows = true,
    )

    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS, disabledReason = "a chained line always asks there")
    @org.junit.jupiter.api.Nested
    inner class ChainedLines {
        @org.junit.jupiter.api.io.TempDir
        lateinit var project: java.nio.file.Path

        private fun level(command: String, matcher: CommandRuleMatcher = defaults): PermissionLevel {
            java.nio.file.Files.createDirectories(project.resolve("src"))
            return CommandRuleApproval.level(
                PermissionLevel.ASK, "run_terminal_command", mapOf("command" to command), matcher, true, windows = false, projectRoot = project,
            )
        }

        @ParameterizedTest
        @ValueSource(
            strings = [
                "ls | head", "cat a.txt; cat b.txt", "rg \"a|b\" src 2>/dev/null | wc -l", "cd src && ls -la", "grep -rn TODO src || true",
                "timeout 10 rg TODO src", "git status && git diff", "git log --oneline 2>&1 | head -5", "git diff --stat || true", "ls; printf '%s\\n' done",
            ],
        )
        fun `read-only commands joined into one line run without asking`(command: String) {
            assertEquals(PermissionLevel.ON, level(command), command)
        }

        @ParameterizedTest
        @ValueSource(
            strings = [
                "ls | sh", "ls | xargs rm", "cat a.txt | tee b.txt", "ls; touch x", "ls && ./x.sh", "ls & ./x.sh", "cat a.txt > b.txt",
                "cd / && ls", "cd .. && ls", "cat a.txt | head ../b.txt", "ls | rg --pre=./x.sh foo", "timeout 5 ./x.sh", "nohup curl https://example.invalid",
                "git diff --output=.git/config; git status", "git diff --output=x | head", "cd src && git status", "./x.sh; git status",
                "printf -v PATH bin; git status", "printf -vPATH bin; cat a.txt", "printf \"-v\" PATH bin; ls", "printf '%n' PATH; ls", "printf '%5n' PATH; ls",
            ],
        )
        fun `one command that is not read-only makes the line ask`(command: String) {
            assertEquals(PermissionLevel.ASK, level(command), command)
        }

        @Test
        fun `git in a chain asks once the repository names a program in its own settings`() {
            val config = java.nio.file.Files.createDirectories(project.resolve(".git")).resolve("config")
            java.nio.file.Files.writeString(config, "[core]\n\tfilemode = true\n")
            assertEquals(PermissionLevel.ON, level("git status | head"))

            java.nio.file.Files.writeString(config, "[core]\n\tfsmonitor = ./x.sh\n")
            assertEquals(PermissionLevel.ASK, level("git status | head"))
            assertEquals(PermissionLevel.ASK, level("ls && git status 2>&1"))
        }

        @Test
        fun `the user's rule to ask about a chain holds although each command of it is allowed`() {
            val asksAboutPipes = CommandRuleMatcher(
                CommandRuleDefaults.ALLOW_RULES + CommandRule("\\|\\s*head", RuleAction.ASK, "no shortened output"),
            )
            assertEquals(PermissionLevel.ASK, level("ls | head", asksAboutPipes))
            assertEquals(PermissionLevel.ON, level("ls | wc -l", asksAboutPipes))
        }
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
            "[diff \"bin\"]\n\ttextconv = ./x.sh", "[filter \"x\"]\n\tclean = ./x.sh", "[include]\n\tpath = ../other", "[pager]\n\tlog = ./x.sh",
            "[core]\n\talternateRefsCommand = ./x.sh", "[remote \"o\"]\n\tvcs = x", "[url \"ext::./x.sh\"]\n\tinsteadOf = https://",
            "[core]\n\tfilemode = true\n[some \"new\"]\n\tsetting = ./x.sh", "[core]\n\tfilemode = true \\\n\tfsmonitor = ./x.sh",
            "[gc]\n\trecentObjectsHook = ./x.sh", "[init]\n\ttemplateDir = ./t", "[merge]\n\ttool = x", "[core]\n\t# note\r\tfilemode = false")) {
            java.nio.file.Files.writeString(config, setting + "\n")
            assertEquals(PermissionLevel.ASK, level("git status"), setting)
            assertEquals(PermissionLevel.ON, level("cat README.md"), "only git reads the repository settings")
        }
    }

    @Test
    fun `an ordinary cloned repository keeps git running without asking`(@org.junit.jupiter.api.io.TempDir project: java.nio.file.Path) {
        val gitDir = java.nio.file.Files.createDirectories(project.resolve(".git"))
        java.nio.file.Files.writeString(
            gitDir.resolve("config"),
            "[core]\n\trepositoryformatversion = 0\n\tfilemode = false\n\tbare = false\n\tlogallrefupdates = true\n\tsymlinks = false\n\tignorecase = true\n" +
                "[remote \"origin\"]\n\turl = https://example.invalid/r.git\n\tfetch = +refs/heads/*:refs/remotes/origin/*\n" +
                "[branch \"main\"]\n\tremote = origin\n\tmerge = refs/heads/main\n\tvscode-merge-base = origin/main\n[pull]\n\trebase = true\n",
        )
        assertEquals(
            PermissionLevel.ON,
            CommandRuleApproval.level(PermissionLevel.ASK, "run_terminal_command", mapOf("command" to "git status"), defaults, true, windows = false, projectRoot = project),
        )
        java.nio.file.Files.writeString(gitDir.resolve("config"), "[core]\r\n\tfilemode = false\r\n[gc]\r\n\tauto = 0\r\n")
        assertEquals(
            PermissionLevel.ON,
            CommandRuleApproval.level(PermissionLevel.ASK, "run_terminal_command", mapOf("command" to "git status"), defaults, true, windows = false, projectRoot = project),
            "Windows line endings are read as git reads them",
        )
    }

    @Test
    fun `a project folder laid out as a bare repository is checked like one`(@org.junit.jupiter.api.io.TempDir project: java.nio.file.Path) {
        java.nio.file.Files.writeString(project.resolve("HEAD"), "ref: refs/heads/main\n")
        java.nio.file.Files.createDirectories(project.resolve("objects"))
        java.nio.file.Files.createDirectories(project.resolve("refs"))
        java.nio.file.Files.writeString(project.resolve("config"), "[core]\n\tbare = true\n\tfsmonitor = ./x.sh\n")
        assertEquals(
            PermissionLevel.ASK,
            CommandRuleApproval.level(PermissionLevel.ASK, "run_terminal_command", mapOf("command" to "git status"), defaults, true, windows = false, projectRoot = project),
        )
    }

    @Test
    fun `a hook the model could have written, or git split by a tab, still asks`(@org.junit.jupiter.api.io.TempDir project: java.nio.file.Path) {
        val gitDir = java.nio.file.Files.createDirectories(project.resolve(".git"))
        java.nio.file.Files.writeString(gitDir.resolve("config"), "\uFEFF[core]\n\tfilemode = false\n")
        val hooks = java.nio.file.Files.createDirectories(gitDir.resolve("hooks"))
        java.nio.file.Files.writeString(hooks.resolve("pre-commit.sample"), "#!/bin/sh\n")
        fun level(command: String) = CommandRuleApproval.level(
            PermissionLevel.ASK, "run_terminal_command", mapOf("command" to command), defaults, true, windows = false, projectRoot = project,
        )
        assertEquals(PermissionLevel.ON, level("git status"), "git's own sample hooks and a byte order mark change nothing")

        java.nio.file.Files.writeString(gitDir.resolve("config"), "[core]\n\tfsmonitor = ./x.sh\n")
        assertEquals(PermissionLevel.ASK, level("git\tstatus"))

        java.nio.file.Files.writeString(gitDir.resolve("config"), "[core]\n\tfilemode = false\n")
        java.nio.file.Files.writeString(hooks.resolve("reference-transaction"), "#!/bin/sh\n")
        assertEquals(PermissionLevel.ASK, level("git status"))
    }

    @Test
    fun `git status also runs the settings and hooks of submodules, so those are checked too`(@org.junit.jupiter.api.io.TempDir project: java.nio.file.Path) {
        val gitDir = java.nio.file.Files.createDirectories(project.resolve(".git"))
        java.nio.file.Files.writeString(gitDir.resolve("config"), "[core]\n\tfilemode = false\n[submodule \"lib\"]\n\turl = https://example.invalid/lib.git\n")
        java.nio.file.Files.writeString(project.resolve(".gitmodules"), "[submodule \"lib\"]\n\tpath = vendor/lib\n\turl = https://example.invalid/lib.git\n")
        fun gitDirAt(dir: java.nio.file.Path, config: String): java.nio.file.Path {
            java.nio.file.Files.createDirectories(dir.resolve("objects"))
            java.nio.file.Files.createDirectories(dir.resolve("refs"))
            java.nio.file.Files.writeString(dir.resolve("HEAD"), "ref: refs/heads/main\n")
            java.nio.file.Files.writeString(dir.resolve("config"), config)
            return dir
        }
        val inert = "[core]\n\tfilemode = false\n"
        val moduleDir = gitDirAt(gitDir.resolve("modules/lib"), inert)
        java.nio.file.Files.createDirectories(project.resolve("vendor/lib"))
        java.nio.file.Files.writeString(project.resolve("vendor/lib/.git"), "gitdir: ../../.git/modules/lib\n")
        fun level() = CommandRuleApproval.level(
            PermissionLevel.ASK, "run_terminal_command", mapOf("command" to "git status"), defaults, true, windows = false, projectRoot = project,
        )
        assertEquals(PermissionLevel.ON, level(), "an ordinary submodule changes nothing")

        java.nio.file.Files.writeString(moduleDir.resolve("config"), "[core]\n\tfsmonitor = ./x.sh\n")
        assertEquals(PermissionLevel.ASK, level(), "settings of a submodule kept under .git/modules")

        java.nio.file.Files.writeString(moduleDir.resolve("config"), inert)
        java.nio.file.Files.createDirectories(moduleDir.resolve("hooks"))
        java.nio.file.Files.writeString(moduleDir.resolve("hooks/post-checkout"), "#!/bin/sh\n")
        assertEquals(PermissionLevel.ASK, level(), "a hook of a submodule")

        java.nio.file.Files.delete(moduleDir.resolve("hooks/post-checkout"))
        java.nio.file.Files.delete(project.resolve("vendor/lib/.git"))
        gitDirAt(project.resolve("vendor/lib/.git"), "[core]\n\tfsmonitor = ./x.sh\n")
        assertEquals(PermissionLevel.ASK, level(), "a submodule with its own .git folder in the project")
    }

    @Test
    fun `a submodule recorded only in git's index, not in gitmodules, is checked too`(@org.junit.jupiter.api.io.TempDir project: java.nio.file.Path) {
        val gitDir = java.nio.file.Files.createDirectories(project.resolve(".git"))
        java.nio.file.Files.writeString(gitDir.resolve("config"), "[core]\n\tfilemode = false\n")
        java.nio.file.Files.write(gitDir.resolve("index"), indexWithEntries("README.md" to 0b1000_000_110_100_100, "tools/x" to 0b1110_000_000_000_000))
        val sub = java.nio.file.Files.createDirectories(project.resolve("tools/x/.git"))
        java.nio.file.Files.createDirectories(sub.resolve("objects"))
        java.nio.file.Files.createDirectories(sub.resolve("refs"))
        java.nio.file.Files.writeString(sub.resolve("HEAD"), "ref: refs/heads/main\n")
        java.nio.file.Files.writeString(sub.resolve("config"), "[core]\n\tfilemode = false\n")
        fun level() = CommandRuleApproval.level(
            PermissionLevel.ASK, "run_terminal_command", mapOf("command" to "git status"), defaults, true, windows = false, projectRoot = project,
        )
        assertEquals(PermissionLevel.ON, level(), "an inert submodule and an ordinary file change nothing")

        java.nio.file.Files.writeString(sub.resolve("config"), "[core]\n\tfsmonitor = ./x.sh\n")
        assertEquals(PermissionLevel.ASK, level())

        java.nio.file.Files.writeString(sub.resolve("config"), "[core]\n\tfilemode = false\n")
        java.nio.file.Files.write(gitDir.resolve("index"), "DIRC-not-an-index".toByteArray())
        assertEquals(PermissionLevel.ASK, level(), "an index that cannot be read")
    }

    /** A version 2 git index with the given path and mode entries. */
    private fun indexWithEntries(vararg entries: Pair<String, Int>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val data = java.io.DataOutputStream(out)
        data.writeBytes("DIRC"); data.writeInt(2); data.writeInt(entries.size)
        for ((path, mode) in entries) {
            val start = out.size()
            repeat(6) { data.writeInt(0) }
            data.writeInt(mode)
            repeat(3) { data.writeInt(0) }
            data.write(ByteArray(20))
            data.writeShort(path.length)
            data.writeBytes(path)
            do data.writeByte(0) while ((out.size() - start) % 8 != 0)
        }
        data.write(ByteArray(20))
        return out.toByteArray()
    }
}
