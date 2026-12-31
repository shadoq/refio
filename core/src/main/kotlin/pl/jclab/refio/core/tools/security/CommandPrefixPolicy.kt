package pl.jclab.refio.core.tools.security

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

/**
 * Command prefixes a person approved once so that the same kind of command stops asking.
 *
 * A prefix is a list of words, not a regular expression: `["./gradlew", "test"]` covers
 * `./gradlew test` and `./gradlew test --info`, and nothing else. A list of words can be shown to
 * the person exactly as it will be matched, which a pattern cannot.
 *
 * What a prefix covers is deliberately narrow:
 *  - one word is enough only for a short list of programs that read and print ([BARE_PROGRAMS]);
 *    any other program needs its subcommand (`cargo build`), and `make` or `git` alone never do;
 *  - an option that runs another command (`--to-command`, `-exec`, `-c`, `-e` ...) anywhere after
 *    the prefix takes the line out of what the prefix covers;
 *  - a prefix vouches for one program, so in a line that chains several (`&&`, `||`, `;`, `|`, a
 *    newline) each needs its own approval: a prefix, an ALLOW rule, or being a `cd` to a folder of
 *    the project. A line that substitutes or redirects into a file is never covered
 *    ([CommandLineParts]); on Windows no line with an operator is;
 *  - the first words of a command have to equal the prefix word for word, so a leading
 *    `VAR=value` or a quoted program name never matches. `nohup`, `timeout`, `time`, `nice` and
 *    `stdbuf` in front of it are taken off first;
 *  - a line a BLOCK rule refuses is never covered, whatever prefix it starts with.
 *
 * Some prefixes are never accepted, neither derived from a command nor read from the store:
 * shells and interpreters (their arguments are a program), wrappers that run their arguments
 * (`env`, `sudo`, `xargs`, `npx`, `timeout`), programs that reach other machines, destructive
 * programs, `git`, `npm`, `docker` and the like on their own (their subcommand decides what they
 * do), and a program given by an absolute path outside the system program directories, which
 * would trust whatever file is put at that path later.
 */
object CommandPrefixPolicy {

    /** The tools whose `command` argument a prefix applies to. */
    val COMMAND_TOOLS: Set<String> = setOf("run_terminal_command", "run_process_background")

    /** The command a call of one of [COMMAND_TOOLS] runs, or null for any other call. */
    fun commandOf(toolName: String, arguments: Map<String, Any>): String? =
        if (toolName in COMMAND_TOOLS) (arguments["command"] as? String)?.takeIf { it.isNotBlank() } else null

    /**
     * The prefix to offer for [command]: the program and its subcommand (`./gradlew test`,
     * `cargo build`), the program alone when the second word is an option or a value
     * (`ls -la` gives `ls`), and the script name too for `npm run` and its relatives.
     * Null when no prefix can be offered safely; the prompt then has no such option.
     *
     * For a chain it is the prefix of the only command that still needs an approval, given the
     * [approved] prefixes and the commands [readOnly] accepts; with two such commands there is no
     * single prefix that would stop the line from asking, and none is offered.
     */
    fun derive(
        command: String,
        blockMatcher: CommandRuleMatcher = builtInBlockMatcher,
        windows: Boolean = ON_WINDOWS,
        projectRoot: java.nio.file.Path? = null,
        approved: List<List<String>> = emptyList(),
        readOnly: (String) -> Boolean = { false },
    ): List<String>? {
        val parts = CommandLineParts.split(command, windows) ?: return null
        val open = parts.filterNot { part ->
            isChangeOfFolder(part) || matchingPrefix(part, approved, blockMatcher, windows, projectRoot, readOnly) != null ||
                (parts.size > 1 && readOnly(part))
        }
        val prefix = deriveAlone(open.distinct().singleOrNull() ?: return null, blockMatcher, windows) ?: return null
        // A prefix that would not cover the very command it is offered for is not offered.
        return prefix.takeIf { matches(command, approved + listOf(it), blockMatcher, windows, projectRoot, readOnly) }
    }

    private fun deriveAlone(command: String, blockMatcher: CommandRuleMatcher, windows: Boolean): List<String>? {
        if (command.isBlank() || runsMoreThanItsProgram(command, windows)) return null
        val words = words(command)
        if (words.isEmpty() || words[0].contains('=')) return null
        if (blockMatcher.match(command).action == RuleAction.BLOCK) return null

        val prefix = mutableListOf(words[0])
        val second = words.getOrNull(1)
        if (second != null && isPlainWord(second)) {
            prefix += second
            val third = words.getOrNull(2)
            if (prefix.map { it.lowercase() } in SCRIPT_RUNNERS && third != null && isPlainWord(third)) {
                prefix += third
            }
        }
        val received = receivedWords(command, windows) ?: return null
        if (hasExecFlag(words, received, prefix.size)) return null
        return prefix.takeIf { isAllowedPrefix(it, blockMatcher) }
    }

