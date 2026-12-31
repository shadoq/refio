package pl.jclab.refio.core.tools.security

/**
 * Breaks a raw command line into the individual commands a shell would actually run.
 *
 * A security rule anchored with `^` (every built-in BLOCK rule is) can only ever describe the
 * *first* program on the line, but the shell runs every segment of it. [commandUnits] therefore
 * returns every place a command can hide, so an anchored rule gets tested against each of them:
 *
 *  - the raw line itself (so nothing that matched before stops matching),
 *  - each segment between chaining operators (`;` `&&` `||` `|` `&`, newline) and redirections,
 *  - the body of each command substitution (`$(...)`, backticks),
 *  - the payload of a wrapper program - `env`, `timeout`, `xargs`, `sh -c`, `find -exec`, ... -
 *    whose arguments are themselves a command to run.
 *
 * ## Parsing model and its limits
 *
 * This is a *segmenter*, not a shell parser. It tracks quoting and backslash escapes well enough
 * that quoted text stays one argument (`git commit -m "drop the rm -rf helper"` is one command,
 * not two), and otherwise errs toward producing more units than a shell would: an extra unit can
 * only ever cause an extra rule match, and on a deny list a false deny is the safe direction.
 * The two places it deliberately reads *less* are the two where the shell itself treats the text
 * as data: quoted arguments, and here-document bodies (`cat > deploy.sh <<'EOF'` writes its lines
 * to a file, it does not run them). Deliberately not modelled at all: parameter expansion,
 * arithmetic expansion, aliases, functions and PowerShell syntax beyond the operators it shares
 * with POSIX shells. When a quote is left open the line is scanned a second time with quoting
 * disabled, so an unbalanced quote cannot be used to hide an operator.
 *
 * Expansion is bounded by [MAX_DEPTH] and [MAX_UNITS] so a pathological line cannot blow up the
 * rule check.
 */
object ShellCommandAnalyzer {

    /**
     * True when the command contains a shell operator that chains, pipes, substitutes or
     * redirects - the vectors that let a vetted leading program smuggle in a second, unvetted
     * command, or turn a read-only program into a file write (`>` / `>>`). Detection is a plain
     * substring scan, so an operator inside a quoted string counts too; for a gate that only ever
     * withholds an automatic approval, an extra prompt is the right side to err on. Bare `$VAR`
     * expansion is intentionally not matched - only `$(` opens a subshell.
     */
    fun hasControlOperators(command: String): Boolean {
        return CONTROL_OPERATORS.any { command.contains(it) }
    }

    /**
     * True when the command contains an operator that appends a SECOND command to the line. This is
     * [hasControlOperators] without the redirection operators: `>` and `<` change where a program's
     * bytes go, they do not introduce a program that was never vetted. Callers that only need to
     * know "is more than one command running here" should use this narrower signal, since
     * redirection is ordinary in day-to-day commands (`python3 app.py > out.txt`).
     */
    fun hasCommandChainingOperators(command: String): Boolean {
        return CHAINING_OPERATORS.any { command.contains(it) }
    }

    /**
     * Every command the line could end up running, starting with the raw line. Order is stable:
     * outer commands before the commands nested inside them.
     */
    fun commandUnits(command: String): List<String> {
        val expansion = Expansion(forRules = true)
        expansion.units.add(command)
        expand(command, depth = 0, expansion = expansion, lenient = false, isShellText = true)
        return expansion.units.toList()
    }

