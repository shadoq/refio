package pl.jclab.refio.core.tools.check

import org.treesitter.TSLanguage
import org.treesitter.TSNode
import org.treesitter.TSParser
import org.treesitter.TreeSitterC
import org.treesitter.TreeSitterCpp
import org.treesitter.TreeSitterCss
import org.treesitter.TreeSitterGo
import org.treesitter.TreeSitterHtml
import org.treesitter.TreeSitterJava
import org.treesitter.TreeSitterJavascript
import org.treesitter.TreeSitterPython
import org.treesitter.TreeSitterRust
import org.treesitter.TreeSitterTypescript
import pl.jclab.refio.core.logging.dualLogger

private val logger = dualLogger("SyntaxChecker")

/**
 * In-process syntax check with tree-sitter: no compiler, interpreter or network needed.
 *
 * Only syntax: a misspelt function name or a type error parses fine and is left to the browser
 * and compiler steps. Kotlin is not covered: its grammar rejects valid code (`fun interface`,
 * `open.clear()`) in about 4.5% of this repository's own files, and a false error sends the model
 * into rewriting correct code.
 */
class SyntaxChecker {

    enum class Grammar(val displayName: String, val create: () -> TSLanguage, val note: String? = null) {
        JAVASCRIPT("JavaScript", { TreeSitterJavascript() }),
        TYPESCRIPT("TypeScript", { TreeSitterTypescript() }),
        CSS("CSS", { TreeSitterCss() }),
        HTML("HTML", { TreeSitterHtml() }),
        JAVA("Java", { TreeSitterJava() }),
        C("C", { TreeSitterC() }, MACRO_NOTE),
        CPP("C++", { TreeSitterCpp() }, MACRO_NOTE),
        RUST("Rust", { TreeSitterRust() }),
        GO("Go", { TreeSitterGo() }),
        PYTHON("Python", { TreeSitterPython() }),
    }

    /**
     * Checks [source] of the file [displayPath]. NOT_CHECKED when the extension has no grammar
     * or the native parser cannot load on this platform.
     */
    fun check(displayPath: String, source: String): CheckStepResult {
        val grammar = grammarFor(displayPath)
            ?: return CheckStepResult.notChecked(STEP, listOf(displayPath), "no syntax parser for this file type")
        return try {
            val problems = if (grammar == Grammar.HTML) {
                checkHtml(displayPath, source)
            } else {
                parseProblems(grammar, displayPath, source, lineOffset = 0, columnOffset = 0)
            }
            CheckStepResult.of(STEP, listOf(displayPath), problems, note = grammar.note.takeIf { problems.isNotEmpty() })
        } catch (e: Throwable) {
            // UnsatisfiedLinkError on a platform without a bundled native library (e.g. Windows on ARM).
            logger.warn { "[CHECK] syntax parser unavailable for $displayPath: ${e.javaClass.simpleName}: ${e.message}" }
            CheckStepResult.notChecked(STEP, listOf(displayPath), "syntax parser unavailable on this platform (${e.javaClass.simpleName})")
        }
    }

    /** The page itself, then each inline `<script>` and `<style>` with its own grammar, in page line numbers. */
    private fun checkHtml(displayPath: String, source: String): List<CodeProblem> {
        val problems = mutableListOf<CodeProblem>()
        val lines = source.lines()
        TSParser().use { parser ->
            parser.setLanguage(Grammar.HTML.create())
            val root = parser.parseString(null, source).rootNode
            collectProblems(root, displayPath, lines, 0, 0, problems)
            embeddedBlocks(root, source).forEach { block ->
                problems += parseProblems(block.grammar, displayPath, block.text, block.startRow, block.startColumn)
            }
        }
        return problems.distinct().take(MAX_PROBLEMS_PER_FILE)
    }

    private data class EmbeddedBlock(val grammar: Grammar, val text: String, val startRow: Int, val startColumn: Int)

    private fun embeddedBlocks(root: TSNode, source: String): List<EmbeddedBlock> {
        val utf8 = source.toByteArray(Charsets.UTF_8)
        val blocks = mutableListOf<EmbeddedBlock>()
        fun text(node: TSNode) = String(utf8, node.startByte, node.endByte - node.startByte, Charsets.UTF_8)
        fun visit(node: TSNode) {
            val grammar = when (node.type) {
                "script_element" -> scriptGrammar(node, ::text)
                "style_element" -> Grammar.CSS
                else -> null
            }
            if (grammar != null) {
                children(node).firstOrNull { it.type == "raw_text" }?.let { raw ->
                    val start = raw.startPoint
                    blocks += EmbeddedBlock(grammar, text(raw), start.row, start.column)
                }
                return
            }
            children(node).forEach(::visit)
        }
        visit(root)
        return blocks
    }

