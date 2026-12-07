package pl.jclab.refio.cli.tui.components

import pl.jclab.refio.api.models.SlashPrompt
import pl.jclab.refio.core.prompts.PromptInputProcessor
import pl.jclab.refio.cli.tui.input.SlashActions
import pl.jclab.refio.cli.tui.rendering.Frame
import pl.jclab.refio.cli.tui.rendering.FrameState
import pl.jclab.refio.cli.tui.rendering.TextFit
import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.cli.tui.theme.Glyphs
import pl.jclab.refio.cli.tui.theme.Theme
import pl.jclab.refio.cli.tui.theme.ThemeColor

/**
 * Suggestions for `/` and `@` in a frame above the prompt: name, what it does and its key on the left;
 * on a wide enough chat the selected entry is explained on the right.
 */
object CommandPopup {

    data class Entry(val description: String, val shortcut: String?, val kind: String)

    private const val MAX_ROWS = 8
    private const val DETAIL_MIN_WIDTH = 90

    private val TASK_CONTROLS = mapOf(
        "/goal" to "Goal the completion judge checks at the end of a turn",
        "/until" to "Run in rounds until a command exits with 0",
        "/long" to "Long task: on, off, rounds N, hours H",
        "/attempts" to "Independent attempts: N, off, worktree, sequential, parallel N",
        "/undo" to "Undo the last turn that changed files; /undo confirm applies it",
        "/rewind" to "Pick a turn and rewind files, conversation, or both",
        "/changes" to "Diffs of the files each turn and the whole session changed",
    )

    private val CONTEXT_REFERENCES = mapOf(
        "@file:" to "Attach a file's content",
        "@folder:" to "Attach a directory tree",
        "@image:" to "Attach an image (png, jpg, gif, webp)",
        "@selection" to "Attach the editor selection",
        "@current" to "Attach the current file",
        "@open_files" to "Attach the open files",
        "@recent" to "Attach recently edited files",
        "@problems" to "Attach the reported problems",
        "@terminal" to "Attach the terminal output",
        "@diff" to "Attach uncommitted changes",
        "@commit:" to "Attach a commit",
        "@grep:" to "Attach grep results",
        "@codebase:" to "Semantic search in the index (RAG)",
        "@docs:" to "Search indexed documentation",
        "@url:" to "Attach a web page",
    )

    @Volatile
    private var templates: Map<String, SlashPrompt> =
        runCatching { SlashPrompt.BUILTINS.associateBy { "/${it.name}" } }.getOrDefault(emptyMap())

    /** The prompt templates and skills the session currently offers, so their descriptions show. */
    fun updateTemplates(prompts: List<SlashPrompt>) {
        templates = prompts.associateBy { "/${it.name}" }
    }

    fun describe(candidate: String): Entry {
        SlashActions.ALL.firstOrNull { "/${it.name}" == candidate }?.let {
            return Entry(it.description, it.shortcut.ifEmpty { null }, "action")
        }
        SlashActions.COMMANDS.firstOrNull { "/${it.name}" == candidate }?.let {
            return Entry(it.description, it.shortcut.ifEmpty { null }, "command")
        }
        TASK_CONTROLS[candidate]?.let { return Entry(it, null, "long task") }
        if (candidate == "/${SlashActions.MEMORY}") return Entry("Show the memory files and their paths", null, "memory")
        templates[candidate]?.let { return Entry(it.description, null, if (it.category == PromptInputProcessor.SKILL_CATEGORY) "skill" else "prompt template") }
        CONTEXT_REFERENCES[candidate]?.let { return Entry(it, null, "context") }
        if (candidate.startsWith("@file:") || candidate.startsWith("@folder:") || candidate.startsWith("@image:")) return Entry(candidate.substringAfter(':'), null, "context")
        // Context references are all listed above; any other `@name` is an agent or a subagent.
        if (candidate.startsWith("@")) return Entry("Run the ${candidate.removePrefix("@")} subagent with the rest of the message", null, "subagent")
        return Entry("", null, "")
    }