    /**
     * The commands of [commandUnits] for a caller that approves a line only when it approves each of
     * them. The raw line is not among them, and what is not a command is left out, because it would
     * refuse an ordinary line:
     *
     *  - `nohup`, `timeout` and the other wrappers of [CommandLineParts.stripWrappers] are taken off,
     *    instead of trying every suffix of the line (`app.py` in `nohup python3 app.py` is an argument),
     *  - a keyword with nothing after it (`do`, `done`, `fi`) is left out, and so is a comment;
     *    `case` stays, because the commands of its branches stand behind a pattern (`a) cmd`),
     *  - so is the head of a loop over plain words, `for f in a.kt b.kt`, unless its variable is in
     *    capitals (`for PATH in bin`), something in the line runs a variable, or a word not known
     *    beforehand (`*`, `$(...)`) could become `-exec` of a program that runs others. Words that are quoted or start with `-` are not plain: the loop
     *    could hand them on as options.
     *
     * The last two hold only where the shell reads the word as syntax: `PATH=. done` and
     * `nohup done` run a program of that name. None of the three holds where a substitution or a
     * variable could be the program: `nohup $(echo curl) python3 x` runs `curl`.
     *
     * Null when the line is nested too deep or has too many commands to be read to its end: what
     * was not read must not pass as approved.
     */
    fun unitsToApprove(command: String): ToApprove? {
        val expansion = Expansion(forRules = false)
        expand(command, depth = 0, expansion = expansion, lenient = true, isShellText = true)
        if (expansion.truncated) {
            return null
        }
        val runsVariable = expansion.units.any { tokenize(it).firstOrNull().orEmpty().contains('$') }
        val passesVariableOn = expansion.units.any { it.contains('$') && programName(tokenize(it).firstOrNull().orEmpty()) in RUN_OTHERS }
        val headers = expansion.loopHeaders.filter { runsVariable || (passesVariableOn && !KNOWN_LOOP_WORDS.matches(it)) }
        return ToApprove(
            commands = expansion.units.toList() + headers,
            asTyped = expansion.asTyped,
        )
    }

    /**
     * @property commands the commands to approve, each starting with its program.
     * @property asTyped those of them that had something in front, with it: `PATH=. ls`, or `$() ls`
     * where a substitution stood. It can change which program runs, so a pattern that says how a
     * command starts (`^ls`) must get to see it.
     */
    class ToApprove(val commands: List<String>, val asTyped: List<String>)

    /**
     * [unit] with its program word as the shell resolves it: without quotes and escapes, without
     * the directory it is named by (`/` or `\`) and without `.exe`. Empty when that changes
     * nothing. A backslash is read both as a Windows separator and as a POSIX escape.
     *
     * A name with a script extension is left alone: `./scripts/format.sh` is the project's own
     * script, not the `format` program. So is `./bin/format`, unless it is given a drive.
     */
    fun programNameForms(unit: String): List<String> {
        val text = unit.trimStart()
        if (text.isEmpty() || text[0] == '>' || text[0] == '<') {
            return emptyList()
        }
        val program = tokenize(text).firstOrNull() ?: return emptyList()
        val arguments = text.substring(program.length)
        val unquoted = program.filter { it != SINGLE_QUOTE && it != DOUBLE_QUOTE }
        return listOf(
            unquoted.substringAfterLast('/').substringAfterLast('\\'),
            unquoted.replace("\\", "").substringAfterLast('/'),
        )
            .map { if (it.endsWith(".exe", ignoreCase = true)) it.dropLast(4) else it }
            .filter { name -> name.isNotEmpty() && SCRIPT_SUFFIXES.none { name.endsWith(it, ignoreCase = true) } }
            .filterNot { name -> name.startsWith("format", ignoreCase = true) && isProjectFormatter(unquoted, arguments) }
            .map { it + arguments }
            .distinct()
            .filter { it != unit }
    }

    /**
     * [unit] with its program word as a rule names it: no quotes, escapes or folder (`./gradlew test`
     * and `"gradlew" test` give `gradlew test`). Unlike [programNameForms] it is the one reading of
     * the shell in use, for a caller that approves what it recognises.
     */
    fun withBareProgram(unit: String, windows: Boolean = CommandLineParts.ON_WINDOWS): String {
        val program = tokenize(unit).firstOrNull() ?: return unit
        val unquoted = program.filter { it != SINGLE_QUOTE && it != DOUBLE_QUOTE }
        val name = if (windows) unquoted.substringAfterLast('/').substringAfterLast('\\').removeSuffix(".exe")
        else unquoted.replace("\\", "").substringAfterLast('/')
        return name + unit.trimStart().substring(program.length)
    }

