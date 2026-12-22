package pl.jclab.refio.core.services

import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.security.SecureLogger
import pl.jclab.refio.core.services.turn.TurnJsonUtils
import pl.jclab.refio.core.tools.security.CommandPrefixPolicy
import pl.jclab.refio.core.tools.security.CommandRuleMatcher

/**
 * Proposes command prefixes from the terminal commands a person approved in a project.
 *
 * Only calls recorded as approved by a person count: a call let through by session trust, an
 * approved prefix or `--auto-approve` is recorded as approved by a rule and is not a decision
 * anyone made. Each command goes through [CommandPrefixPolicy.derive], so a proposal is never
 * wider than what the approval prompt itself would offer. A prefix is proposed after
 * [MIN_APPROVALS] approvals within [WINDOW_DAYS] days, at most [MAX_SUGGESTIONS] of them, and
 * never when it is already approved. The examples shown with it are masked; a prefix that masking
 * would change is not proposed, since it would show something other than what is saved.
 */
class CommandRuleSuggester(
    private val subtaskRepository: SubtaskRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {

    data class Suggestion(
        val prefix: List<String>,
        /** How many approvals by a person it stands for. */
        val count: Int,
        /** Up to [MAX_EXAMPLES] of the approved commands, masked. */
        val examples: List<String>,
    )

    fun suggest(projectId: String, approved: List<List<String>>, blockMatcher: CommandRuleMatcher): List<Suggestion> {
        val since = now() - WINDOW_DAYS * DAY_MS
        val commands = subtaskRepository.findPersonApprovedParams(projectId, COMMAND_KINDS, since, MAX_SCANNED)
            .mapNotNull { (TurnJsonUtils.parseJsonToMap(it)["command"] as? String)?.takeIf { c -> c.isNotBlank() } }

        val byPrefix = LinkedHashMap<List<String>, MutableList<String>>()
        for (command in commands) {
            if (CommandPrefixPolicy.matches(command, approved, blockMatcher)) continue
            val prefix = CommandPrefixPolicy.derive(command, blockMatcher) ?: continue
            if (prefix in approved) continue
            val shown = CommandPrefixPolicy.display(prefix)
            if (SecureLogger.redact(shown) != shown) continue
            byPrefix.getOrPut(prefix) { mutableListOf() } += command
        }

        return byPrefix.entries
            .filter { it.value.size >= MIN_APPROVALS }
            .sortedWith(compareByDescending<Map.Entry<List<String>, MutableList<String>>> { it.value.size }.thenBy { CommandPrefixPolicy.display(it.key) })
            .take(MAX_SUGGESTIONS)
            .map { (prefix, list) ->
                Suggestion(
                    prefix = prefix,
                    count = list.size,
                    examples = list.distinct().take(MAX_EXAMPLES).map { SecureLogger.redact(it).take(MAX_EXAMPLE_CHARS) },
                )
            }
    }

    companion object {
        const val MIN_APPROVALS = 3
        const val WINDOW_DAYS = 90L
        const val MAX_SUGGESTIONS = 20
        const val MAX_EXAMPLES = 3
        private const val MAX_EXAMPLE_CHARS = 200
        private const val MAX_SCANNED = 5000
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private val COMMAND_KINDS = setOf(SubtaskKind.RUN_TERMINAL_COMMAND, SubtaskKind.RUN_PROCESS_BACKGROUND)
    }
}
