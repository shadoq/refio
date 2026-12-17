package pl.jclab.refio.core.security

/**
 * Takes variables named like secrets out of the environment of a process the model starts
 * (`run_terminal_command`, `run_process_background`, `run_code`).
 *
 * Such a process inherits everything Refio was started with, API keys included. Removing them
 * narrows an accidental leak: a command the model was talked into cannot print or send them. It
 * is not a sandbox, the process can still read files the user can read. The user's own hooks and
 * MCP servers do not go through this filter: they are the user's tools and get what was
 * configured for them.
 *
 * @param passthrough names the user wants kept anyway (`tools.env_passthrough`), read on every
 *        call so run-scope overrides apply.
 */
class ChildEnvironment(
    private val passthrough: () -> Collection<String> = { emptyList() },
) {

    /**
     * Removes secret-looking variables from [environment] in place.
     *
     * @return the removed names, sorted, so a caller can say which were taken out (never values).
     */
    fun scrub(environment: MutableMap<String, String>): List<String> {
        val kept = passthrough().map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        val removed = environment.keys
            .filter { looksLikeSecret(it) && it.uppercase() !in kept }
            .sorted()
        removed.forEach { environment.remove(it) }
        return removed
    }

    companion object {
        private val SECRET_SUFFIXES = listOf(
            "_API_KEY", "_APIKEY", "_TOKEN", "_ACCESS_KEY", "_PRIVATE_KEY", "_CREDENTIALS", "_PASSWD",
        )

        private val SECRET_PARTS = listOf("SECRET", "PASSWORD")

        /** Names that do not follow the patterns above but are known to hold keys. */
        private val KNOWN_SECRET_NAMES = setOf(
            "OPENAI_API_KEY", "ANTHROPIC_API_KEY", "GEMINI_API_KEY", "GOOGLE_API_KEY", "OPENROUTER_API_KEY",
            "ZAI_API_KEY", "LM_STUDIO_API_KEY", "CUSTOM_OPENAI_API_KEY", "GITHUB_TOKEN", "GH_TOKEN",
            "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN",
        )

        /** Whether [name] looks like it holds a secret. Case does not matter (Windows ignores it). */
        fun looksLikeSecret(name: String): Boolean {
            val upper = name.uppercase()
            return upper in KNOWN_SECRET_NAMES ||
                SECRET_SUFFIXES.any { upper.endsWith(it) } ||
                SECRET_PARTS.any { upper.contains(it) }
        }
    }
}