    /**
     * Whether a program named `format...` is the project's own: named by a relative path that does
     * not climb out of the folder, and not told to work on a drive (`D:`), which is what the
     * Windows program of that name takes.
     */
    private fun isProjectFormatter(program: String, arguments: String): Boolean {
        val parts = program.split('/', '\\')
        return parts.size > 1 && ".." !in parts && PROJECT_PATH_START.containsMatchIn(program) &&
            !DRIVE_ARGUMENT.containsMatchIn(arguments)
    }

    /** [forRules] adds every other way to read the line, for rules that refuse what they recognise. */
    private class Expansion(val forRules: Boolean) {
        val units = linkedSetOf<String>()
        val loopHeaders = mutableListOf<String>()
        val asTyped = mutableListOf<String>()

        /** A limit kept part of the line from being read. */
        var truncated = false
    }

    /**
     * [lenient] allows the exceptions of [unitsToApprove]; it is off for everything taken out of a
     * segment that a substitution was cut from, because its text no longer shows what runs.
     * [isShellText] is false for the payload of a wrapper program, whose first word is always a program.
     */
    private fun expand(command: String, depth: Int, expansion: Expansion, lenient: Boolean, isShellText: Boolean) {
        val units = expansion.units
        if (depth > MAX_DEPTH || units.size >= MAX_UNITS) {
            expansion.truncated = true
            return
        }
        // The line is also read as if it had no comments. Not every `#` opens one (`${x# }`), and
        // this way taking one for a comment can only add to the commands that are seen.
        val readings = if ('#' in command) listOf(false, true) else listOf(true)
        for (knowsComments in readings) {
            expandReading(command, depth, expansion, lenient, isShellText, knowsComments)
        }
    }

    private fun expandReading(
        command: String,
        depth: Int,
        expansion: Expansion,
        lenient: Boolean,
        isShellText: Boolean,
        knowsComments: Boolean,
    ) {
        val units = expansion.units
        val scan = scan(command, quoteAware = true, knowsComments = knowsComments)
        // An unbalanced quote would otherwise swallow every operator after it, so re-scan the
        // line as if nothing were quoted and keep both readings.
        val unquoted = if (scan.unterminatedQuote) scan(command, quoteAware = false, knowsComments = knowsComments) else null
        val segments = scan.segments + unquoted?.segments.orEmpty()

        val keywords = if (expansion.forRules) LEADING_KEYWORDS else KEYWORDS_BEFORE_COMMAND
        for (segment in segments) {
            if (units.size >= MAX_UNITS) {
                expansion.truncated = true
                return
            }
            val normalized = normalize(segment.text, keywords)
            if (normalized.isEmpty()) {
                continue
            }
            val typed = dropLeadingKeywords(segment.marked().trimStart { it.isWhitespace() || it in GROUPING_CHARS }.trimEnd(), keywords)
            if (lenient && isShellText) {
                val afterKeywords = dropLeadingKeywords(segment.marked().trim(), keywords)
                // An apostrophe in a comment can pull the next lines into it; those are commands.
                if (afterKeywords in LEADING_KEYWORDS || (afterKeywords.startsWith("#") && '\n' !in afterKeywords)) {
                    continue
                }
                if (LOOP_HEADER.matches(afterKeywords)) {
                    expansion.loopHeaders.add(afterKeywords)
                    continue
                }
            }
            val stillLenient = lenient && segment.substitutedAt.isEmpty()
            val unit = if (stillLenient) CommandLineParts.stripWrappers(normalized) else normalized
            units.add(unit)
            if (typed != normalized) {
                expansion.asTyped.add(typed)
            }
            val nestedIsShellText = programName(tokenize(unit).firstOrNull().orEmpty()) in SHELL_PROGRAMS
            for (nested in nestedCommands(unit, expansion.forRules)) {
                expand(nested, depth + 1, expansion, stillLenient, nestedIsShellText)
            }
            // Where a quoted value ends depends on the shell (`A=$'\'' rm x ' '`), so the command is
            // also looked for after the first blank.
            val afterFirstBlank = if (expansion.forRules) normalize(segment.text, keywords, ASSIGNMENT_TO_BLANK) else normalized
            if (afterFirstBlank != normalized) {
                units.add(afterFirstBlank)
                nestedCommands(afterFirstBlank, expansion.forRules).forEach { expand(it, depth + 1, expansion, lenient = false, isShellText = false) }
            }
        }

        for (substitution in (scan.substitutions + unquoted?.substitutions.orEmpty()).distinct()) {
            expand(substitution, depth + 1, expansion, lenient, isShellText = true)
        }
    }

