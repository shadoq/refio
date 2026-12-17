package pl.jclab.refio.core.services.turn

import pl.jclab.refio.core.services.PermissionLevel
import pl.jclab.refio.core.tools.security.CommandPrefixPolicy
import pl.jclab.refio.core.tools.security.CommandRuleMatcher
import pl.jclab.refio.core.tools.security.RepositoryGitConfig
import pl.jclab.refio.core.tools.security.RuleAction

/**
 * How the command rules change the level of one terminal command call:
 *
 * - an ASK rule (`sudo`, `ssh`, `docker`, ...) makes the call ask even when the tool is ON;
 * - an ALLOW rule lets a call run without asking when the tool is ASK, but only if the line also
 *   passes [CommandPrefixPolicy.runsWithoutAsking] and standing approvals apply (they do not under
 *   the headless `--auto-approve` pattern, which decides alone);
 * - a git command runs without asking only while the project's repository names no program in its
 *   own settings ([RepositoryGitConfig]), since `git status` would run it;
 * - BLOCK is left to the tool, which refuses the call whatever the level;
 * - OFF and every other tool keep their level.
 */
object CommandRuleApproval {

    fun level(
        level: PermissionLevel,
        toolName: String,
        arguments: Map<String, Any?>,
        matcher: CommandRuleMatcher?,
        allowRulesApply: Boolean,
        windows: Boolean? = null,
        /** The folder the command runs in; paths of the command are resolved against it. */
        projectRoot: java.nio.file.Path? = null,
    ): PermissionLevel {
        if (matcher == null || level == PermissionLevel.OFF || toolName !in CommandPrefixPolicy.COMMAND_TOOLS) return level
        val command = (arguments["command"] as? String)?.takeIf { it.isNotBlank() } ?: return level
        val match = matcher.match(command)
        return when (match.action) {
            RuleAction.ASK -> if (match.matchedRule != null) PermissionLevel.ASK else level
            RuleAction.ALLOW -> {
                val safe = if (windows == null) CommandPrefixPolicy.runsWithoutAsking(command, projectRoot = projectRoot)
                else CommandPrefixPolicy.runsWithoutAsking(command, windows, projectRoot)
                if (level == PermissionLevel.ASK && allowRulesApply && safe && !RepositoryGitConfig.gitCommandRunsRepositoryPrograms(command, projectRoot)) {
                    PermissionLevel.ON
                } else {
                    level
                }
            }
            RuleAction.BLOCK -> level
        }
    }
}