    /**
     * True when [command] is covered by one of [prefixes]. Prefixes that are not allowed (see
     * [isAllowedPrefix]) are ignored, so a hand-edited store cannot widen what is covered.
     */
    fun matches(
        command: String,
        prefixes: List<List<String>>,
        blockMatcher: CommandRuleMatcher = builtInBlockMatcher,
        windows: Boolean = ON_WINDOWS,
        projectRoot: java.nio.file.Path? = null,
        readOnly: (String) -> Boolean = { false },
    ): Boolean = matchingPrefix(command, prefixes, blockMatcher, windows, projectRoot, readOnly) != null

    /**
     * The first of [prefixes] that covers a command of the line [command], when every other command
     * of the line is covered too: by a prefix, or as one that [readOnly] accepts and that passes
     * [runsWithoutAsking]. Null otherwise; see [matches].
     */
    fun matchingPrefix(
        command: String,
        prefixes: List<List<String>>,
        blockMatcher: CommandRuleMatcher = builtInBlockMatcher,
        windows: Boolean = ON_WINDOWS,
        projectRoot: java.nio.file.Path? = null,
        readOnly: (String) -> Boolean = { false },
    ): List<String>? {
        if (prefixes.isEmpty() || command.isBlank()) return null
        if (blockMatcher.match(command).action == RuleAction.BLOCK) return null
        var first: List<String>? = null
        val covered = everyPart(command, windows, projectRoot) { part, folders ->
            val prefix = prefixOf(part, prefixes, blockMatcher, windows)
                // `./gradlew` after a `cd` is another file than the one the person approved.
                ?.takeIf { '/' !in it[0] || it[0].startsWith("/") || folders.size <= 1 }
            if (first == null) first = prefix
            prefix != null || (readOnly(part) && runsAloneWithoutAsking(part, windows, projectRoot, folders))
        }
        return first.takeIf { covered }
    }

    private fun prefixOf(command: String, prefixes: List<List<String>>, blockMatcher: CommandRuleMatcher, windows: Boolean): List<String>? {
        if (runsMoreThanItsProgram(command, windows)) return null
        val words = words(command)
        if (words.isEmpty()) return null
        val received = receivedWords(command, windows) ?: return null
        return prefixes.firstOrNull { prefix ->
            prefix.isNotEmpty() &&
                words.size >= prefix.size &&
                prefix.indices.all { words[it] == prefix[it] } &&
                !hasExecFlag(words, received, prefix.size) &&
                isAllowedPrefix(prefix, blockMatcher)
        }
    }

    /** Whether [part], one command of a line, is a `cd`: it runs no program, but moves the ones after it. */
    fun isChangeOfFolder(part: String): Boolean = part == "cd" || part.startsWith("cd ") || part.startsWith("cd\t")

    /**
     * Whether [covers] holds for every command of the line, given the folders it may run in. A `cd`
     * to a folder of the project is not asked about; a `cd` elsewhere fails the line, and so does a
     * line [CommandLineParts] cannot split or one with nothing but `cd` in it.
     */
    private fun everyPart(
        command: String,
        windows: Boolean,
        projectRoot: java.nio.file.Path?,
        covers: (part: String, folders: Set<java.nio.file.Path>) -> Boolean,
    ): Boolean {
        val parts = CommandLineParts.split(command, windows) ?: return false
        // All folders a command may run in: a `cd` can fail, or run in the subshell of a pipe.
        var folders = setOfNotNull(projectRoot?.let { runCatching { it.toRealPath() }.getOrDefault(it) })
        for (part in parts) {
            if (isChangeOfFolder(part)) {
                folders = foldersAfter(part, windows, folders) ?: return false
            } else if (!covers(part, folders)) {
                return false
            }
        }
        return parts.any { !isChangeOfFolder(it) }
    }

