package pl.jclab.refio.core.tools.security

import java.nio.file.Files
import java.nio.file.Path

/**
 * Whether the git repository of a project folder has settings that make read-only git commands
 * run a program: `git status` runs `core.fsmonitor` and the clean filters, `git diff` runs
 * `diff.external` and text conversion drivers, `git log --show-signature` runs `gpg.program`.
 * A script or an approved command can change `.git/config`, so a built-in ALLOW rule for `git status`
 * must not run such a repository's commands without asking.
 *
 * Git has many settings that run a program and gains new ones, so only settings known to be inert
 * pass ([INERT]); any other setting, an include, or a line this parser does not understand counts
 * as naming a program. Only the repository's own files are read (`.git/config`, `config.worktree`,
 * the common folder of a worktree, the project folder itself when it is a bare repository, and every
 * submodule repository); the
 * user's global git config is theirs and outside the project. Anything that cannot be read counts
 * as naming a program.
 */
object RepositoryGitConfig {

    /**
     * Inert settings: `section` to the setting names allowed in it, `*` for any name. A section
     * with a subsection (`remote "origin"`) is looked up as `section.*`.
     */
    private val INERT: Map<String, Set<String>> = mapOf(
        "core" to setOf(
            "repositoryformatversion", "filemode", "bare", "logallrefupdates", "ignorecase", "precomposeunicode",
            "symlinks", "autocrlf", "eol", "safecrlf", "longpaths", "checkstat", "trustctime", "quotepath",
            "commentchar", "abbrev", "compression", "untrackedcache", "splitindex", "multipackindex",
            "commitgraph", "preloadindex", "fscache", "sparsecheckout", "sparsecheckoutcone", "whitespace",
        ),
        "remote.*" to setOf("url", "pushurl", "fetch", "push", "prune", "prunetags", "tagopt", "mirror", "skipdefaultupdate", "promisor", "partialclonefilter"),
        "branch.*" to setOf("*"),
        "submodule.*" to setOf("url", "active", "branch", "shallow", "fetchrecursesubmodules", "ignore"),
        "user" to setOf("*"),
        "color" to setOf("*"),
        "color.*" to setOf("*"),
        "advice" to setOf("*"),
        "i18n" to setOf("commitencoding", "logoutputencoding"),
        "init" to setOf("defaultbranch"),
        "pull" to setOf("rebase", "ff"),
        "push" to setOf("default", "autosetupremote", "followtags", "recursesubmodules", "gpgsign", "usebitmaps", "negotiate"),
        "fetch" to setOf("prune", "prunetags", "recursesubmodules", "parallel", "writecommitgraph", "fsckobjects", "negotiationalgorithm", "output", "showforcedupdates", "unpacklimit", "all"),
        "merge" to setOf("conflictstyle", "ff", "log", "renamelimit", "renames", "directoryrenames", "stat", "autostash", "verbosity", "defaulttoupstream", "branchdesc"),
        "rebase" to setOf("autosquash", "autostash", "stat", "updaterefs", "missingcommitscheck", "abbreviatecommands", "forkpoint", "backend"),
        "status" to setOf("showuntrackedfiles", "submodulesummary", "branch", "short", "relativepaths", "aheadbehind", "renames", "renamelimit", "showstash", "displaycommentprefix"),
        "log" to setOf("abbrevcommit", "date", "decorate", "follow", "graphcolors", "showroot", "mailmap", "excludedecoration", "initialdecorationset"),
        "commit" to setOf("cleanup", "gpgsign", "status", "verbose"),
        "rerere" to setOf("enabled", "autoupdate"),
        "feature" to setOf("manyfiles", "experimental"),
        "extensions" to setOf("worktreeconfig", "objectformat", "refstorage", "partialclone", "preciousobjects", "noop"),
        "index" to setOf("version", "threads", "sparse", "skiphash", "recordendofindexentries", "recordoffsettable"),
        "gc" to setOf(
            "auto", "autopacklimit", "autodetach", "pruneexpire", "worktreepruneexpire", "reflogexpire", "reflogexpireunreachable",
            "aggressivedepth", "aggressivewindow", "cruftpacks", "writecommitgraph", "packrefs", "bigpackthreshold", "logexpiry",
            "rerereresolved", "rerereunresolved",
        ),
        "maintenance" to setOf("auto", "strategy"),
        "lfs" to setOf("url", "pushurl", "repositoryformatversion", "locksverify", "fetchinclude", "fetchexclude", "fetchrecentalways", "setlockablereadonly", "allowincompletepush", "concurrenttransfers"),
        "diff" to setOf("renames", "algorithm", "colormoved", "colormovedws", "mnemonicprefix", "noprefix", "indentheuristic", "statgraphwidth", "context", "interhunkcontext", "submodule", "ignoresubmodules", "wserrorhighlight", "suppressblankempty", "relative", "orderfile", "dirstat", "renamelimit"),
    )