    /** One segment, and the places in [text] where a command substitution was cut out. */
    private class Segment(val text: String, val substitutedAt: List<Int>) {

        /** [text] with `$()` where a substitution stood. */
        fun marked(): String = substitutedAt.asReversed().fold(text) { marked, at -> marked.replaceRange(at, at, SUBSTITUTION_MARK) }
    }

    private data class Scan(
        val segments: List<Segment>,
        val substitutions: List<String>,
        val unterminatedQuote: Boolean
    )

    /**
     * Splits one line into segments and pulls out command-substitution bodies. Redirection
     * operators start a new segment but stay attached to it, so a rule describing the redirect
     * target (the block-device overwrite rule) still has the `>` to anchor on.
     */
    private fun scan(command: String, quoteAware: Boolean, knowsComments: Boolean): Scan {
        val segments = mutableListOf<Segment>()
        val substitutedAt = mutableListOf<Int>()
        val substitutions = mutableListOf<String>()
        val current = StringBuilder()
        // Delimiters of here-documents opened on the line currently being scanned. Their bodies
        // start after the next newline and are data, not commands.
        val pendingHeredocs = mutableListOf<String>()
        var quote: Char? = null
        // In a comment quotes, escapes, substitutions and here-documents are plain text. Operators
        // still split it, for a shell that knows no comments.
        var inComment = false
        // Only here does `#` open a comment: not after an escaped blank, a closing quote or `$(...)`.
        var atWordStart = true
        var i = 0

        fun flush() {
            if (current.isNotBlank()) {
                segments.add(Segment(current.toString(), substitutedAt.toList()))
            }
            current.setLength(0)
            substitutedAt.clear()
        }

        while (i < command.length) {
            val c = command[i]

            if (c == '\n') {
                inComment = false
            } else if (knowsComments && c == '#' && quote == null && atWordStart) {
                inComment = true
            }
            val wordStartedHere = atWordStart
            atWordStart = quote == null && c in BEFORE_WORD

            // Single quotes are literal: nothing inside them is an operator or an escape.
            if (quote == SINGLE_QUOTE) {
                if (c == SINGLE_QUOTE) {
                    quote = null
                }
                current.append(c)
                i++
                continue
            }

            if (c == '\\' && !inComment && i + 1 < command.length) {
                // An escaped newline joins two lines and is no part of a word.
                atWordStart = wordStartedHere && command[i + 1] == '\n'
                current.append(c).append(command[i + 1])
                i += 2
                continue
            }

            if (quoteAware && !inComment && quote == null && (c == SINGLE_QUOTE || c == DOUBLE_QUOTE)) {
                quote = c
                current.append(c)
                i++
                continue
            }

            if (quote == DOUBLE_QUOTE && c == DOUBLE_QUOTE) {
                quote = null
                current.append(c)
                i++
                continue
            }

            // Command substitution stays active inside double quotes, so it is handled before the
            // "everything else inside quotes is literal" branch below.
            if (c == '$' && !inComment && i + 1 < command.length && command[i + 1] == '(') {
                val end = findClosingParen(command, i + 2, knowsComments)
                if (end < 0) {
                    current.append(c)
                    i++
                } else {
                    substitutions.add(command.substring(i + 2, end))
                    substitutedAt.add(current.length)
                    i = end + 1
                }
                continue
            }
            if (c == BACKTICK && !inComment) {
                val end = command.indexOf(BACKTICK, i + 1)
                if (end < 0) {
                    current.append(c)
                    i++
                } else {
                    substitutions.add(command.substring(i + 1, end))
                    substitutedAt.add(current.length)
                    i = end + 1
                }
                continue
            }

            if (quote == DOUBLE_QUOTE) {
                current.append(c)
                i++
                continue
            }

            // The newline that closes a line carrying `<<DELIM` opens the here-document body:
            // everything up to the delimiter line is text handed to the command, so it is skipped
            // rather than segmented. Writing a script with `cat > deploy.sh <<'EOF'` must not be
            // read as running the lines being written.
            if (c == '\n' && pendingHeredocs.isNotEmpty()) {
                flush()
                i = skipHeredocBodies(command, i, pendingHeredocs)
                pendingHeredocs.clear()
                inComment = false
                atWordStart = true
                continue
            }

            if (c in CHAINING_CHARS) {
                flush()
                while (i < command.length && command[i] in CHAINING_CHARS) {
                    // The newline after `<<DELIM;` opens the body, which the branch above skips.
                    if (command[i] == '\n' && pendingHeredocs.isNotEmpty()) break
                    if (command[i] == '\n') inComment = false
                    i++
                }
                atWordStart = command[i - 1] in BEFORE_WORD
                continue
            }

            // `<<DELIM` / `<<-DELIM` open a here-document; `<<<` is a here-string, whose payload is
            // an ordinary argument, so it falls through to plain redirection handling below.
            if (c == '<' && !inComment && i + 1 < command.length && command[i + 1] == '<' && command.getOrNull(i + 2) != '<') {
                var afterOperator = i + 2
                if (command.getOrNull(afterOperator) == '-') {
                    afterOperator++
                }
                while (afterOperator < command.length && (command[afterOperator] == ' ' || command[afterOperator] == '\t')) {
                    afterOperator++
                }
                val delimiter = readHeredocDelimiter(command, afterOperator)
                if (delimiter != null) {
                    pendingHeredocs.add(delimiter.value)
                    flush()
                    current.append(command, i, delimiter.end)
                    i = delimiter.end
                    atWordStart = false
                    continue
                }
            }

            if (c == '>' || c == '<') {
                flush()
                while (i < command.length && (command[i] == '>' || command[i] == '<')) {
                    current.append(command[i])
                    i++
                }
                continue
            }

            current.append(c)
            i++
        }
        flush()

        return Scan(segments, substitutions, quote != null)
    }

