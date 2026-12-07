package pl.jclab.refio.core.prompts

/**
 * Rules shared by the two meanings of `@` in a prompt: a context reference (`@file:a.kt`, `@diff`) and a
 * subagent call (`@reviewer ...` at the start of the message).
 */
object ContextMentions {

    /**
     * Words a context reference uses, in the core and in the IDE. A subagent may not take one of them, so
     * `@file ...` or `@diff` never means two things.
     */
    val RESERVED_NAMES: Set<String> = setOf(
        "file", "folder", "image", "docs", "open", "open_files", "open_file", "rules", "selection",
        "codebase", "diff", "grep", "clipboard", "url", "commit",
        "current", "problems", "recent", "terminal",
    )

    fun isReserved(name: String): Boolean = name.lowercase() in RESERVED_NAMES

    private val FENCED_BLOCK = Regex("""(```|~~~)[\s\S]*?(\1|\z)""")
    private val INLINE_CODE = Regex("""`[^`\n]*`""")

    /**
     * [text] with code blocks and inline code blanked out, so pasted code such as the Kotlin annotation
     * `@file:JvmName("X")` or `@Test` is not read as a mention. An unclosed block runs to the end.
     */
    fun outsideCode(text: String): String =
        INLINE_CODE.replace(FENCED_BLOCK.replace(text, " "), " ")
}