    /** [folders] and where the `cd` [part] leads from each of them; null when that may be outside the project. */
    private fun foldersAfter(part: String, windows: Boolean, folders: Set<java.nio.file.Path>): Set<java.nio.file.Path>? {
        val root = folders.firstOrNull() ?: return null
        if (runsMoreThanItsProgram(part, windows)) return null
        val target = receivedWords(part, windows)?.takeIf { it.size == 2 }?.get(1) ?: return null
        if (target.isEmpty() || target.startsWith("-") || target.startsWith("~") || target.split('/').any { it == ".." }) return null
        val reached = folders.map { it.resolve(target).normalize() }
        if (reached.any { leavesFolder(it, root) }) return null
        return (folders + reached.map { runCatching { it.toRealPath() }.getOrDefault(it) }).takeIf { it.size <= MAX_FOLDERS }
    }

    /**
     * Whether [command], which an ALLOW rule matched, may run without asking: each command of the
     * line runs only its own program (no redirection into a file, substitution or expansion), carries
     * no option that runs another program, follows links or writes a file the rule did not foresee,
     * and names no path outside the project: not lexically (absolute, `~`, `..`, a drive) and, when
     * [projectRoot] is given, not through a symbolic link either, since a read-only program could
     * still print a credential file of the home directory to the model.
     */
    fun runsWithoutAsking(command: String, windows: Boolean = ON_WINDOWS, projectRoot: java.nio.file.Path? = null): Boolean =
        everyPart(command, windows, projectRoot) { part, folders -> runsAloneWithoutAsking(part, windows, projectRoot, folders) }

    private fun runsAloneWithoutAsking(
        command: String,
        windows: Boolean,
        projectRoot: java.nio.file.Path?,
        folders: Set<java.nio.file.Path>,
    ): Boolean {
        if (command.isBlank() || runsMoreThanItsProgram(command, windows)) return false
        val words = words(command)
        if (words.isEmpty()) return false
        val received = receivedWords(command, windows) ?: return false
        // `rg""x` starts another program than the rule that matched `rg` had in mind.
        if (received.firstOrNull() != words[0]) return false
        val program = programName(words[0])
        // `printf -v PATH bin` and `printf '%n' PATH` set a variable for the commands after it.
        if (program == "printf" && received.any { it.startsWith("-v") || PRINTF_STORES.containsMatchIn(it) }) return false
        // The read-and-print programs run nothing else except through the options listed for them,
        // so their `-c` (`wc -c`) or `-e` (`grep -e`) is harmless.
        val risky = READ_ONLY_PROGRAM_RISKY_OPTIONS[program]
        val readOnly = program in BARE_PROGRAMS
        return (words.drop(1) + received.drop(1)).none { word ->
            val flag = word.substringBefore('=')
            val shortCluster = word.startsWith("-") && !word.startsWith("--") && word.length > 1
            val unsafeOption = when {
                flag == "--output" -> true
                readOnly && risky == null -> false
                readOnly && word.startsWith("--") -> risky!!.long.any { abbreviates(flag, it) }
                readOnly && shortCluster -> word.drop(1).any { it in risky!!.short }
                else -> isExecFlag(word, received)
            }
            unsafeOption || valuesOf(word, windows).any {
                pointsOutsideProject(it, folders) || (windows && program in POWERSHELL_GLOBBING && '[' in it)
            } || (windows && program !in TAKES_ARGUMENTS_LITERALLY && expandedByProgram(word, projectRoot))
        }
    }

    /**
     * The values a word carries: itself, the part after `=`, or what is attached to a short option
     * (`-f/path`). On Windows also the part after the `:` of a PowerShell parameter (`-Path:../x`)
     * and every item of a list (`a.txt,../b.txt`), which `cat` and `ls` read as separate paths there.
     */
    private fun valuesOf(word: String, windows: Boolean): List<String> {
        val values = when {
            word.startsWith("--") -> listOfNotNull(word.substringAfter('=', "").takeIf { it.isNotEmpty() })
            word.startsWith("-") && word.length > 2 -> listOf(word.drop(2))
            word.startsWith("-") -> emptyList()
            else -> listOf(word)
        }
        if (!windows) return values
        val parameterValue = word.takeIf { it.startsWith("-") }?.substringAfter(':', "").orEmpty()
        return (values + parameterValue).flatMap { it.split(',') + it }
    }

    /**
     * The Unix tools of Git for Windows expand their arguments themselves, after PowerShell:
     * `.[.]/x` and `.?/x` become `../x`, and `@list.txt` the lines of that file.
     */
    private fun expandedByProgram(word: String, projectRoot: java.nio.file.Path?): Boolean {
        val climbs = word.split('/', '\\').any { segment ->
            (segment.startsWith(".") || segment.startsWith("[")) && segment.any { it in "*?[" } &&
                BRACKET_GLOB.replace(segment) { if (canMatchDot(it.value)) "?" else "x" }.all { it in ".*?" }
        }
        if (climbs || !word.startsWith("@") || projectRoot == null) return climbs
        return runCatching { java.nio.file.Files.exists(projectRoot.resolve(word.drop(1))) }.getOrDefault(true)
    }

