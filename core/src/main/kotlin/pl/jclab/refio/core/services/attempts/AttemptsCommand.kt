package pl.jclab.refio.core.services.attempts

/**
 * The `/attempts` command, parsed the same way for the TUI and the IDE. Any mix of a count, `off`,
 * an isolation and `parallel N`, e.g. `/attempts 3 sequential` or `/attempts worktree parallel 2`.
 */
sealed interface AttemptsCommand {
    object Status : AttemptsCommand
    data class Set(val count: Int?, val isolation: String?, val parallel: Int?) : AttemptsCommand
    data class Invalid(val message: String) : AttemptsCommand

    companion object {
        const val MAX_ATTEMPTS = 8
        const val WORKTREE = "worktree"
        const val SEQUENTIAL = "sequential"

        const val USAGE = "Usage: /attempts <1-$MAX_ATTEMPTS> | /attempts off | /attempts worktree | /attempts sequential | " +
            "/attempts parallel <1-$MAX_ATTEMPTS>, e.g. /attempts 3 worktree"

        private val WHITESPACE = Regex("\\s+")

        /** Null when [input] is not an `/attempts` command, so it goes to the agent as a message. */
        fun parse(input: String): AttemptsCommand? {
            val words = input.trim().split(WHITESPACE)
            if (words.first() != "/attempts") {
                return null
            }
            val args = words.drop(1).map { it.lowercase() }
            if (args.isEmpty()) {
                return Status
            }
            var count: Int? = null
            var isolation: String? = null
            var parallel: Int? = null
            var i = 0
            while (i < args.size) {
                val word = args[i]
                when {
                    word == "off" -> count = 1
                    word == WORKTREE || word == SEQUENTIAL -> isolation = word
                    word == "parallel" -> {
                        parallel = args.getOrNull(i + 1)?.toIntOrNull()?.takeIf { it in 1..MAX_ATTEMPTS }
                            ?: return Invalid("Parallel must be a whole number from 1 to $MAX_ATTEMPTS, for example /attempts parallel 2.")
                        i++
                    }
                    word.toIntOrNull() != null -> count = word.toInt().takeIf { it in 1..MAX_ATTEMPTS }
                        ?: return Invalid("Attempts must be a whole number from 1 to $MAX_ATTEMPTS (1 turns them off).")
                    else -> return Invalid(USAGE)
                }
                i++
            }
            return Set(count, isolation, parallel)
        }
    }
}
