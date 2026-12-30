package pl.jclab.refio.core.services.turn

import pl.jclab.refio.core.tools.security.RepositoryGitConfig
import pl.jclab.refio.core.tools.security.ShellCommandAnalyzer

/**
 * Pure decision for the headless `--auto-approve <regex>` flow.
 *
 * A regex match approves the tool call; anything else is denied immediately (fail-closed) so a
 * headless run never blocks on the 5-minute approval timeout. The wiring that subscribes to
 * [ToolApprovalService.pendingRequests] and applies these decisions lives in the CLI
 * (`AutoApproveListener`); only TUI/interactive runs ever ask a human.
 *
 * A denial is [ToolApprovalService.ApprovalDecision.NotPermitted], never `Rejected`: the gate is
 * refusing one call, not relaying a human's decision to stop the turn. An approval is
 * [ToolApprovalService.ApprovalDecision.ApprovedByRule]: no person looked at the call, so it is not
 * recorded as a person's approval.
 *
 * The regex has to match from the program name on, and need not reach the end: `^git status` and
 * `git status` both approve `git status -s`. It says nothing about the rest of the line while the
 * shell runs all of it, so checking the line as a whole would approve a second, unvetted command
 * riding along: `^git status` must not approve `git status && python3 exfil.py`.
 *
 * The rule is therefore "every command the shell would run has to match", not "no chaining".
 * Rejecting chained lines outright looked safe but broke ordinary work: a model verifying its own
 * output with `python3 app.py add x && python3 app.py list` had both halves covered by the regex
 * and was refused anyway. Each unit reported by [ShellCommandAnalyzer.unitsToApprove] (every
 * chained segment, command substitutions, and the payload of wrappers such as `sh -c`) is
 * matched separately, so the approved set is what actually executes.
 *
 * Redirection is not a unit boundary: `python3 app.py > out.txt` runs exactly the program the regex
 * vetted. That is a deliberately narrower test than the one `CommandRuleMatcher` applies before an
 * automatic ALLOW, because the approval prompt shows the full command line to a human anyway.
 */
object AutoApprover {

    /** How an approval by the `--auto-approve` pattern is named in the decision. */
    const val RULE = "auto-approve"

    /** The text matched against the regex: the command argument if present, else a best-effort fallback. */
    fun candidateText(toolName: String, arguments: Map<String, Any>): String =
        commandArgument(arguments)
            ?: arguments.values.joinToString(" ") { it.toString() }.ifBlank { toolName }

    fun decide(
        toolName: String,
        arguments: Map<String, Any>,
        autoApprove: Regex,
        projectRoot: java.nio.file.Path? = null,
    ): ToolApprovalService.ApprovalDecision {
        // Only a real command argument is split into units. The fallback text is a dump of whatever
        // a non-command tool was handed (file content, URLs, JSON), where `;` and `|` are ordinary
        // data and splitting on them would invent commands nobody is going to run.
        val command = commandArgument(arguments)
        if (command != null) {
            val toApprove = ShellCommandAnalyzer.unitsToApprove(command)
                ?: return ToolApprovalService.ApprovalDecision.NotPermitted(
                    "auto-approve: the line has too many or too deeply nested commands to check each of them; run them separately"
                )
            val programs = toApprove.commands.filterNot { isNotAProgram(it) }
            if (programs.isEmpty() && command.any { it.isLetter() } && command.trimStart().first() !in "<>") {
                return ToolApprovalService.ApprovalDecision.NotPermitted("auto-approve: no command found in '$command'")
            }
            val unapproved = programs
                .firstOrNull { !approvesFromProgram(autoApprove, it) }
                ?: toApprove.asTyped.firstOrNull { !autoApprove.containsMatchIn(it) }
            // The pattern vets the command line, not what git reads from the repository: a setting
            // or hook the model wrote there would run under a `git status` the pattern approves.
            if (unapproved == null && RepositoryGitConfig.gitCommandRunsRepositoryPrograms(command, projectRoot)) {
                return ToolApprovalService.ApprovalDecision.NotPermitted(
                    "auto-approve: the git repository of the project has hooks or settings that run a program, so '$command' needs a person's approval"
                )
            }
            return if (unapproved == null) {
                ToolApprovalService.ApprovalDecision.ApprovedByRule(RULE)
            } else {
                ToolApprovalService.ApprovalDecision.NotPermitted(
                    "auto-approve: '$unapproved' did not match /${autoApprove.pattern}/"
                )
            }
        }

        val text = candidateText(toolName, arguments)
        return if (autoApprove.containsMatchIn(text)) {
            ToolApprovalService.ApprovalDecision.ApprovedByRule(RULE)
        } else {
            ToolApprovalService.ApprovalDecision.NotPermitted(
                "auto-approve: '$text' did not match /${autoApprove.pattern}/"
            )
        }
    }

    /**
     * The regex has to match the command as typed, and from its program on: a word it approves
     * vouches for nothing when it is only an argument (`curl https://x python3`). The program may be
     * typed with its folder where the regex leaves room for one: `git status` approves
     * `./git status`, `^git status` does not.
     */
    private fun approvesFromProgram(autoApprove: Regex, unit: String): Boolean {
        if (!autoApprove.containsMatchIn(unit)) return false
        if (autoApprove.matchesAt(ShellCommandAnalyzer.withBareProgram(unit), 0)) return true
        val program = unit.takeWhile { !it.isWhitespace() }
        // Quotes or escapes in the name hide which program it is; then only the resolved name counts.
        if (program.any { it in "'\"\\" }) return false
        // The match has to reach the name itself: `node-x/curl` is not `node`.
        val matched = autoApprove.matchAt(unit, 0) ?: return false
        return matched.value.length > program.lastIndexOf('/')
    }

    private fun commandArgument(arguments: Map<String, Any>): String? =
        (arguments["command"] ?: arguments["cmd"])?.toString()

    /**
     * Filters the units that are not a program invocation at all, so their text is never held
     * against the approval regex.
     *
     * Two shapes show up. A redirection keeps its operator, because the block rules anchor on `>`,
     * which leaves units like `> out.txt`. And a file-descriptor redirect is split twice - `2>&1`
     * breaks at `>` and again at `&` - leaving a bare `1`. Rejecting either would refuse every
     * ordinary build-and-capture command; `2>&1` alone cost a scenario its turn.
     *
     * The letter test is what separates them from real commands: a program name has letters in it,
     * a descriptor or an operator does not. `[ -f x ]` is the shell's own test of one plain
     * name; other tests can run code (`[[ 'a[$(cmd)]' -eq 0 ]]`) and are held against the regex.
     */
    private fun isNotAProgram(unit: String): Boolean {
        val trimmed = unit.trimStart()
        if (trimmed.startsWith(">") || trimmed.startsWith("<")) {
            return true
        }
        return trimmed.none { it.isLetter() } || TEST_OF_A_NAME.matches(trimmed.trimEnd())
    }

    private val TEST_OF_A_NAME = Regex("""\[\[? +(?:! +)?-[a-zA-Z] +(?:[\w./-]+|"[\w./ -]+") +]]?""")
}
