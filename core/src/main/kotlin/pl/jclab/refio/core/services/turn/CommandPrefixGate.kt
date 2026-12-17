package pl.jclab.refio.core.services.turn

import pl.jclab.refio.core.tools.security.CommandRuleMatcher

/**
 * The command prefixes approved for one project, as [ToolApprovalService] uses them: which prefix
 * lets a command through, which prefix to offer for a command, and saving a newly approved one.
 */
interface CommandPrefixGate {
    /** The approved prefix that covers [command], or null when it has to be asked about. */
    fun approvingPrefix(command: String): List<String>?

    /** The prefix to offer for [command] in the prompt, or null when none can be offered safely. */
    fun derivePrefix(command: String): List<String>?

    /** Saves [prefix] for the project; false when it is not allowed or there is no project. */
    fun addApprovedPrefix(prefix: List<String>): Boolean

    /** The BLOCK rules (built-in and the user's) a covered command must not match. */
    fun blockMatcher(): CommandRuleMatcher

    /**
     * BLOCK, ALLOW and ASK rules together, as [CommandRuleApproval] reads them to decide whether a
     * command asks; null when the rules do not change the tool's level.
     */
    fun decisionMatcher(): CommandRuleMatcher? = null
}
