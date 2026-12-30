package pl.jclab.refio.core.tools.security

/**
 * Simple regex-based command rule.
 *
 * Regex is compiled eagerly in the init block — an invalid pattern fails **at
 * construction time**, not silently during matching. Callers loading rules from
 * config must be prepared to catch [IllegalArgumentException] and refuse startup
 * with a clear message (see `ConfigService`/`ToolPermissionsService`).
 *
 * @param pattern Regex matching the full command string
 * @param action What to do when command matches
 * @param description Human-readable description
 */
data class CommandRule(
    val pattern: String,
    val action: RuleAction,
    val description: String = ""
) {
    val compiledRegex: Regex = try {
        Regex(pattern, RegexOption.IGNORE_CASE)
    } catch (e: Exception) {
        throw IllegalArgumentException(
            "Invalid command rule regex '$pattern' (action=$action, description='$description'): ${e.message}",
            e
        )
    }
}

enum class RuleAction {
    ALLOW,  // Auto-execute without asking
    BLOCK,  // Hard deny — never execute
    ASK     // Ask user (Approve/Trust/Reject)
}

/**
 * Matches commands against a list of [CommandRule]s.
 *
 * Priority order: BLOCK rules first, then ALLOW, then ASK.
 * If no rule matches → default ASK.
 *
 * [extraBlockRules] are the user's own BLOCK rules, read on every match so a rule added in the
 * settings applies to the next command without rebuilding the tools.
 */
class CommandRuleMatcher(
    private val rules: List<CommandRule>,
    private val extraBlockRules: () -> List<CommandRule> = { emptyList() },
) {

    data class MatchResult(
        val action: RuleAction,
        val matchedRule: CommandRule?
    )

    private data class CompiledRule(
        val rule: CommandRule,
        val regex: Regex
    )

    private val compiled: Map<RuleAction, List<CompiledRule>> by lazy {
        rules.map { rule ->
            CompiledRule(rule, rule.compiledRegex)
        }.groupBy { it.rule.action }
    }

    /**
     * Match a raw command string against rules.
     * Checks BLOCK first, then ALLOW, then ASK.
     * Default: ASK if nothing matches.
     */
    fun match(rawCommand: String): MatchResult {
        val units by lazy {
            // Each unit also with its program word reduced to the bare name, so `/bin/rm`, `\rm`
            // and `"rm"` are judged as `rm`. ALLOW rules never see these forms: they only widen what
            // BLOCK and ASK match.
            ShellCommandAnalyzer.commandUnits(rawCommand)
                .flatMap { listOf(it) + ShellCommandAnalyzer.programNameForms(it) }
        }

        // 1. BLOCK rules (most restrictive). Every built-in BLOCK rule is anchored (`^rm\s+-r`),
        // and an anchored pattern can only describe the first program on the line, so matching it
        // against the raw string alone made any prefix a bypass: `rm -rf /` was denied while
        // `env rm -rf /` or `git status && rm -rf /` ran. A hard deny has to hold for every command
        // the line runs, so each rule is tested against every command unit the shell would execute
        // (see [ShellCommandAnalyzer]); the raw line is the first unit, so nothing that matched
        // before stops matching.
        val blockRules = compiled[RuleAction.BLOCK].orEmpty() +
            extraBlockRules().filter { it.action == RuleAction.BLOCK }.map { CompiledRule(it, it.compiledRegex) }
        if (blockRules.isNotEmpty()) {
            for (cr in blockRules) {
                if (units.any { cr.regex.containsMatchIn(it) }) {
                    return MatchResult(RuleAction.BLOCK, cr.rule)
                }
            }
        }

        // 2. ALLOW rules. An ALLOW rule validates only the leading program (e.g.
        // `^git(\s+.*)?$`), yet the whole string is executed, so every command the line chains
        // needs a rule of its own: `cat a | head` has one for each, `git status; touch x` does
        // not. A line that substitutes or redirects into a file cannot be split that way
        // (`cat x > build.gradle.kts` lets a vetted read-only program overwrite a file) and falls
        // through to ASK, where the user sees and approves the full line.
        val askRule by lazy {
            compiled[RuleAction.ASK].orEmpty().firstOrNull { cr -> units.any { cr.regex.containsMatchIn(it) } }?.rule
        }
        val parts = CommandLineParts.split(rawCommand)
        val rules = parts.orEmpty().filterNot { CommandPrefixPolicy.isChangeOfFolder(it) }.map { allowRule(it) }
        // A rule that says to ask about a chain (`\| *head`) is about the line, not about one of its
        // commands, so the ALLOW rules of those do not outweigh it.
        if (rules.isNotEmpty() && rules.all { it != null } && (parts == listOf(rawCommand.trim()) || askRule == null)) {
            return MatchResult(RuleAction.ALLOW, rules.first())
        }

        // 3. ASK rules
        askRule?.let { return MatchResult(RuleAction.ASK, it) }

        // 4. Default: ASK
        return MatchResult(RuleAction.ASK, null)
    }

    /**
     * Whether an ASK rule is about how [rawCommand] chains its commands (`\| *head`): it still matches
     * the line without the commands it matches on their own. Approvals of single commands do not
     * answer such a rule.
     */
    fun asksAboutChain(rawCommand: String): Boolean {
        val parts = CommandLineParts.split(rawCommand)?.takeIf { it.size > 1 } ?: return false
        return compiled[RuleAction.ASK].orEmpty().any { cr ->
            val rest = parts.filter { cr.regex.containsMatchIn(it) }.fold(rawCommand) { line, part -> line.replace(part, " ") }
            cr.regex.containsMatchIn(rest)
        }
    }

    /** The ALLOW rule that names [simpleCommand], one part of a line (see [CommandLineParts]). */
    fun allowRule(simpleCommand: String): CommandRule? =
        compiled[RuleAction.ALLOW].orEmpty().firstOrNull { it.regex.matches(simpleCommand) }?.rule
}
