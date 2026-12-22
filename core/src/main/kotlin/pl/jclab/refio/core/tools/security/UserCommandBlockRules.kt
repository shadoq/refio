package pl.jclab.refio.core.tools.security

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import pl.jclab.refio.core.security.RegexSafetyValidator

/**
 * The user's own command rules, stored as a JSON list of `{"pattern": "...", "description": "..."}`
 * per action: BLOCK rules add refusals on top of the built-in ones, the ALLOW and ASK lists
 * replace the built-in lists of their action once the user edits them.
 */
object UserCommandBlockRules {

    /**
     * Why [pattern] cannot be a rule (empty, not a valid regular expression, or one that could
     * take very long to match), or null when it can.
     */
    fun problemWith(pattern: String): String? {
        if (pattern.isBlank()) return "The pattern is empty."
        try {
            RegexSafetyValidator.validate(pattern)
        } catch (e: IllegalArgumentException) {
            return e.message ?: "The pattern is not safe to match."
        }
        return try {
            Regex(pattern, RegexOption.IGNORE_CASE)
            null
        } catch (e: IllegalArgumentException) {
            "Not a valid regular expression: ${e.message}"
        }
    }

    /** A rule for [pattern]; throws [IllegalArgumentException] when [problemWith] names a problem. */
    fun rule(pattern: String, description: String, action: RuleAction = RuleAction.BLOCK): CommandRule {
        problemWith(pattern)?.let { throw IllegalArgumentException(it) }
        return CommandRule(pattern.trim(), action, description.trim())
    }

    /**
     * Parses the stored list; null when the text is not a JSON list. An entry whose pattern cannot
     * be a rule is left out and the others still apply: the settings refuse such a pattern before
     * saving, so only a hand-edited value can carry one, and dropping the whole list for it would
     * switch off every other refusal.
     */
    fun parse(raw: String, action: RuleAction = RuleAction.BLOCK): List<CommandRule>? {
        if (raw.isBlank()) return emptyList()
        return try {
            val root = JsonParser.parseString(raw)
            if (!root.isJsonArray) return null
            root.asJsonArray.mapNotNull { item ->
                if (!item.isJsonObject) return@mapNotNull null
                val obj = item.asJsonObject
                val pattern = obj.get("pattern")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                val description = obj.get("description")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (problemWith(pattern) != null) return@mapNotNull null
                CommandRule(pattern.trim(), action, description.trim())
            }
        } catch (_: JsonParseException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    fun serialize(rules: List<CommandRule>, action: RuleAction = RuleAction.BLOCK): String {
        val list = JsonArray()
        rules.filter { it.action == action }.forEach { rule ->
            val obj = JsonObject()
            obj.addProperty("pattern", rule.pattern)
            obj.addProperty("description", rule.description)
            list.add(obj)
        }
        return list.toString()
    }
}