    /** JavaScript for classic and module scripts; null for data, templates and shaders. */
    private fun scriptGrammar(script: TSNode, text: (TSNode) -> String): Grammar? {
        val startTag = children(script).firstOrNull { it.type == "start_tag" } ?: return Grammar.JAVASCRIPT
        for (attribute in children(startTag).filter { it.type == "attribute" }) {
            val parts = children(attribute)
            val name = parts.firstOrNull { it.type == "attribute_name" }?.let(text)?.lowercase() ?: continue
            if (name != "type") continue
            val value = parts.firstOrNull { it.type != "attribute_name" && it.type != "=" }
                ?.let(text)?.trim('"', '\'', ' ')?.lowercase()
                ?: return Grammar.JAVASCRIPT
            return if (value in JS_SCRIPT_TYPES) Grammar.JAVASCRIPT else null
        }
        return Grammar.JAVASCRIPT
    }

    private fun parseProblems(
        grammar: Grammar,
        displayPath: String,
        source: String,
        lineOffset: Int,
        columnOffset: Int,
    ): List<CodeProblem> {
        val problems = mutableListOf<CodeProblem>()
        TSParser().use { parser ->
            parser.setLanguage(grammar.create())
            val root = parser.parseString(null, source).rootNode
            collectProblems(root, displayPath, source.lines(), lineOffset, columnOffset, problems)
        }
        return problems.take(MAX_PROBLEMS_PER_FILE)
    }

    private fun collectProblems(
        node: TSNode,
        displayPath: String,
        lines: List<String>,
        lineOffset: Int,
        columnOffset: Int,
        out: MutableList<CodeProblem>,
    ) {
        if (out.size >= MAX_PROBLEMS_PER_FILE) return
        if (node.isMissing || node.isError) {
            val row = node.startPoint.row
            // Columns from tree-sitter count bytes; for the first line of an embedded block they
            // also need the block's own start column.
            val column = node.startPoint.column + if (row == 0) columnOffset else 0
            val lineText = lines.getOrNull(row)?.trim()?.take(SNIPPET_CHARS).orEmpty()
            val message = if (node.isMissing) {
                "syntax error: missing `${node.type}`" + if (lineText.isNotEmpty()) " near: $lineText" else ""
            } else {
                "syntax error" + if (lineText.isNotEmpty()) " near: $lineText" else ""
            }
            out += CodeProblem(displayPath, row + lineOffset + 1, column + 1, message)
            // Everything inside an ERROR node is the same mistake seen from below.
            if (node.isError) return
        }
        if (!node.hasError()) return
        children(node).forEach { collectProblems(it, displayPath, lines, lineOffset, columnOffset, out) }
    }

    private fun children(node: TSNode): List<TSNode> = (0 until node.childCount).map { node.getChild(it) }

    companion object {
        const val STEP = "syntax"
        private const val MAX_PROBLEMS_PER_FILE = 10
        private const val SNIPPET_CHARS = 80
        private const val MACRO_NOTE =
            "the parser does not expand macros, so heavy macro use can look like a syntax error; the compiler step is authoritative"

        private val JS_SCRIPT_TYPES = setOf(
            "", "module", "text/javascript", "application/javascript", "text/ecmascript",
            "application/ecmascript", "text/jsx", "text/babel",
        )

        private val EXTENSIONS: Map<String, Grammar> = mapOf(
            "js" to Grammar.JAVASCRIPT, "mjs" to Grammar.JAVASCRIPT, "cjs" to Grammar.JAVASCRIPT,
            "jsx" to Grammar.JAVASCRIPT,
            "ts" to Grammar.TYPESCRIPT, "mts" to Grammar.TYPESCRIPT, "cts" to Grammar.TYPESCRIPT,
            "css" to Grammar.CSS,
            "html" to Grammar.HTML, "htm" to Grammar.HTML,
            "java" to Grammar.JAVA,
            "c" to Grammar.C, "h" to Grammar.C,
            "cpp" to Grammar.CPP, "cc" to Grammar.CPP, "cxx" to Grammar.CPP, "hpp" to Grammar.CPP,
            "hh" to Grammar.CPP, "hxx" to Grammar.CPP,
            "rs" to Grammar.RUST,
            "go" to Grammar.GO,
            "py" to Grammar.PYTHON,
        )

        fun grammarFor(path: String): Grammar? =
            EXTENSIONS[path.substringAfterLast('/').substringAfterLast('\\').substringAfterLast('.', "").lowercase()]
    }
}
