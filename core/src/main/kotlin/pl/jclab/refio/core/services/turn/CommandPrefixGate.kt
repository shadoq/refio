package pl.jclab.refio.core.services.turn

import pl.jclab.refio.core.tools.security.CommandRuleMatcher

/**
 * The command prefixes approved for one project, as [ToolApprovalService] uses them: which prefix
 * lets a command through, which prefix to offer for a command, and saving a newly approved one.
 */
interface CommandPrefixGate {
    /** The approved prefix that covers [command], or null when it has to be asked about. */
    fun approvingPrefix(command: String): List<String>?

    /**
     * [approvingPrefix] for a command run in [projectRoot], where a chain may also use the prefixes
     * [trusted] in this session and the commands an ALLOW rule names.
     */
    fun approvingPrefix(command: String, projectRoot: java.nio.file.Path?, trusted: List<List<String>>): List<String>? =
        approvingPrefix(command)

    /** The prefix to offer for [command] in the prompt, or null when none can be offered safely. */
    fun derivePrefix(command: String): List<String>?

    /** [derivePrefix] for a command run in [projectRoot], given the prefixes [trusted] in this session. */
    fun derivePrefix(command: String, projectRoot: java.nio.file.Path?, trusted: List<List<String>>): List<String>? = derivePrefix(command)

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