    fun render(state: TuiState, width: Int, theme: Theme, glyphs: Glyphs): List<String> {
        val candidates = state.autocompleteCandidates
        if (candidates.isEmpty()) return emptyList()
        val frame = Frame(theme, glyphs)
        val rows = MAX_ROWS.coerceAtMost(candidates.size)
        val inner = frame.innerSize(width, rows + 2).first
        val selected = state.autocompleteSelectedIndex.coerceIn(0, candidates.lastIndex)
        val start = (selected - rows + 1).coerceAtLeast(0)
        val withDetail = inner >= DETAIL_MIN_WIDTH
        val listWidth = if (withDetail) inner * 55 / 100 else inner
        val nameWidth = candidates.maxOf { it.length }.coerceAtMost(listWidth / 2).coerceAtLeast(4)
        // In the `@` list a tag at the end of each row says whether the entry attaches context or runs an agent.
        val tagged = candidates.first().startsWith("@")

        val list = (start until (start + rows).coerceAtMost(candidates.size)).map { i ->
            val entry = describe(candidates[i])
            val isSelected = i == selected
            val marker = if (isSelected) theme.style(glyphs.selectionBar, fg = ThemeColor.ACCENT) else " "
            val shortcut = entry.shortcut.orEmpty()
            val tag = if (tagged) tagOf(entry) else null
            val descWidth = (listWidth - 2 - nameWidth - 2 - (if (shortcut.isNotEmpty()) shortcut.length + 1 else 0) - (if (tag != null) TAG_WIDTH + 1 else 0)).coerceAtLeast(0)
            val name = TuiRenderBuffer.fitToWidth(TextFit.truncateEnd(candidates[i], nameWidth, glyphs.ellipsis), nameWidth)
            val desc = TuiRenderBuffer.fitToWidth(TextFit.truncateEnd(entry.description, descWidth, glyphs.ellipsis), descWidth)
            val nameColour = when {
                isSelected -> ThemeColor.ACCENT
                tag?.second == ThemeColor.VIOLET -> ThemeColor.VIOLET
                else -> ThemeColor.TEXT
            }
            marker + " " + theme.style(name, fg = nameColour, bold = isSelected) + "  " +
                theme.style(desc, fg = ThemeColor.DIM) + (if (shortcut.isNotEmpty()) " " + theme.style(shortcut, fg = ThemeColor.ACCENT) else "") +
                (tag?.let { (text, colour) -> " " + theme.style(text.padStart(TAG_WIDTH), fg = colour) } ?: "")
        }
        val body = if (!withDetail) list else {
            val detail = detailLines(candidates[selected], inner - listWidth - 3, theme)
            list.indices.union(detail.indices).sorted().map { r ->
                TuiRenderBuffer.fitToWidth(list.getOrElse(r) { "" }, listWidth) + " " + theme.style(glyphs.vertical, fg = ThemeColor.FRAME) + " " + detail.getOrElse(r) { "" }
            }
        }
        val title = when (candidates.first().firstOrNull()) {
            '/' -> "commands"
            else -> "context and subagents"
        }
        return frame.render(width, body.size + 2, title, "↑↓ select · Tab complete · Enter run · Esc close", FrameState.POPUP, body)
    }

    private const val TAG_WIDTH = 7

    /** `context` for a context reference, `agent` for a subagent or an agent of the session. */
    private fun tagOf(entry: Entry): Pair<String, ThemeColor>? = when (entry.kind) {
        "context" -> "context" to ThemeColor.TEAL
        "subagent" -> "agent" to ThemeColor.VIOLET
        else -> null
    }

    private fun detailLines(candidate: String, width: Int, theme: Theme): List<String> {
        val entry = describe(candidate)
        val lines = mutableListOf(theme.style(TextFit.truncateEnd(candidate, width), fg = ThemeColor.TEXT, bold = true))
        lines += TextFit.wrapWords(entry.description, width).take(3).map { theme.style(it, fg = ThemeColor.TEXT) }
        val note = when {
            entry.shortcut != null -> "Same as ${entry.shortcut}."
            entry.kind.isNotEmpty() -> entry.kind.replaceFirstChar { it.uppercase() } + "."
            else -> null
        }
        note?.let { lines += theme.style(TextFit.truncateEnd(it, width), fg = ThemeColor.DIM) }
        return lines
    }
}