    private val SECTION = Regex("""^\s*\[\s*([A-Za-z0-9.-]+)(\s+"(?:[^"\\]|\\.)*")?\s*]""")
    private val KEY = Regex("""^\s*([A-Za-z][A-Za-z0-9-]*)\s*(=.*)?$""")

    /**
     * True when git runs anywhere in [command] (any chained segment, substitution or wrapper
     * payload) and could run a program the project controls. Only a plain `git <subcommand> ...`
     * is judged by the repository of [projectRoot] (its settings and hooks), and only in a line
     * made of such commands alone; anything else counts as able to run one, because this check
     * cannot see what git would use: another command in the line (`ls && git status`), a redirect,
     * a second git command (`git config ... && git status`), a variable set
     * anywhere in the line (`HOME=`, `GIT_DIR=`, `export`, `$env:`), git behind a wrapper or after
     * another word (`env -C dir git`, `command git`), a global option before the subcommand
     * (`-c`, `-C`, `--git-dir`), or a change of folder (`cd`) anywhere in the line. Such a command
     * is not run by an ALLOW rule, an approved prefix or the headless approval pattern.
     */
    fun gitCommandRunsRepositoryPrograms(command: String, projectRoot: Path?): Boolean {
        if (projectRoot == null) return false
        // The raw line split at every operator and quote, so nothing the unit split normalizes
        // away (leading assignments, grouping) or keeps whole (an operator inside quotes) hides.
        val rawWords = command.split(RAW_SEPARATORS).filter { it.isNotEmpty() }
        if (rawWords.none { isGit(it) }) return false
        if (rawWords.any { setsVariable(it) || changesFolder(it) }) return true
        // A redirect can write into `.git` (settings, hooks) before a later git command reads it.
        if (command.contains('>') || command.contains('<')) return true
        val allUnits = ShellCommandAnalyzer.commandUnits(command)
        // The split stops at a fixed number of units; what lies past it was never looked at.
        if (allUnits.size >= MAX_SPLIT_UNITS) return true
        // The first unit is the raw line itself; once the line was split its pieces stand for it.
        val units = (if (allUnits.size > 1 && ShellCommandAnalyzer.hasCommandChainingOperators(command)) allUnits.drop(1) else allUnits)
            .map { unitWords(it) }
            .filter { it.isNotEmpty() }
        // Every command of the line has to be a plain git command: any other one (`ls`, a
        // PowerShell `Set-Item env:...`, a .NET call) may change what git reads, and the ways to
        // do that cannot all be listed.
        if (units.isEmpty() || units.any { words -> !isGit(words.first()) || !plainGit(words) }) return true
        if (units.any { words -> words.drop(1).any { isGit(it) } }) return true
        // The repository is read once, before the line runs: an earlier git command of the same
        // line could change what a later one runs, even one that reads (`git diff --output=`).
        if (units.size > 1) return true
        // An operator this split saw inside quotes, next to an escaped quote: cmd.exe and
        // PowerShell do not escape with a backslash, so for them the quote may end there.
        if (units.any { ShellCommandAnalyzer.hasCommandChainingOperators(it.joinToString(" ")) } &&
            (command.contains("\\\"") || command.contains("\\'"))) return true
        return runsPrograms(projectRoot)
    }

    /**
     * [gitCommandRunsRepositoryPrograms] for a line whose every command a standing approval already
     * covers. There git may stand next to programs that only read and print (`git diff | head`), and
     * after git commands that only read: none of them can change what the last one runs. Any other
     * neighbour, a `cd` among them, still counts as one that could.
     */
    fun chainRunsRepositoryPrograms(command: String, projectRoot: Path?): Boolean {
        if (!gitCommandRunsRepositoryPrograms(command, projectRoot)) return false
        val parts = CommandLineParts.split(command) ?: return true
        val others = parts.filterNot { it.split(' ', '\t').first() in ONLY_PRINTS }
        return others.dropLast(1).any { !READ_ONLY_GIT.containsMatchIn(it) || it.filter { c -> c !in "'\"\\" }.contains("--output") } ||
            others.any { CommandPrefixPolicy.programOf(it) != "git" || gitCommandRunsRepositoryPrograms(it, projectRoot) }
    }

    private fun unitWords(unit: String): List<String> =
        unit.trim().split(Regex("\\s+")).map { it.trim('"', '\'', '(', ')', '{', '}') }.filter { it.isNotEmpty() }

    private fun isGit(word: String): Boolean = CommandPrefixPolicy.programOf(word) == "git"

    private fun setsVariable(word: String): Boolean =
        VARIABLE_ASSIGNMENT.containsMatchIn(word) || word.contains("\$env:", ignoreCase = true) ||
            word.lowercase() in SETS_VARIABLES