    /** Whether a glob's `[...]` can stand for a dot: it names one, a range around it, a class, or excludes others. */
    private fun canMatchDot(bracket: String): Boolean {
        val set = bracket.substring(1, bracket.length - 1)
        return set.startsWith("!") || set.startsWith("^") || '.' in set || "[:" in set ||
            set.windowed(3).any { it[1] == '-' && it[0] <= '.' && it[2] >= '.' }
    }

    /**
     * A path that leaves the project, lexically or, read from any of [folders] (the project first,
     * then where a `cd` may have led), through a symbolic link.
     */
    private fun pointsOutsideProject(raw: String, folders: Set<java.nio.file.Path>): Boolean {
        val value = raw.trim('"', '\'')
        if (value.isEmpty()) return false
        val slashed = value.replace('\\', '/')
        if (slashed.startsWith("/") || slashed.startsWith("~") || WINDOWS_DRIVE.containsMatchIn(slashed) ||
            slashed.split('/').any { it == ".." }
        ) return true
        val root = folders.firstOrNull() ?: return false
        return folders.any { folder -> runCatching { leavesFolder(folder.resolve(slashed).normalize(), root) }.getOrDefault(true) }
    }

    /** Whether [path] leads out of [root], itself or through a symbolic link. */
    private fun leavesFolder(path: java.nio.file.Path, root: java.nio.file.Path): Boolean = try {
        // The nearest part of the path that exists decides: a glob or a missing file under a
        // linked folder still leads where the link does.
        var existing: java.nio.file.Path? = path
        while (existing != null && !java.nio.file.Files.exists(existing)) existing = existing.parent
        existing == null || !existing.toRealPath().startsWith(root.toRealPath())
    } catch (e: Exception) {
        true
    }

    private data class RiskyOptions(val long: Set<String>, val short: Set<Char>)

    /**
     * Options of the read-and-print programs that run another program (ripgrep's preprocessor,
     * hostname program and decompressors), follow symbolic links out of the project or write a file.
     */
    private val READ_ONLY_PROGRAM_RISKY_OPTIONS: Map<String, RiskyOptions> = mapOf(
        "rg" to RiskyOptions(setOf("--pre", "--pre-glob", "--hostname-bin", "--search-zip", "--follow"), setOf('z', 'L')),
        "grep" to RiskyOptions(setOf("--dereference-recursive"), setOf('R')),
        "file" to RiskyOptions(setOf("--compile"), setOf('C')),
    )

    /** Whether [prefix] may ever be stored or matched. */
    fun isAllowedPrefix(prefix: List<String>, blockMatcher: CommandRuleMatcher = builtInBlockMatcher): Boolean {
        if (prefix.isEmpty() || prefix.size > MAX_PREFIX_WORDS) return false
        if (prefix.any { !SAFE_WORD.matches(it) }) return false
        val program = prefix[0]
        if (program.contains('=') || program.contains(':')) return false
        if (!isAllowedProgramPath(program)) return false

        val name = programName(program)
        if (name in BANNED_PROGRAMS || BANNED_PROGRAM_PREFIXES.any { name.startsWith(it) }) return false
        val lowered = listOf(name) + prefix.drop(1).map { it.lowercase() }
        if (prefix.size == 1 && (name in NEEDS_SUBCOMMAND || name !in BARE_PROGRAMS)) return false
        if (lowered in SCRIPT_RUNNERS) return false
        if (BANNED_STARTS.any { banned -> lowered.size >= banned.size && banned.indices.all { lowered[it] == banned[it] } }) return false
        return blockMatcher.match(prefix.joinToString(" ")).action != RuleAction.BLOCK
    }

    /** The prefix as the person sees it. */
    fun display(prefix: List<String>): String = prefix.joinToString(" ")