    private data class HeredocDelimiter(val value: String, val end: Int)

    /**
     * Reads the delimiter word after `<<`. Quoting only decides whether the shell expands the body
     * (`<<'EOF'` vs `<<EOF`), and since the body is skipped either way, both forms are read the
     * same. Returns null when no delimiter word follows, which leaves the operator to be handled
     * as a plain redirection.
     */
    private fun readHeredocDelimiter(command: String, start: Int): HeredocDelimiter? {
        if (start >= command.length) {
            return null
        }
        val opening = command[start]
        if (opening == SINGLE_QUOTE || opening == DOUBLE_QUOTE) {
            val end = command.indexOf(opening, start + 1)
            return if (end < 0) null else HeredocDelimiter(command.substring(start + 1, end), end + 1)
        }

        val word = StringBuilder()
        var i = start
        while (i < command.length) {
            val c = command[i]
            if (c.isWhitespace() || c in HEREDOC_DELIMITER_STOP) {
                break
            }
            // `\EOF` is another way of quoting the delimiter.
            if (c != '\\') {
                word.append(c)
            }
            i++
        }
        return if (word.isEmpty()) null else HeredocDelimiter(word.toString(), i)
    }

    /**
     * Skips the bodies of the here-documents opened on the line ending at [newlineAt], one per
     * delimiter, and returns the offset where ordinary scanning resumes. A body that is never
     * terminated runs to the end of the input, exactly as the shell would read it.
     *
     * The terminator is matched on the trimmed line, which also accepts the indented terminator
     * `<<-` allows. Being lenient here resumes command scanning earlier rather than later, so it
     * cannot be used to hide a command inside a body.
     */
    private fun skipHeredocBodies(command: String, newlineAt: Int, delimiters: List<String>): Int {
        var i = newlineAt + 1
        for (delimiter in delimiters) {
            var terminated = false
            while (i < command.length) {
                val lineEnd = command.indexOf('\n', i).takeIf { it >= 0 } ?: command.length
                val line = command.substring(i, lineEnd).trim()
                i = if (lineEnd < command.length) lineEnd + 1 else command.length
                if (line == delimiter) {
                    terminated = true
                    break
                }
            }
            if (!terminated) {
                return command.length
            }
        }
        return i
    }

