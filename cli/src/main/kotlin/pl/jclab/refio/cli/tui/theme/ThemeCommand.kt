package pl.jclab.refio.cli.tui.theme

/** What `/theme [argument]` does, decided without touching the config: switch to a theme or say something. */
object ThemeCommand {

    sealed interface Outcome {
        data class Switch(val theme: ThemePalette) : Outcome
        data class Say(val text: String) : Outcome
    }

    fun resolve(argument: String, currentName: String?): Outcome {
        val current = ThemePalette.byName(currentName)
        val arg = argument.trim()
        return when {
            arg.isEmpty() -> Outcome.Say(list(current))
            arg.equals("next", ignoreCase = true) || arg.equals("prev", ignoreCase = true) -> {
                val step = if (arg.equals("next", ignoreCase = true)) 1 else -1
                val all = ThemePalette.ALL
                Outcome.Switch(all[(all.indexOf(current) + step).mod(all.size)])
            }
            else -> ThemePalette.find(arg)?.let { Outcome.Switch(it) }
                ?: Outcome.Say("No theme \"$arg\". Themes: ${ThemePalette.NAMES.joinToString(", ")}")
        }
    }

    private fun list(current: ThemePalette): String = buildString {
        appendLine("Themes (/theme <name>, /theme next, or Settings > Theme):")
        val width = ThemePalette.NAMES.maxOf { it.length }
        ThemePalette.ALL.forEach { theme ->
            val mark = if (theme === current) "*" else " "
            appendLine(" $mark ${theme.name.padEnd(width)}  ${theme.description}")
        }
        append("Light themes are for a terminal with a light background.")
    }
}
