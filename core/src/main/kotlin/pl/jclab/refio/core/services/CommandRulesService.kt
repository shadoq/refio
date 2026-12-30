package pl.jclab.refio.core.services

import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.ConfigScope
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.turn.CommandPrefixGate
import pl.jclab.refio.core.tools.security.CommandPrefixPolicy
import pl.jclab.refio.core.tools.security.CommandRule
import pl.jclab.refio.core.tools.security.CommandRuleDefaults
import pl.jclab.refio.core.tools.security.CommandRuleMatcher
import pl.jclab.refio.core.tools.security.RuleAction

private val logger = dualLogger("CommandRulesService")

/**
 * The user's own rules for terminal commands in one project: the command prefixes approved for
 * it, the user's BLOCK rules (for every project) and proposals of prefixes from past approvals.
 *
 * Both lists live in the database at APP scope, outside every repository; no config file maps to
 * them, so a cloned project cannot add a prefix. [projectId] keys the prefixes; without a project
 * nothing is approved and nothing can be saved.
 */
class CommandRulesService(
    private val configService: ConfigService,
    private val projectId: String?,
    private val suggester: CommandRuleSuggester? = null,
) : CommandPrefixGate {

    /** The prefixes approved for this project, in the order they were approved. */
    fun approvedPrefixes(): List<List<String>> =
        projectId?.let { configService.getTyped(ConfigKeys.TOOLS_APPROVED_COMMAND_PREFIXES)[it] }.orEmpty()

    override fun approvingPrefix(command: String): List<String>? =
        CommandPrefixPolicy.matchingPrefix(command, approvedPrefixes(), blockMatcher())

    override fun approvingPrefix(command: String, projectRoot: java.nio.file.Path?, trusted: List<List<String>>): List<String>? =
        CommandPrefixPolicy.matchingPrefix(command, trusted + approvedPrefixes(), blockMatcher(), projectRoot = projectRoot, readOnly = readOnly())

    override fun derivePrefix(command: String): List<String>? = CommandPrefixPolicy.derive(command, blockMatcher())

    override fun derivePrefix(command: String, projectRoot: java.nio.file.Path?, trusted: List<List<String>>): List<String>? =
        CommandPrefixPolicy.derive(
            command, blockMatcher(), projectRoot = projectRoot, approved = trusted + approvedPrefixes(), readOnly = readOnly(),
        )

    /** The commands an ALLOW rule names, as they are now: the user may have edited the list. */
    private fun readOnly(): (String) -> Boolean = decisionMatcher().let { rules -> { part -> rules.allowRule(part) != null } }

    override fun addApprovedPrefix(prefix: List<String>): Boolean {
        val project = projectId ?: return false
        if (!CommandPrefixPolicy.isAllowedPrefix(prefix, blockMatcher())) {
            logger.warn { "Refused to approve command prefix '${CommandPrefixPolicy.display(prefix)}'" }
            return false
        }
        synchronized(WRITE_LOCK) {
            val all = configService.getTyped(ConfigKeys.TOOLS_APPROVED_COMMAND_PREFIXES).toMutableMap()
            val current = all[project].orEmpty()
            if (prefix in current) return true
            all[project] = current + listOf(prefix)
            configService.setTyped(ConfigKeys.TOOLS_APPROVED_COMMAND_PREFIXES, all, ConfigScope.APP)
        }
        logger.info { "Approved command prefix '${CommandPrefixPolicy.display(prefix)}' for project $project" }
        return true
    }

    /** Forgets [prefix] for this project; false when it was not approved. */
    fun removeApprovedPrefix(prefix: List<String>): Boolean {
        val project = projectId ?: return false
        synchronized(WRITE_LOCK) {
            val all = configService.getTyped(ConfigKeys.TOOLS_APPROVED_COMMAND_PREFIXES).toMutableMap()
            val current = all[project].orEmpty()
            if (prefix !in current) return false
            val rest = current - listOf(prefix)
            if (rest.isEmpty()) all.remove(project) else all[project] = rest
            configService.setTyped(ConfigKeys.TOOLS_APPROVED_COMMAND_PREFIXES, all, ConfigScope.APP)
        }
        logger.info { "Removed command prefix '${CommandPrefixPolicy.display(prefix)}' for project $project" }
        return true
    }

    /** The user's own BLOCK rules; they apply in every project, on top of the built-in ones. */
    fun userBlockRules(): List<CommandRule> = configService.getTyped(ConfigKeys.TOOLS_COMMAND_BLOCK_RULES)

    /** Replaces the user's BLOCK rules; a rule with another action is refused. */
    fun setUserBlockRules(rules: List<CommandRule>) {
        require(rules.all { it.action == RuleAction.BLOCK }) { "Only BLOCK rules can be added" }
        configService.setTyped(ConfigKeys.TOOLS_COMMAND_BLOCK_RULES, rules, ConfigScope.APP)
    }

    override fun blockMatcher(): CommandRuleMatcher =
        CommandRuleMatcher(CommandRuleDefaults.BLOCK_RULES) { userBlockRules() }

    /** The ALLOW rules in force: the user's list once edited, the built-in one before. */
    fun allowRules(): List<CommandRule> =
        configService.getTyped(ConfigKeys.TOOLS_COMMAND_ALLOW_RULES) ?: CommandRuleDefaults.ALLOW_RULES

    /** The ASK rules in force: the user's list once edited, the built-in one before. */
    fun askRules(): List<CommandRule> =
        configService.getTyped(ConfigKeys.TOOLS_COMMAND_ASK_RULES) ?: CommandRuleDefaults.ASK_RULES

    /** True while the ALLOW list is the built-in one. */
    fun allowRulesAreDefault(): Boolean = configService.getTyped(ConfigKeys.TOOLS_COMMAND_ALLOW_RULES) == null

    /** True while the ASK list is the built-in one. */
    fun askRulesAreDefault(): Boolean = configService.getTyped(ConfigKeys.TOOLS_COMMAND_ASK_RULES) == null

    /** Replaces the ALLOW list; null goes back to the built-in list. A rule with another action is refused. */
    fun setAllowRules(rules: List<CommandRule>?) {
        require(rules.orEmpty().all { it.action == RuleAction.ALLOW }) { "Only ALLOW rules belong in this list" }
        configService.setTyped(ConfigKeys.TOOLS_COMMAND_ALLOW_RULES, rules, ConfigScope.APP)
    }

    /** Replaces the ASK list; null goes back to the built-in list. A rule with another action is refused. */
    fun setAskRules(rules: List<CommandRule>?) {
        require(rules.orEmpty().all { it.action == RuleAction.ASK }) { "Only ASK rules belong in this list" }
        configService.setTyped(ConfigKeys.TOOLS_COMMAND_ASK_RULES, rules, ConfigScope.APP)
    }

    override fun decisionMatcher(): CommandRuleMatcher =
        CommandRuleMatcher(CommandRuleDefaults.BLOCK_RULES + allowRules() + askRules()) { userBlockRules() }

    /**
     * Prefixes worth approving, from the commands a person approved in this project; nothing is
     * saved until [addApprovedPrefix] is called for a chosen one. Empty without a project.
     */
    fun suggestPrefixes(): List<CommandRuleSuggester.Suggestion> {
        val project = projectId ?: return emptyList()
        return suggester?.suggest(project, approvedPrefixes(), blockMatcher()).orEmpty()
    }

    private companion object {
        /** Read-change-write of the shared value; one process at a time. */
        val WRITE_LOCK = Any()
    }
}
