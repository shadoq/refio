package pl.jclab.refio.cli.tui.input

import pl.jclab.refio.cli.tui.state.TuiScreen
import pl.jclab.refio.cli.tui.state.TuiTab

/**
 * Slash commands that do what a key does, so `/model` and Ctrl+O are one action. A prompt template with the
 * same name wins: the command then expands the template as before.
 */
object SlashActions {

    data class Action(val name: String, val description: String, val shortcut: String, val action: TuiAction?)

    /** `/plan` switches straight to PLAN, unlike Shift+Tab which steps through the modes. */
    const val PLAN = "plan"

    val ALL: List<Action> = listOf(
        Action("continue", "Continue the conversation, or a stopped long task with its next round", "^L", TuiAction.ContinueConversation),
        Action("compact", "Summarize the conversation; later turns start from the summary", "^D", TuiAction.SummarizeConversation),
        Action("summarize", "Summarize the conversation; later turns start from the summary", "^D", TuiAction.SummarizeConversation),
        Action("context", "Open the context panel", "F3", TuiAction.SwitchTab(TuiTab.CONTEXT)),
        Action(PLAN, "Switch to PLAN mode", "Shift+Tab", null),
        Action("model", "Choose the model", "^O", TuiAction.SelectModel),
        Action("new", "Start a new session", "^W", TuiAction.NewSession),
        Action("clear", "Start a new session", "^W", TuiAction.NewSession),
        Action("resume", "Open an earlier session", "Alt+H", TuiAction.SwitchScreen(TuiScreen.HISTORY)),
        Action("fork", "Copy this session and continue in the copy", "", TuiAction.ForkSession),
        Action("effort", "Next reasoning effort (off, low, medium, high, xhigh, max)", "^T", TuiAction.ToggleThinking),
        Action("help", "Keys and commands", "F1", TuiAction.SwitchScreen(TuiScreen.HELP)),
        Action("paste-image", "Attach the clipboard image, saved to .refio/images; Alt+V too", "^V", TuiAction.PasteImage),
        Action("config", "Open the settings", "F9", TuiAction.SwitchScreen(TuiScreen.SETTINGS)),
        Action("settings", "Open the settings", "F9", TuiAction.SwitchScreen(TuiScreen.SETTINGS)),
        Action("quit", "Quit Refio", "^Q", TuiAction.Quit),
        Action("exit", "Quit Refio", "^Q", TuiAction.Quit),
    )

    /** Commands that take an argument or print something, handled by the input handler. */
    val COMMANDS: List<Action> = listOf(
        Action("bg", "Queue at HEAD / manage background jobs", "", null),
        Action("jobs", "Queue at HEAD / manage background jobs", "", null),
        Action("mode", "Switch the mode: /mode chat, /mode plan, /mode agent", "Shift+Tab", null),
        Action("status", "Model, mode, tokens, cost and context of this session", "", null),
        Action("cost", "Model, mode, tokens, cost and context of this session", "", null),
        Action("mcp", "Open the MCP server settings", "", null),
        Action("agents", "List the subagents; call one with @name", "", null),
        Action("skills", "List the skills; call one with /name", "", null),
        Action("export", "Write the conversation to a Markdown file: /export [file]", "", null),
        Action("theme", "Colour theme: list, or /theme <name> | next", "", null),
        Action("rag-search", "Search the index and show the matches in the RAG panel: /rag-search <query>", "", null),
        Action("search", "Search earlier sessions of this project: /search <words>; open one with /resume", "", null),
        Action("trust", "Project trust: show the project's commands and ask again; /trust off forgets the answer", "", null),
        Action("rules", "Command rules: /rules, /rules remove N, /rules suggest [apply 1,3], /rules allow|ask|block [add <regex> [-- why] | remove N | reset]", "", null),
    )

    /** Commands that need an argument, so Enter in the list puts them into the prompt instead of running them. */
    private val NEEDS_ARGUMENT = setOf("bg", "mode", "rag-search", "search")

    /** Help rows: names that do the same thing share one row, e.g. `/new /clear`. */
    fun helpRows(): List<Pair<String, String>> = (ALL + COMMANDS)
        .groupBy { it.action ?: it.description }
        .values.map { same ->
            val first = same.first()
            same.joinToString(" ") { "/${it.name}" } to (if (first.shortcut.isEmpty()) first.description else "${first.description} (${first.shortcut})")
        }

    /**
     * Whether Enter on [selected] in the suggestion list runs it at once: an action, or a command that
     * needs no argument. `/mode` goes into the prompt to get its mode; a template of the same name wins.
     */
    fun runsFromList(selected: String, templateNames: Collection<String>): Boolean {
        if (find(selected, templateNames) != null) return true
        val name = selected.removePrefix("/")
        return name !in NEEDS_ARGUMENT && COMMANDS.any { it.name == name } && templateNames.none { it.equals(name, ignoreCase = true) }
    }

    /** Modes `/mode` accepts. */
    val MODES = listOf("chat", "plan", "agent")

    /**
     * The name of an input that looks like a command (`/word` first, letters, digits and dashes) but
     * that no action, command or template knows; null otherwise. A path such as `/home/x` is no command.
     */
    fun unknownCommand(input: String, knownNames: Collection<String>): String? {
        val first = input.trim().substringBefore(' ').substringBefore('\n')
        val name = Regex("^/([A-Za-z][A-Za-z0-9_-]*)$").find(first)?.groupValues?.get(1) ?: return null
        val known = ALL.map { it.name } + COMMANDS.map { it.name } + RESERVED_NAMES + knownNames
        return name.takeIf { n -> known.none { it.equals(n, ignoreCase = true) } }
    }

    /**
     * Names a skill may not take: the actions and the commands handled before templates are expanded.
     */
    val RESERVED_NAMES: List<String> get() =
        ALL.map { it.name } + COMMANDS.map { it.name } + pl.jclab.refio.core.prompts.PromptInputProcessor.CONTROL_COMMANDS + listOf(UNDO, REWIND, CHANGES)

    /** `/memory` prints both memory files with their paths. */
    const val MEMORY = "memory"

    /** `/undo` shows what undoing the last turn that changed files does; `/undo confirm` applies it. */
    const val UNDO = "undo"

    /** `/rewind` opens the screen of the session's turns. */
    const val REWIND = "rewind"

    /** `/changes` opens the screen of what each turn and the whole session did to the files. */
    const val CHANGES = "changes"

    /** The action [input] names, when it is exactly `/name` and no template is called that. */
    fun find(input: String, templateNames: Collection<String>): Action? {
        val trimmed = input.trim()
        if (!trimmed.startsWith("/") || trimmed.any { it.isWhitespace() }) return null
        val name = trimmed.removePrefix("/").lowercase()
        if (templateNames.any { it.equals(name, ignoreCase = true) }) return null
        return ALL.firstOrNull { it.name == name }
    }

    /** Candidates whose name starts with [typed] first, then those that only contain it. */
    fun filter(candidates: List<String>, typed: String): List<String> {
        val query = typed.lowercase()
        val prefix = candidates.filter { it.lowercase().startsWith(query) }
        val inside = candidates.filter { it !in prefix && it.lowercase().contains(query.removePrefix("/")) }
        return prefix + inside
    }
}