    private fun changesFolder(word: String): Boolean =
        CommandPrefixPolicy.programOf(word) in CHANGES_FOLDER

    /** `git` followed straight by its subcommand, with at most an option that only turns paging or locks off. */
    private fun plainGit(words: List<String>): Boolean =
        words.drop(1).takeWhile { it.startsWith("-") }.all { it in HARMLESS_GLOBAL_OPTIONS }

    private const val MAX_SPLIT_UNITS = 64
    private val ONLY_PRINTS = CommandPrefixPolicy.BARE_PROGRAMS + setOf("true", "false", "printf")
    private val READ_ONLY_GIT = Regex("^git\\s+(status|log|diff|show|rev-parse|ls-files|blame)(\\s|$)")
    private val RAW_SEPARATORS = Regex("[\\s;&|`()<>{}\"']+")
    private val VARIABLE_ASSIGNMENT = Regex("^[A-Za-z_][A-Za-z0-9_]*=")
    private val SETS_VARIABLES = setOf("export", "set", "setx", "declare", "typeset", "local", "readonly", "source", ".", "set-item", "set-variable", "env")
    private val HARMLESS_GLOBAL_OPTIONS = setOf("--no-pager", "-P", "--no-optional-locks")
    private val CHANGES_FOLDER = setOf("cd", "pushd", "popd", "chdir", "set-location", "sl", "push-location")

    fun runsPrograms(projectRoot: Path): Boolean = try {
        val root = projectRoot.normalize()
        // The project folder itself laid out as a bare repository: git uses it as one.
        if (!Files.exists(root.resolve(".git")) && looksLikeGitDir(root)) gitDirRunsPrograms(root)
        else workTreeRunsPrograms(root, root, depth = 0)
    } catch (e: Exception) {
        true
    }

    /**
     * The repository of [workTree] and, because `git status` and other commands recurse into
     * submodules, every submodule `.gitmodules` lists, each with its own settings and hooks.
     */
    private fun workTreeRunsPrograms(root: Path, workTree: Path, depth: Int): Boolean {
        if (depth > MAX_SUBMODULE_DEPTH) return true
        val dotGit = workTree.resolve(".git")
        val gitDirs = when {
            Files.isDirectory(dotGit) -> listOf(dotGit)
            Files.exists(dotGit) -> {
                val gitDir = Files.readAllLines(dotGit).firstOrNull { it.startsWith("gitdir:") }
                    ?.substringAfter("gitdir:")?.trim()?.let { workTree.resolve(it).normalize() }
                if (gitDir == null || !Files.isDirectory(gitDir)) return true
                val common = gitDir.resolve("commondir").takeIf { Files.exists(it) }
                    ?.let { gitDir.resolve(Files.readString(it).trim()).normalize() }
                listOfNotNull(gitDir, common)
            }
            // No repository here: at the project root git uses the one above it, which the model
            // cannot write; a submodule that is not checked out runs nothing.
            else -> return false
        }
        if (gitDirs.any { gitDirRunsPrograms(it) }) return true
        // Git goes into the submodules its index records; `.gitmodules` is only a hint the model can edit.
        val submodules = ((submodulePaths(workTree) ?: return true) + (gitlinkPaths(gitDirs.first()) ?: return true)).distinct()
        return submodules.any { path ->
            val sub = workTree.resolve(path).normalize()
            !sub.startsWith(root) || workTreeRunsPrograms(root, sub, depth + 1)
        }
    }

    /** Hooks and settings of [gitDir] and of every submodule repository kept under its `modules/`. */
    private fun gitDirRunsPrograms(gitDir: Path): Boolean {
        if (hasHooks(gitDir) || configsOf(gitDir).any { namesProgram(it) }) return true
        val modules = gitDir.resolve("modules")
        if (!Files.isDirectory(modules)) return false
        return Files.walk(modules, MAX_MODULES_WALK_DEPTH).use { dirs ->
            dirs.anyMatch { Files.isDirectory(it) && looksLikeGitDir(it) && (hasHooks(it) || configsOf(it).any { c -> namesProgram(c) }) }
        }
    }

    /** The `path` of every submodule in [workTree]'s `.gitmodules`; null when it cannot be read plainly. */
    private fun submodulePaths(workTree: Path): List<String>? {
        val file = workTree.resolve(".gitmodules")
        if (!Files.exists(file)) return emptyList()
        val lines = linesAsGitReadsThem(file) ?: return null
        if (lines.any { it.trimEnd().endsWith("\\") || it.trimStart().startsWith("[include", ignoreCase = true) }) return null
        return lines.mapNotNull { SUBMODULE_PATH.find(it)?.groupValues?.get(1)?.trim()?.trim('"') }.filter { it.isNotEmpty() }
    }

