package pl.jclab.refio.cli.tui.input

import pl.jclab.refio.core.tools.security.RuleAction

/**
 * `/rules allow|ask|block ...`: the command rule lists, as typed in the TUI.
 *
 * - `/rules allow` lists the rules in force, numbered;
 * - `/rules allow add <regex> [-- description]` adds one (a regex may contain spaces);
 * - `/rules allow remove N` removes one;
 * - `/rules allow reset` goes back to the built-in list (ALLOW and ASK only; the BLOCK list holds
 *   only the user's own rules, the built-in ones always apply).
 */
sealed class RuleListCommand {
    abstract val action: RuleAction

    data class Show(override val action: RuleAction) : RuleListCommand()
    data class Add(override val action: RuleAction, val pattern: String, val description: String) : RuleListCommand()
    data class Remove(override val action: RuleAction, val number: Int) : RuleListCommand()
    data class Reset(override val action: RuleAction) : RuleListCommand()

    companion object {
        const val USAGE = "Usage: /rules allow|ask|block, /rules allow|ask|block add <regex> [-- description], " +
            "/rules allow|ask|block remove N, /rules allow|ask reset"

        private val LISTS = mapOf("allow" to RuleAction.ALLOW, "ask" to RuleAction.ASK, "block" to RuleAction.BLOCK)

        /** True when [arg] names one of the lists, so `/rules` should hand it here. */
        fun isFor(arg: String): Boolean = arg.trim().substringBefore(' ').lowercase() in LISTS

        /** The command, or null when [arg] does not follow [USAGE]. */
        fun parse(arg: String): RuleListCommand? {
            val trimmed = arg.trim()
            val action = LISTS[trimmed.substringBefore(' ').lowercase()] ?: return null
            val rest = trimmed.substringAfter(' ', "").trim()
            if (rest.isEmpty()) return Show(action)
            val verb = rest.substringBefore(' ').lowercase()
            val value = rest.substringAfter(' ', "").trim()
            return when (verb) {
                "add" -> {
                    val pattern = value.substringBefore(" -- ").trim()
                    val description = if (value.contains(" -- ")) value.substringAfter(" -- ").trim() else ""
                    if (pattern.isEmpty()) null else Add(action, pattern, description)
                }
                "remove" -> value.toIntOrNull()?.takeIf { it >= 1 && !value.contains(' ') }?.let { Remove(action, it) }
                "reset" -> if (value.isEmpty() && action != RuleAction.BLOCK) Reset(action) else null
                else -> null
            }
        }
    }
}
