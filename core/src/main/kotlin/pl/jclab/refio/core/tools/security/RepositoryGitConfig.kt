package pl.jclab.refio.core.tools.security

import java.nio.file.Files
import java.nio.file.Path

/**
 * Whether the git repository of a project folder has settings that make read-only git commands
 * run a program: `git status` runs `core.fsmonitor` and the clean filters, `git diff` runs
 * `diff.external` and text conversion drivers, `git log --show-signature` runs `gpg.program`.
 * The model can write `.git/config` with the file tools, so a built-in ALLOW rule for `git status`
 * must not run such a repository's commands without asking.
 *
 * Only the repository's own files are read (`.git/config`, `config.worktree`, the common folder of
 * a worktree); the user's global git config is theirs and outside the project. Anything that cannot
 * be read counts as running a program.
 */
object RepositoryGitConfig {

    /** Setting names (the part after the last dot) whose value is a program, a pager or a path to more settings. */
    private val PROGRAM_KEYS = setOf(
        "fsmonitor", "sshcommand", "pager", "editor", "hookspath", "askpass", "gitproxy", "worktree",
        "command", "textconv", "external", "clean", "smudge", "process", "helper", "program", "driver",
        "path", "uploadpack", "receivepack", "packobjectshook", "browser", "cmd",
    )

    /** Sections whose every setting names a program, or that pull in other files. */
    private val PROGRAM_SECTIONS = setOf("pager", "include", "includeif")

    private val SECTION = Regex("""^\s*\[\s*([A-Za-z0-9.-]+)""")
    private val KEY = Regex("""^\s*([A-Za-z][A-Za-z0-9-]*)\s*(=|$)""")

    /**
     * True when [command] is a git command and the repository of [projectRoot] names a program in
     * its own settings; such a command is not run by an ALLOW rule or an approved prefix.
     */
    fun gitCommandRunsRepositoryPrograms(command: String, projectRoot: Path?): Boolean {
        if (projectRoot == null) return false
        val program = command.trim().substringBefore(' ').substringAfterLast('/').substringAfterLast('\\').lowercase()
        if (program != "git" && program != "git.exe") return false
        return runsPrograms(projectRoot)
    }

    fun runsPrograms(projectRoot: Path): Boolean = try {
        val dotGit = projectRoot.resolve(".git")
        when {
            Files.isDirectory(dotGit) -> configsOf(dotGit).any { namesProgram(it) }
            Files.exists(dotGit) -> {
                val gitDir = Files.readAllLines(dotGit).firstOrNull { it.startsWith("gitdir:") }
                    ?.substringAfter("gitdir:")?.trim()?.let { projectRoot.resolve(it).normalize() }
                if (gitDir == null || !Files.isDirectory(gitDir)) true
                else {
                    val common = gitDir.resolve("commondir").takeIf { Files.exists(it) }
                        ?.let { gitDir.resolve(Files.readString(it).trim()).normalize() }
                    (configsOf(gitDir) + common?.let { configsOf(it) }.orEmpty()).any { namesProgram(it) }
                }
            }
            // No repository in the project: git uses the one above it, which the model cannot write.
            else -> false
        }
    } catch (e: Exception) {
        true
    }

    private fun configsOf(gitDir: Path): List<Path> =
        listOf(gitDir.resolve("config"), gitDir.resolve("config.worktree")).filter { Files.exists(it) }

    private fun namesProgram(config: Path): Boolean = Files.readAllLines(config).any { raw ->
        var line = raw
        SECTION.find(line)?.let { header ->
            if (header.groupValues[1].substringBefore('.').lowercase() in PROGRAM_SECTIONS) return@any true
            // A setting may follow the header on the same line: `[core] fsmonitor = ./x`.
            line = line.substringAfter(']', "")
        }
        KEY.find(line)?.groupValues?.get(1)?.lowercase() in PROGRAM_KEYS
    }
}