    /**
     * The paths of submodules (entries of mode 160000) in the index of [gitDir]; null when the
     * index is not one this reader understands. Index format: "DIRC", version 2 to 4, entry count,
     * then per entry 62 bytes of stat data, mode, object id and flags, then the path (NUL padded to
     * 8 bytes in versions 2 and 3, prefix compressed in version 4).
     */
    private fun gitlinkPaths(gitDir: Path): List<String>? {
        val file = gitDir.resolve("index")
        if (!Files.exists(file)) return emptyList()
        val bytes = Files.readAllBytes(file)
        val buf = java.nio.ByteBuffer.wrap(bytes)
        if (bytes.size < 12 || String(bytes, 0, 4, Charsets.ISO_8859_1) != "DIRC") return null
        val version = buf.getInt(4)
        val count = buf.getInt(8)
        if (version !in 2..4 || count < 0) return null
        val links = mutableListOf<String>()
        var pos = 12
        var previous = ByteArray(0)
        repeat(count) {
            val start = pos
            val mode = buf.getInt(start + 24)
            val flags = buf.getShort(start + 60).toInt() and 0xFFFF
            var p = start + 62
            if (flags and 0x4000 != 0) {
                if (version < 3) return null
                p += 2
            }
            val path: ByteArray
            if (version == 4) {
                var b = bytes[p++].toInt() and 0xFF
                var strip = (b and 0x7F).toLong()
                while (b and 0x80 != 0) {
                    b = bytes[p++].toInt() and 0xFF
                    strip = ((strip + 1) shl 7) or (b and 0x7F).toLong()
                }
                if (strip > previous.size) return null
                val end = nulFrom(bytes, p) ?: return null
                path = previous.copyOf(previous.size - strip.toInt()) + bytes.copyOfRange(p, end)
                pos = end + 1
            } else {
                val end = nulFrom(bytes, p) ?: return null
                path = bytes.copyOfRange(p, end)
                pos = start + ((end - start + 8) and 7.inv())
            }
            previous = path
            if ((mode ushr 12) == 0b1110) links += String(path, Charsets.UTF_8)
        }
        return links
    }

    /**
     * Lines split only on `\n`, as git splits them, with one `\r` before it dropped; null when a
     * `\r` is left inside a line, where this reader and git could see different lines.
     */
    private fun linesAsGitReadsThem(file: Path): List<String>? {
        val lines = String(Files.readAllBytes(file), Charsets.UTF_8).split('\n').map { it.removeSuffix("\r") }
        return if (lines.any { '\r' in it }) null else lines
    }

    private fun nulFrom(bytes: ByteArray, from: Int): Int? =
        (from until bytes.size).firstOrNull { bytes[it] == 0.toByte() }

    private const val MAX_SUBMODULE_DEPTH = 8
    private const val MAX_MODULES_WALK_DEPTH = 16
    private val SUBMODULE_PATH = Regex("""^\s*path\s*=\s*(.+?)\s*$""", RegexOption.IGNORE_CASE)

    /**
     * A hook other than git's own `*.sample` files: some run on read-only-looking commands too
     * (`reference-transaction` on every ref update of `git fetch`), and the model can write them.
     */
    private fun hasHooks(gitDir: Path): Boolean {
        val hooks = gitDir.resolve("hooks")
        if (!Files.isDirectory(hooks)) return false
        return Files.list(hooks).use { entries -> entries.anyMatch { !it.fileName.toString().endsWith(".sample") } }
    }

    private fun looksLikeGitDir(dir: Path): Boolean =
        Files.exists(dir.resolve("HEAD")) && Files.exists(dir.resolve("objects")) && Files.exists(dir.resolve("refs"))

    private fun configsOf(gitDir: Path): List<Path> =
        listOf(gitDir.resolve("config"), gitDir.resolve("config.worktree")).filter { Files.exists(it) }

    private fun namesProgram(config: Path): Boolean {
        var section: String? = null
        val lines = linesAsGitReadsThem(config) ?: return true
        for ((index, raw) in lines.withIndex()) {
            // Git accepts a byte order mark at the start of the file.
            var line = (if (index == 0) raw.removePrefix("\uFEFF") else raw).trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            // A value continued on the next line could hide a setting there.
            if (line.endsWith("\\")) return true
            if (line.startsWith("[")) {
                val header = SECTION.find(line) ?: return true
                val name = header.groupValues[1].lowercase()
                // `[section.sub]` is the old spelling of `[section "sub"]`.
                section = if (header.groupValues[2].isNotEmpty() || name.contains('.')) name.substringBefore('.') + ".*" else name
                line = line.substring(header.range.last + 1).trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            }
            val key = KEY.find(line)?.groupValues?.get(1)?.lowercase() ?: return true
            val allowed = section?.let { INERT[it] } ?: return true
            if ("*" !in allowed && key !in allowed) return true
        }
        return false
    }
}
