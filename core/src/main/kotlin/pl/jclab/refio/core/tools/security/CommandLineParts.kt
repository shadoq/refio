package pl.jclab.refio.core.tools.security

/**
 * The simple commands a line chains, for the standing approvals (ALLOW rules, approved prefixes):
 * each of them vouches for one program, so a line runs without asking when every part is vouched
 * for on its own.
 *
 * Only a plain chain is split: commands joined with `&&`, `||`, `;`, `|` or a newline. What changes
 * nothing about which programs run is taken off: `2>&1`, a redirect to or from `/dev/null`, and the
 * wrappers of [stripWrappers]. Anything else (a substitution, a redirect to a file, `&`, a
 * here-document, a comment with an operator in it, an unclosed quote) gives null, and the caller asks.
 */
object CommandLineParts {

    /**
     * The parts of [command], in order. On Windows a line with an operator is never split:
     * PowerShell reads quotes and escapes by other rules than the ones below.
     */
    fun split(command: String, windows: Boolean = ON_WINDOWS): List<String>? = read(command, windows)?.parts

    /**
     * A line and its [parts]. [operators] says where the operators that join them stand, [quoted]
     * which characters are quoted or escaped.
     */
    class Chain(private val line: String, val parts: List<String>, private val operators: List<IntRange>, private val quoted: Set<Int>) {

        /**
         * The line as written, with a blank for each command that [leaveOut] accepts and for each
         * quoted operator, which joins nothing.
         */
        fun without(leaveOut: (String) -> Boolean): String {
            val shown = line.mapIndexed { at, c -> if (at in quoted && c in "|&;") ' ' else c }.joinToString("")
            val text = StringBuilder()
            var from = 0
            for (operator in operators + listOf(line.length until line.length)) {
                val command = shown.substring(from, operator.first)
                text.append(if (leaveOut(command.trim())) " " else command).append(shown, operator.first, operator.last + 1)
                from = operator.last + 1
            }
            return text.toString()
        }
    }

    /** [split], with what is needed to look at the line as a whole. */
    fun read(command: String, windows: Boolean = ON_WINDOWS): Chain? {
        if (windows) return if (ShellCommandAnalyzer.hasControlOperators(command)) null else Chain(command, listOf(command), emptyList(), emptySet())

        val parts = mutableListOf<String>()
        val operators = mutableListOf<IntRange>()
        val quoted = mutableSetOf<Int>()
        val current = StringBuilder()
        var quote: Char? = null
        // An operator that needs a command after it: `npm test &&` is not a whole line.
        var open = false
        var i = 0

        fun endPart(): Boolean {
            val part = current.trim(' ', '\t').toString()
            current.setLength(0)
            if (part.isEmpty()) return false
            parts += stripWrappers(part)
            open = false
            return true
        }

        while (i < command.length) {
            val c = command[i]
            val next = command.getOrNull(i + 1)
            val substitutes = quote != '\'' && (c == '`' || (c == '$' && next == '('))
            // `$'...'` has escapes of its own in bash and zsh, so where it ends depends on the shell.
            val ownQuoting = quote == null && c == '$' && (next == '\'' || next == '"')
            if (substitutes || ownQuoting || c == '\r') return null

            if (quote != null) {
                if (c == '\n') return null
                current.append(c)
                quoted += i
                if (c == quote) {
                    quote = null
                } else if (c == '\\' && quote == '"' && next != null && next != '\n') {
                    current.append(next)
                    quoted += i + 1
                    i++
                }
                i++
                continue
            }

            when (c) {
                '\'', '"' -> {
                    quote = c
                    current.append(c)
                    i++
                }
                '\\' -> {
                    if (next == null || next == '\n') return null
                    current.append(c).append(next)
                    quoted += i + 1
                    i += 2
                }
                // A comment hides the rest of the line from the shell, quotes included. One with no
                // operator in it stays with the command and is checked like its arguments.
                '#' -> {
                    val startsComment = current.isEmpty() || current.last().isWhitespace()
                    if (startsComment && ShellCommandAnalyzer.hasControlOperators(command.substring(i))) return null
                    current.append(c)
                    i++
                }
                // A subshell or the start of a function.
                '(', ')' -> return null
                '\n' -> {
                    endPart()
                    operators += i..i
                    i++
                }
                ';' -> {
                    if (!endPart()) return null
                    operators += i..i
                    i++
                }
                '|' -> {
                    if (next == '&' || !endPart()) return null
                    open = true
                    operators += if (next == '|') i..i + 1 else i..i
                    i = operators.last().last + 1
                }
                '&', '>', '<' -> {
                    val redirect = HARMLESS_REDIRECT.matchAt(command, i)
                    if (redirect != null) {
                        // The descriptor of `2>`, only when it is a word of its own.
                        if (c != '&') DESCRIPTOR.find(current)?.let { current.setLength(it.range.first) }
                        current.append(' ')
                        i += redirect.value.length
                    } else if (c == '&' && next == '&' && endPart()) {
                        open = true
                        operators += i..i + 1
                        i += 2
                    } else {
                        return null
                    }
                }
                else -> {
                    current.append(c)
                    i++
                }
            }
        }
        if (quote != null) return null
        endPart()
        return if (parts.isEmpty() || open) null else Chain(command, parts, operators, quoted)
    }

    /**
     * [command] without the programs in front of it that only change how it runs: `nohup`, `time`,
     * `nice`, `stdbuf` and `timeout`, each with its own plain options. Left as it is when an option
     * is not one of those or a variable stands where the program should be.
     */
    fun stripWrappers(command: String): String {
        var rest = command
        while (true) {
            val wrapper = WRAPPER.matchAt(rest, 0) ?: return rest
            rest = rest.substring(wrapper.value.length)
        }
    }

    /** `run_terminal_command` runs lines through `powershell -Command` here. */
    internal val ON_WINDOWS: Boolean = System.getProperty("os.name").lowercase().contains("windows")

    /**
     * `&>` only at the end of a command: dash has no such operator and reads `ls &>/dev/null x` as
     * `ls &` followed by the program `x`.
     */
    private val HARMLESS_REDIRECT = Regex("""(?:>>?[ \t]*/dev/null|<[ \t]*/dev/null|>&[12])(?=$|[\s;|&])|&>>?[ \t]*/dev/null(?=[ \t]*(?:$|[\n;|&]))""")

    private val DESCRIPTOR = Regex("""(?:^|(?<=\s)(?<!\\\s))\d$""")

    private const val DURATION = """\d+(?:\.\d+)?[smhd]?"""
    private const val SIGNAL = """[A-Za-z0-9]+"""

    private val WRAPPER = Regex(
        """(?:nohup|time(?:[ \t]+-p)?|nice(?:[ \t]+(?:-n[ \t]*-?\d+|-\d+))?|stdbuf(?:[ \t]+-[ioe][ \t]*(?:L|\d+))+|""" +
            """timeout(?:[ \t]+(?:-k[ \t]*$DURATION|--kill-after=$DURATION|-s[ \t]*$SIGNAL|--signal=$SIGNAL|--preserve-status|--foreground))*""" +
            """[ \t]+$DURATION)[ \t]+(?=[^-\s])(?!\S*[$`])""",
    )
}