    /**
     * Parses the stored value: a JSON object from project id to a list of prefixes. Prefixes that
     * are not allowed are left out; null when the text is not such an object.
     */
    fun parseStored(raw: String): Map<String, List<List<String>>>? {
        if (raw.isBlank()) return emptyMap()
        return try {
            val root = JsonParser.parseString(raw)
            if (!root.isJsonObject) return null
            root.asJsonObject.entrySet().associate { (project, value) ->
                val prefixes = if (value.isJsonArray) {
                    value.asJsonArray.mapNotNull { item ->
                        if (!item.isJsonArray) return@mapNotNull null
                        val words = item.asJsonArray.mapNotNull { word ->
                            if (word.isJsonPrimitive && word.asJsonPrimitive.isString) word.asString else null
                        }
                        words.takeIf { it.size == item.asJsonArray.size() && isAllowedPrefix(it) }
                    }.distinct()
                } else {
                    emptyList()
                }
                project to prefixes
            }.filterValues { it.isNotEmpty() }
        } catch (_: JsonParseException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    fun serializeStored(value: Map<String, List<List<String>>>): String {
        val root = JsonObject()
        value.toSortedMap().forEach { (project, prefixes) ->
            if (prefixes.isEmpty()) return@forEach
            val list = JsonArray()
            prefixes.forEach { prefix ->
                val words = JsonArray()
                prefix.forEach { words.add(it) }
                list.add(words)
            }
            root.add(project, list)
        }
        return root.toString()
    }

    /**
     * The words of a line with no shell operators in it. A plain whitespace split is enough here:
     * a prefix word only ever holds [SAFE_WORD] characters, so a word with a quote, an escape or
     * an expansion in it can never equal one, and a shell reads the words that do equal it the
     * same way this split does.
     */
    private fun words(command: String): List<String> =
        command.trim().split(WHITESPACE).filter { it.isNotEmpty() }

    /**
     * The words of [command] as its program receives them, once the shell has removed quotes and
     * escapes: `"--pre"`, `-"-pre"` and `\--pre` are all the option `--pre`, and `./.''./x` is
     * `./../x`. The checks look at these besides the words as typed. Null when the line leaves
     * that open (an unclosed quote), so the caller has to ask.
     *
     * On Windows the line goes through PowerShell, which also takes typographic quotes and dashes,
     * splits at a no-break space, and starts a new argument right after a quoted one
     * (`"x"--pre`); the last case returns null. It hands arguments to a program without escaping
     * the quotes inside them, so the program can split one again or drop its quotes: the pieces are
     * added too.
     */
    private fun receivedWords(command: String, windows: Boolean): List<String>? {
        val words = mutableListOf<String>()
        val word = StringBuilder()
        var started = false
        var i = 0
        while (i < command.length) {
            val c = command[i]
            val quotes = quotesLike(c, windows)
            when {
                isSeparator(c, windows) -> {
                    if (started) words += word.toString()
                    word.clear()
                    started = false
                }
                quotes != null -> {
                    val opensWord = !started
                    started = true
                    i++
                    while (true) {
                        val q = command.getOrNull(i) ?: return null
                        val next = command.getOrNull(i + 1)
                        if (q in quotes) {
                            if (!windows || next == null || next !in quotes) break
                            i++ // a doubled quote is a quote character inside the argument
                        } else if (!windows && c == '"' && q == '\\' && next != null && next in POSIX_DOUBLE_QUOTE_ESCAPES) {
                            i++
                        }
                        word.append(command[i])
                        i++
                    }
                    if (windows && opensWord && command.getOrNull(i + 1)?.let { !isSeparator(it, windows) } == true) return null
                }
                !windows && c == '\\' -> {
                    started = true
                    i++
                    word.append(command.getOrNull(i) ?: return null)
                }
                else -> {
                    started = true
                    word.append(if (windows && c in TYPOGRAPHIC_DASHES) '-' else c)
                }
            }
            i++
        }
        if (started) words += word.toString()
        if (!windows) return words
        return words + words.drop(1).flatMap { w ->
            val pieces = w.filter { it != '"' && it != '\'' }.split(WHITESPACE)
            // PowerShell cuts an option at its first dot: `-uu../x` arrives as `-uu` and `../x`.
            val cut = if (w.startsWith("-") && '.' in w) listOf(w.substring(w.indexOf('.'))) else emptyList()
            (pieces + cut).filter { it.isNotEmpty() && it != w }
        }
    }

    private fun quotesLike(c: Char, windows: Boolean): Set<Char>? = when {
        c == '"' || (windows && c in POWERSHELL_DOUBLE_QUOTES) -> if (windows) POWERSHELL_DOUBLE_QUOTES else setOf('"')
        c == '\'' || (windows && c in POWERSHELL_SINGLE_QUOTES) -> if (windows) POWERSHELL_SINGLE_QUOTES else setOf('\'')
        else -> null
    }

    /** What separates arguments; the no-break space and its relatives do so in PowerShell only. */
    private fun isSeparator(c: Char, windows: Boolean): Boolean =
        if (windows) c.isWhitespace() || c == '\u0085' else c == ' ' || c == '\t' || c == '\n'

    /** An option that runs another program, as typed or as received, after the first [skip] words. */
    private fun hasExecFlag(words: List<String>, received: List<String>, skip: Int): Boolean =
        (words.drop(skip) + received.drop(skip)).any { isExecFlag(it, received) }

    /**
     * An option that makes a program run another command (`tar --to-command`, `find -exec`,
     * `zip -TT`, `-c` / `-e` of interpreters and shells), as itself or in `--flag=value` form.
     * Checked for every program: a prefix vouches for the program, not for what such an option
     * hands the rest of the line to.
     */
    /**
     * True when [command], one part of a line, can run something besides its own program: a shell
     * operator (elsewhere than on Windows those left in a part are quoted, except a backtick), or a
     * PowerShell expression inside an argument (`(...)`, `@(...)`, `{...}`), which
     * `powershell -Command` evaluates on Windows before the program starts. A `${'$'}` counts too:
     * on Windows anywhere (PowerShell expands it in any quotes), elsewhere only where the shell
     * expands it, because an expansion can build an option the word check never sees
     * (`--pre${'$'}IFS./x.sh` becomes `--pre ./x.sh`, `-${'$'}'c'` becomes `-c`).
     */
    private fun runsMoreThanItsProgram(command: String, windows: Boolean): Boolean =
        (if (windows) ShellCommandAnalyzer.hasControlOperators(command) else hasUnquoted(command, setOf('`'), expandsInDoubleQuotes = true)) ||
            command.any { it in POWERSHELL_EXPRESSION_CHARS } ||
            // `--%` hands the rest of the line over raw, with `%NAME%` replaced by its value.
            (if (windows) command.contains('$') || command.contains("--%") else hasExpandedDollar(command) || hasExpandedGlob(command))

    /**
     * True when a POSIX shell would expand a `${'$'}` of [command]: one that is neither inside single
     * quotes nor escaped with a backslash (double quotes do not stop the expansion).
     */
    private fun hasExpandedDollar(command: String): Boolean = hasUnquoted(command, setOf('$'), expandsInDoubleQuotes = true)

    /**
     * True when a POSIX shell would expand a glob (`*`, `?`, `[`) of [command]: the names it expands
     * to are not seen here, and a file named `--pre=./x.sh` would become an option.
     */
    private fun hasExpandedGlob(command: String): Boolean = hasUnquoted(command, setOf('*', '?', '['), expandsInDoubleQuotes = false)

    private fun hasUnquoted(command: String, chars: Set<Char>, expandsInDoubleQuotes: Boolean): Boolean {
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < command.length) {
            val c = command[i]
            when {
                inSingle -> if (c == '\'') inSingle = false
                c == '\\' -> i++
                c == '\'' && !inDouble -> inSingle = true
                c == '"' -> inDouble = !inDouble
                c in chars && (!inDouble || expandsInDoubleQuotes) -> return true
            }
            i++
        }
        return false
    }

    /**
     * Whether [word], an argument of the command [words], makes a program run another program:
     * one of [EXEC_FLAGS], such an option with its value attached (`python -cprint(1)`), or an
     * option of this program or subcommand ([PROGRAM_EXEC_OPTIONS]), also abbreviated (`git
     * --upload-p=...`) or among bundled short options (`git rebase -ix`).
     */
    private fun isExecFlag(word: String, words: List<String>): Boolean {
        val flag = word.substringBefore('=')
        if (flag in EXEC_FLAGS || flag.lowercase() in EXEC_FLAGS) return true
        if (!word.startsWith("--") && word.length > 2 && word.take(2) in ATTACHED_EXEC_SHORT) return true
        val program = words.firstOrNull()?.let { programName(it) } ?: return false
        val own = PROGRAM_EXEC_OPTIONS[program].orEmpty() +
            words.getOrNull(1)?.let { PROGRAM_EXEC_OPTIONS["$program ${it.lowercase()}"] }.orEmpty()
        if (own.isEmpty()) return false
        return if (flag.startsWith("--")) own.any { it.startsWith("--") && abbreviates(flag, it) }
        else word.startsWith("-") && own.any { !it.startsWith("--") && it[1] in word.drop(1).substringBefore('=') }
    }

    /** [flag] is [option] or an abbreviation of it that GNU and git option parsers accept. */
    private fun abbreviates(flag: String, option: String): Boolean =
        flag == option || (flag.length >= 5 && option.startsWith(flag))

    /** Short options that run code even with their value attached to them (`-cprint(1)`). */
    private val ATTACHED_EXEC_SHORT = setOf("-c", "-e")

    /**
     * Options that run a program, per program (`git`) or per program and subcommand (`git clone`);
     * kept apart from [EXEC_FLAGS] because the same letters mean harmless things elsewhere
     * (`git diff -u` prints a patch, `git clone -u` names the program that serves the pack).
     */
    private val PROGRAM_EXEC_OPTIONS: Map<String, Set<String>> = mapOf(
        "git" to setOf("--upload-pack", "--receive-pack", "--exec", "--config-env", "--open-files-in-pager", "--extcmd"),
        "git clone" to setOf("-u"),
        "git ls-remote" to setOf("-u"),
        "git grep" to setOf("-O"),
        "git difftool" to setOf("-x", "-t"),
        "git rebase" to setOf("-x"),
        "npm" to setOf("--script-shell"),
        "cargo" to setOf("--config"),
    )

    /** A subcommand or a script name: not an option, nothing the shell would expand. */
    private fun isPlainWord(word: String): Boolean =
        !word.startsWith("-") && SAFE_WORD.matches(word) && !word.contains('/') && !word.contains('=')

    private fun isAllowedProgramPath(program: String): Boolean {
        if (program.startsWith("~")) return false
        if (program.startsWith("/")) {
            val parent = program.substringBeforeLast('/')
            return parent in SYSTEM_PROGRAM_DIRS
        }
        // A path inside the project (`./gradlew`, `bin/tool`) is the file the person approved;
        // `..` would leave the project.
        return program.split('/').none { it == ".." }
    }

    /**
     * The program [command] starts, split the way the other checks split it, without quotes, path
     * or executable suffix (`"C:\\Git\\git.exe" status` gives `git`); null for a blank line.
     */
    fun programOf(command: String): String? =
        words(command).firstOrNull()?.trim('"', '\'')?.replace('\\', '/')?.let { programName(it) }

    private fun programName(program: String): String {
        val name = program.substringAfterLast('/').lowercase()
        return EXECUTABLE_SUFFIXES.fold(name) { acc, suffix -> acc.removeSuffix(suffix) }
    }

    /** The built-in BLOCK rules alone, for callers that do not know the user's own rules. */
    val builtInBlockMatcher: CommandRuleMatcher by lazy { CommandRuleMatcher(CommandRuleDefaults.BLOCK_RULES) }

    private const val MAX_PREFIX_WORDS = 6

    private val WHITESPACE = Regex("\\s+")

    /** Letters, digits and the punctuation of ordinary paths and versions; no quote, escape, glob or expansion. */
    private val SAFE_WORD = Regex("^[A-Za-z0-9._/+:=,-]+$")

    private val PRINTF_STORES = Regex("%[^A-Za-z%]*[hlLjtz]*n")

    private val SYSTEM_PROGRAM_DIRS: Set<String> = setOf("/usr/bin", "/bin", "/usr/sbin", "/sbin")

    private val EXECUTABLE_SUFFIXES = listOf(".exe", ".cmd", ".bat", ".ps1")

    /**
     * Programs a prefix may never start with: shells, interpreters, wrappers that run their
     * arguments, remote access and transfer, and programs that delete, overwrite or kill.
     */
    val BANNED_PROGRAMS: Set<String> = setOf(
        // Shells
        "sh", "bash", "zsh", "dash", "ksh", "ash", "fish", "csh", "tcsh", "busybox", "cmd", "powershell", "pwsh",
        // Interpreters
        "python", "python2", "python3", "py", "pypy", "pypy3", "node", "nodejs", "perl", "ruby", "php", "deno", "bun",
        "lua", "luajit", "java", "jshell", "osascript", "wscript", "cscript", "rscript", "tclsh", "groovy", "awk", "gawk",
        "sed",
        // Wrappers that run their arguments as a program
        "env", "sudo", "su", "doas", "runuser", "pkexec", "xargs", "npx", "pnpx", "bunx", "eval", "exec", "nohup",
        "setsid", "stdbuf", "nice", "ionice", "time", "timeout", "watch", "chroot", "command", "builtin", "find",
        // Remote access and transfer
        "ssh", "scp", "sftp", "rsync", "nc", "ncat", "netcat", "socat", "telnet", "curl", "wget",
        // Delete, overwrite, permissions, processes, services
        "rm", "rmdir", "rd", "del", "erase", "remove-item", "ri", "shred", "dd", "format", "format-volume", "clear-disk",
        "mv", "cp", "ln", "install", "tee", "truncate", "chmod", "chown", "chgrp", "kill", "pkill", "killall",
        "systemctl", "service", "launchctl", "crontab", "shutdown", "reboot",
        // Archivers and tools that run a command given to them, or run under another program
        "tar", "zip", "unzip", "caffeinate", "flock", "script", "taskset", "unbuffer", "parallel", "entr", "open",
        "xdg-open", "strace", "gdb", "lldb", "unshare", "nsenter", "arch", "xcrun",
    )

    /**
     * The only programs that may be a one-word prefix: they read and print, and none of them runs
     * another program. Any other program needs its subcommand in the prefix, or is refused.
     */
    val BARE_PROGRAMS: Set<String> = setOf(
        "ls", "cat", "wc", "head", "tail", "grep", "rg", "pwd", "echo", "stat", "file", "which", "diff",
    )

    /** `C:` at the start of a value: a path on another drive or the drive root. */
    private val WINDOWS_DRIVE = Regex("^[A-Za-z]:")

    private val POSIX_DOUBLE_QUOTE_ESCAPES: Set<Char> = setOf('"', '\\', '$', '`')

    /** PowerShell reads each of these as a plain quote or a plain dash. */
    private val POWERSHELL_DOUBLE_QUOTES: Set<Char> = setOf('"', '\u201C', '\u201D', '\u201E')
    private val POWERSHELL_SINGLE_QUOTES: Set<Char> = setOf('\'', '\u2018', '\u2019', '\u201A', '\u201B')
    private val TYPOGRAPHIC_DASHES: Set<Char> = setOf('\u2013', '\u2014', '\u2015')

    /** PowerShell commands behind these names expand `[...]` in a path, so the folder it names is not seen here. */
    private val POWERSHELL_GLOBBING: Set<String> = setOf("cat", "ls", "type", "dir")

    /** Programs known not to expand their arguments; `rg '.*'` is an ordinary search. */
    private val TAKES_ARGUMENTS_LITERALLY: Set<String> = setOf("rg", "git")

    private val BRACKET_GLOB = Regex("""\[[!^]?]?(?:\[:\w+:]|[^]])*]""")

    /** Characters that start a PowerShell expression evaluated inside an argument. */
    private val POWERSHELL_EXPRESSION_CHARS: Set<Char> = setOf('(', ')', '{', '}')

    private val ON_WINDOWS: Boolean get() = CommandLineParts.ON_WINDOWS

    /** More `cd` in a line than a person would write; every one can double the folders to check. */
    private const val MAX_FOLDERS = 8

    /** Options that hand the rest of the line, or a value, to another program to run. */
    private val EXEC_FLAGS: Set<String> = setOf(
        "--checkpoint-action", "--to-command", "--use-compress-program", "-I", "--use-compress-prog",
        "--unzip-command", "-TT", "-c", "-e", "--exec", "-exec", "-execdir", "-ok", "-okdir", "--eval",
        // ripgrep runs a preprocessor program on every file it searches
        "--pre", "--pre-glob", "--hostname-bin",
    )

    /** Program name beginnings that are banned as a whole family (`mkfs.ext4`). */
    private val BANNED_PROGRAM_PREFIXES = listOf("mkfs")

    /** Programs whose subcommand decides what they do; never a prefix on their own. */
    val NEEDS_SUBCOMMAND: Set<String> = setOf(
        "git", "gh", "hg", "npm", "pnpm", "yarn", "docker", "podman", "kubectl", "helm", "aws", "gcloud", "az",
        "terraform", "brew", "apt", "apt-get", "pip", "pip3", "uv", "make",
    )

    /** `npm run` and its relatives: the script name is part of the prefix, never the runner alone. */
    private val SCRIPT_RUNNERS: Set<List<String>> = setOf(
        listOf("npm", "run"), listOf("pnpm", "run"), listOf("yarn", "run"), listOf("npm", "run-script"),
    )

    /** Subcommands that run an arbitrary program, open a shell or change what later commands do. */
    private val BANNED_STARTS: List<List<String>> = listOf(
        listOf("npm", "exec"), listOf("npm", "x"), listOf("pnpm", "exec"), listOf("pnpm", "dlx"), listOf("yarn", "dlx"),
        listOf("yarn", "exec"), listOf("docker", "exec"), listOf("docker", "run"), listOf("podman", "exec"),
        listOf("podman", "run"), listOf("kubectl", "exec"), listOf("git", "config"), listOf("gh", "api"),
        listOf("uv", "run"), listOf("pip", "install"), listOf("pip3", "install"),
    )
}