    private fun findClosingParen(command: String, start: Int, knowsComments: Boolean): Int {
        var depth = 1
        var i = start
        while (i < command.length) {
            when (command[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) {
                        return i
                    }
                }
                // A parenthesis in a comment closes nothing.
                '#' -> if (knowsComments && command[i - 1] in BEFORE_WORD) {
                    i = command.indexOf('\n', i).takeIf { it >= 0 } ?: return -1
                }
            }
            i++
        }
        return -1
    }

    /**
     * Strips what stands between the start of a segment and the program it runs: grouping
     * characters, leading `VAR=value` assignments and control-flow keywords (`do rm -rf $d` is a
     * `rm` invocation).
     */
    private fun normalize(segment: String, keywords: Set<String>, leadingAssignment: Regex = LEADING_ASSIGNMENT): String {
        var text = segment.trim()

        while (text.isNotEmpty() && text[0] in GROUPING_CHARS) {
            text = text.substring(1).trimStart()
        }

        while (true) {
            val assignment = leadingAssignment.find(text) ?: break
            text = text.substring(assignment.value.length).trimStart()
        }

        while (true) {
            val space = text.indexOf(' ')
            if (space <= 0 || text.substring(0, space).lowercase() !in keywords) {
                break
            }
            text = text.substring(space + 1).trimStart()
        }

        return text
    }

    /** [text] after the keywords it starts with, spelled as the shell knows them: `DO` is a program. */
    private fun dropLeadingKeywords(text: String, keywords: Set<String>): String {
        var rest = text
        while (rest.contains(' ') && rest.substringBefore(' ') in keywords) {
            rest = rest.substringAfter(' ').trimStart()
        }
        return rest
    }

    /**
     * Commands carried as arguments of the segment's leading program. Empty for an ordinary
     * program - only the listed wrappers are unpacked, otherwise `echo rm -rf /` would look like
     * a delete.
     */
    private fun nestedCommands(segment: String, forRules: Boolean): List<String> {
        val tokens = tokenize(segment)
        if (tokens.isEmpty()) {
            return emptyList()
        }

        val program = programName(tokens[0])

        if (program in SHELL_PROGRAMS) {
            val flag = tokens.indexOfFirst { it.lowercase() in SHELL_COMMAND_FLAGS }
            val afterOptions = if (program in POSIX_SHELLS) commandStringStart(tokens) else -1
            val afterFlag = if (flag >= 0) flag + 1 else -1
            // A rule that refuses gets both readings; an approval the one the shell uses.
            val starts = if (forRules || afterOptions < 0) listOf(afterOptions, afterFlag) else listOf(afterOptions)
            return starts.filter { it in 1 until tokens.size }.distinct()
                .map { start -> tokens.drop(start).joinToString(" ") { unquote(it) } }
        }

        if (program == FIND_PROGRAM) {
            return findActionCommands(tokens)
        }

        if (program !in WRAPPER_PROGRAMS) {
            return emptyList()
        }

        // Where the payload starts depends on the wrapper's own options (`timeout -s KILL 5 <cmd>`,
        // `nice -n 10 <cmd>`), which are not worth modelling one by one: take every suffix and let
        // the rules decide. Tokens keep their quotes here, so a quoted argument (`xargs grep "rm
        // -rf"`) cannot masquerade as a command.
        val lastStart = minOf(tokens.size, 1 + MAX_WRAPPER_SUFFIXES)
        return (1 until lastStart).map { start -> tokens.drop(start).joinToString(" ") }
    }

    /**
     * Index of the command a POSIX shell gets through `-c`, also when that is joined with other
     * options or followed by some (`bash -lc '...'`, `bash -c -o pipefail '...'`); -1 without `-c`.
     * Only the options before the first argument are the shell's: `bash build.sh -clean` has none.
     */
    private fun commandStringStart(tokens: List<String>): Int {
        var i = if (programName(tokens[0]) == "busybox") 2 else 1
        var runsString = false
        while (i < tokens.size) {
            val option = tokens[i].filter { it != SINGLE_QUOTE && it != DOUBLE_QUOTE && it != '\\' }
            if (option.isEmpty() || option[0] !in "-+") break
            i++
            if (option == "--" || option == "-") break
            // bash takes its long options with one dash too: `-rcfile x` is not a joined `-c`.
            val name = option.trimStart('-')
            if (name in LONG_OPTIONS_WITH_VALUE) {
                i++
            } else if (!option.startsWith("--") && name !in LONG_OPTIONS) {
                runsString = runsString || 'c' in name
                i += name.count { it == 'o' || it == 'O' }
            }
        }
        return if (runsString) i else -1
    }

    /** The command `find` runs for each hit: everything between `-exec`-style flags and `;` / `+`. */
    private fun findActionCommands(tokens: List<String>): List<String> {
        val commands = mutableListOf<String>()
        var i = 1
        while (i < tokens.size) {
            if (tokens[i].lowercase() !in FIND_ACTION_FLAGS) {
                i++
                continue
            }
            val body = mutableListOf<String>()
            var j = i + 1
            while (j < tokens.size && unquote(tokens[j]).trimStart('\\') !in FIND_ACTION_TERMINATORS) {
                body.add(unquote(tokens[j]))
                j++
            }
            if (body.isNotEmpty()) {
                commands.add(body.joinToString(" "))
            }
            i = j + 1
        }
        return commands
    }

    /** Whitespace split that keeps quoted runs together. */
    private fun tokenize(command: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var i = 0

        while (i < command.length) {
            val c = command[i]
            when {
                quote == null && c == '\\' && i + 1 < command.length -> {
                    current.append(c).append(command[i + 1])
                    i += 2
                }
                quote == null && (c == SINGLE_QUOTE || c == DOUBLE_QUOTE) -> {
                    quote = c
                    current.append(c)
                    i++
                }
                quote != null && c == quote -> {
                    quote = null
                    current.append(c)
                    i++
                }
                quote == null && c.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        tokens.add(current.toString())
                        current.setLength(0)
                    }
                    i++
                }
                else -> {
                    current.append(c)
                    i++
                }
            }
        }
        if (current.isNotEmpty()) {
            tokens.add(current.toString())
        }
        return tokens
    }

    private fun unquote(token: String): String {
        if (token.length >= 2 && token[0] == token[token.length - 1] && (token[0] == SINGLE_QUOTE || token[0] == DOUBLE_QUOTE)) {
            return token.substring(1, token.length - 1)
        }
        return token
    }

    /** `C:\tools\bash.exe` and `/bin/bash` are both `bash`. */
    private fun programName(token: String): String {
        val bare = unquote(token)
        val name = bare.substringAfterLast('/').substringAfterLast('\\').lowercase()
        return name.removeSuffix(".exe")
    }

    private const val SINGLE_QUOTE = '\''
    private const val DOUBLE_QUOTE = '"'
    private const val BACKTICK = '`'
    private const val FIND_PROGRAM = "find"
    private const val SUBSTITUTION_MARK = "$()"

    private const val MAX_DEPTH = 4
    private const val MAX_UNITS = 64
    private const val MAX_WRAPPER_SUFFIXES = 6

    private val CHAINING_OPERATORS: List<String> = listOf(
        ";",    // command separator
        "&",    // background / && and-chain
        "|",    // pipe / || or-chain
        "`",    // backtick command substitution
        "$(",   // command substitution
        "\n",   // newline-injected second command
        "\r"
    )

    private val CONTROL_OPERATORS: List<String> = CHAINING_OPERATORS + listOf(
        ">",    // output redirection - lets an allowed read-only program overwrite files (also catches >>, 2>, &>)
        "<"     // input redirection (also catches <( process substitution and <<< here-string)
    )

    private val CHAINING_CHARS: Set<Char> = setOf(';', '&', '|', '\n', '\r')

    private val HEREDOC_DELIMITER_STOP: Set<Char> = setOf(';', '&', '|', '<', '>', '(', ')', '`')

    private val GROUPING_CHARS: Set<Char> = setOf('(', ')', '{', '}', '!')

    /** With a value in quotes first (`A="b c" cmd`), else up to the next blank. */
    private val LEADING_ASSIGNMENT = Regex("""^[A-Za-z_][A-Za-z0-9_]*=(?:(?:\$'(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*"|'[^']*'|\\.|[^\s"'\\])*|\S*)\s+""")
    private val ASSIGNMENT_TO_BLANK = Regex("^[A-Za-z_][A-Za-z0-9_]*=\\S*\\s+")

    private val LEADING_KEYWORDS: Set<String> = setOf(
        "if", "then", "elif", "else", "while", "until", "do", "done", "fi", "case", "esac"
    )

    private val KEYWORDS_BEFORE_COMMAND: Set<String> = LEADING_KEYWORDS - "case"

    private val BEFORE_WORD: Set<Char> = setOf(' ', '\t', '\n', ';', '&', '|', '(', ')', '<', '>')

    /** Not over a variable that could name programs or folders for the commands inside (`for PATH in bin`). */
    private val LOOP_HEADER = Regex("""for[ \t]+(?:[a-z_][A-Za-z0-9_]*|[A-Z])[ \t]+in([ \t]+(?:[\w./*?][\w./*?:@%+=,-]*|\$\(\)))*""")

    /** A loop whose words are known before it runs, at least that none of them starts with `-`. */
    private val KNOWN_LOOP_WORDS = Regex("""for\s+\w+\s+in(\s+[\w./][^\s$]*)*""")

    /** Programs that run another program handed to them as arguments. */
    private val WRAPPER_PROGRAMS: Set<String> = setOf(
        "env", "eval", "nohup", "setsid", "stdbuf", "nice", "ionice", "time", "timeout",
        "xargs", "sudo", "doas", "runuser", "command", "builtin", "exec", "watch", "chroot"
    )

    private val POSIX_SHELLS: Set<String> = setOf("sh", "bash", "zsh", "dash", "ksh", "ash", "busybox")

    private val SHELL_PROGRAMS: Set<String> = POSIX_SHELLS + setOf("powershell", "pwsh", "cmd")

    /** Long options of bash that have the letters of short ones in them. */
    private val LONG_OPTIONS: Set<String> = setOf(
        "noprofile", "norc", "posix", "login", "restricted", "verbose", "noediting", "debugger", "debug", "protected", "wordexp"
    )
    private val LONG_OPTIONS_WITH_VALUE: Set<String> = setOf("rcfile", "init-file")

    private val RUN_OTHERS: Set<String> = WRAPPER_PROGRAMS + SHELL_PROGRAMS + FIND_PROGRAM

    private val SHELL_COMMAND_FLAGS: Set<String> = setOf("-c", "/c", "-command", "-encodedcommand")

    private val FIND_ACTION_FLAGS: Set<String> = setOf("-exec", "-execdir", "-ok", "-okdir")

    private val FIND_ACTION_TERMINATORS: Set<String> = setOf(";", "+")

    /** A path that starts neither at a root or a drive nor with a variable or `~`. */
    private val PROJECT_PATH_START = Regex("^(?![A-Za-z]:)[A-Za-z0-9._-]")
    private val DRIVE_ARGUMENT = Regex("""\s["']?[A-Za-z]:""")

    private val SCRIPT_SUFFIXES: List<String> = listOf(".sh", ".bash", ".ps1", ".bat", ".cmd", ".py", ".js", ".rb", ".pl")
}
