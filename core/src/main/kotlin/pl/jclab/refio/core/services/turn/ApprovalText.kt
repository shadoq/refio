package pl.jclab.refio.core.services.turn

/**
 * The text of a tool call as a person reads it before approving: every argument, in full, with the
 * characters that would hide or reorder a part of it shown as codes. Every interface that asks uses
 * this one form, so none of them can show less than what will run.
 */
object ApprovalText {

    /** `name: value` for every argument, each starting on its own line. */
    fun arguments(arguments: Map<String, Any>): String =
        arguments.entries.joinToString("\n") { (name, value) -> visible("$name: $value") }

    /**
     * [text] with control characters (a terminal obeys them), text-direction marks and invisible
     * characters written as codes (`\u001b`). Line breaks and tabs stay.
     */
    fun visible(text: String): String {
        val normalized = text.replace("\r\n", "\n")
        val out = StringBuilder(normalized.length)
        normalized.codePoints().forEach { c ->
            when {
                c == '\n'.code || c == '\t'.code || !isHidden(c) -> out.appendCodePoint(c)
                c > 0xFFFF -> out.append("\\u{%x}".format(c))
                else -> out.append("\\u%04x".format(c))
            }
        }
        return out.toString()
    }

    private fun isHidden(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
        Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE -> true
        else -> false
    }
}
