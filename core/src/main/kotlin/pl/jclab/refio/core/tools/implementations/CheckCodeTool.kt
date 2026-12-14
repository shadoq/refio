package pl.jclab.refio.core.tools.implementations

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult
import pl.jclab.refio.core.tools.check.BrowserPageChecker
import pl.jclab.refio.core.tools.check.CheckStatus
import pl.jclab.refio.core.tools.check.CheckStepResult
import pl.jclab.refio.core.tools.check.SyntaxChecker
import pl.jclab.refio.core.tools.check.ToolchainChecker
import pl.jclab.refio.core.tools.security.FileLimits
import java.nio.file.Files
import java.nio.file.Path
import kotlin.streams.asSequence

private val logger = dualLogger("CheckCodeTool")

/**
 * Checks files for errors in up to three steps and reports each step as errors, clean or not
 * checked: syntax (tree-sitter, always available), a run in a headless browser (HTML pages), and
 * the project's compiler or build tool (AGENT mode only, because builds write to the project).
 *
 * The report never calls a file clean when no step managed to check it: a model told "no errors"
 * about code nothing looked at ships it as verified.
 */
class CheckCodeTool(
    private val projectRoot: Path,
    private val sandbox: PathSandbox,
    private val limits: FileLimits = FileLimits.DEFAULT,
    private val syntaxChecker: SyntaxChecker = SyntaxChecker(),
    private val browserChecker: BrowserPageChecker = BrowserPageChecker(projectRoot),
    private val toolchainChecker: ToolchainChecker,
    /** True when outbound network is allowed for the task (false in no-egress mode). */
    private val networkAllowed: (taskId: String?) -> Boolean = { true },
    private val compilerTimeoutSeconds: (taskId: String?) -> Int = { 300 },
) : Tool {

    override val name = "check_code"
    override val description =
        "Check source files for errors: syntax (JS, TS, HTML with its inline scripts and styles, CSS, Java, C, C++, " +
            "Rust, Go, Python), a run of HTML pages in a headless browser (uncaught exceptions, console.error, files " +
            "that fail to load, after pressing arrow keys, Space and Enter and clicking the page), and the project's " +
            "compiler or build (Gradle, Maven, Cargo, go vet, tsc, gcc/g++, javac, kotlinc, node --check, py_compile; " +
            "AGENT mode only). Each step reports errors, clean, or not checked with the reason."
    override val mode = ToolMode.READ_ONLY
    override val category = ToolCategory.DATA_PRODUCING
    override val selectionHint =
        "After writing or editing code: check_code on the changed files finds syntax, runtime (HTML pages) and compile errors."

    override fun validateParams(params: Map<String, Any>) {
        require(paths(params).isNotEmpty()) { "'paths' must list at least one file or folder" }
    }

    override suspend fun execute(params: Map<String, Any>): ToolResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val taskId = params[ToolInternalParams.TASK_ID] as? String
        val mode = (params[ToolInternalParams.MODE] as? String)?.uppercase()
        val runBrowser = params["browser"] as? Boolean ?: true
        val runCompiler = params["compiler"] as? Boolean ?: true
        val root = projectRoot.toRealPath()

        val files = try {
            expand(paths(params), root)
        } catch (e: SecurityException) {
            return@withContext ToolResult.error("Path outside the project: ${e.message}")
        }
        if (files.isEmpty()) {
            return@withContext ToolResult.error("No files found at: ${paths(params).joinToString()}")
        }
        val relative = files.map { root.relativize(it).joinToString("/") }

        val steps = mutableListOf<CheckStepResult>()
        files.zip(relative).forEach { (file, rel) ->
            val size = Files.size(file)
            if (size > limits.maxFileSize) {
                steps += CheckStepResult.notChecked(SyntaxChecker.STEP, listOf(rel), "file is larger than ${limits.maxFileSize} bytes")
            } else {
                steps += syntaxChecker.check(rel, Files.readString(file))
            }
        }

        val pages = files.zip(relative).filter { (_, rel) -> rel.endsWith(".html", true) || rel.endsWith(".htm", true) }
        if (pages.isNotEmpty()) {
            if (runBrowser) {
                val allowNetwork = networkAllowed(taskId)
                pages.forEach { (file, rel) -> steps += browserChecker.check(file, rel, allowNetwork) }
            } else {
                pages.forEach { (_, rel) -> steps += CheckStepResult.notChecked(BrowserPageChecker.STEP, listOf(rel), "browser run turned off (browser=false)") }
            }
        }

        val compilable = relative.filter { SyntaxChecker.grammarFor(it) != SyntaxChecker.Grammar.HTML && !it.endsWith(".css", true) }
        if (compilable.isNotEmpty()) {
            steps += when {
                !runCompiler -> listOf(CheckStepResult.notChecked(ToolchainChecker.STEP, compilable, "compiler step turned off (compiler=false)"))
                mode != null && mode != "AGENT" ->
                    listOf(CheckStepResult.notChecked(ToolchainChecker.STEP, compilable, "the compiler step runs only in AGENT mode, because builds write to the project"))
                else -> toolchainChecker.check(compilable, compilerTimeoutSeconds(taskId))
            }
        }

        val report = render(relative, supersedeSyntaxByCompiler(steps))
        logger.info { "[CHECK] ${relative.size} file(s): ${report.lineSequence().first()}" }
        ToolResult(
            success = true,
            output = report,
            durationMs = (System.currentTimeMillis() - started).toInt(),
            metadata = mapOf("check_status" to overall(relative, steps).name),
        )
    }

    /**
     * Drops parser findings for files a compiler also processed: the compiler is authoritative,
     * and the parser misreads macros in C/C++ and some valid Rust.
     */
    private fun supersedeSyntaxByCompiler(steps: List<CheckStepResult>): List<CheckStepResult> {
        val compiled = steps.filter { it.step != SyntaxChecker.STEP && it.step != BrowserPageChecker.STEP && it.status != CheckStatus.NOT_CHECKED }
            .flatMap { it.files }.toSet()
        return steps.map { step ->
            if (step.step == SyntaxChecker.STEP && step.status == CheckStatus.ERRORS && step.files.all { it in compiled }) {
                step.copy(status = CheckStatus.CLEAN, problems = emptyList(), note = "parser findings dropped: the compiler checked this file")
            } else {
                step
            }
        }
    }

    private fun overall(files: List<String>, steps: List<CheckStepResult>): CheckStatus = when {
        steps.any { it.status == CheckStatus.ERRORS } -> CheckStatus.ERRORS
        files.all { file -> steps.any { file in it.files && it.status == CheckStatus.CLEAN } } -> CheckStatus.CLEAN
        else -> CheckStatus.NOT_CHECKED
    }

    private fun render(files: List<String>, steps: List<CheckStepResult>): String = buildString {
        val problemCount = steps.sumOf { it.problems.size }
        val unchecked = files.filter { file -> steps.none { file in it.files && it.status != CheckStatus.NOT_CHECKED } }
        when (overall(files, steps)) {
            CheckStatus.ERRORS -> appendLine("ERRORS: $problemCount problem(s) in ${files.size} checked file(s).")
            CheckStatus.CLEAN -> appendLine("CLEAN: no problems found in ${files.size} file(s).")
            CheckStatus.NOT_CHECKED -> appendLine(
                "NOT FULLY CHECKED: no problems found, but ${unchecked.size} file(s) could not be checked by any step" +
                    if (unchecked.isEmpty()) "." else ": ${unchecked.joinToString()}."
            )
        }
        for (file in files) {
            appendLine()
            appendLine(file)
            steps.filter { file in it.files }.forEach { step ->
                val shared = if (step.files.size > 1) " (${step.files.size} files)" else ""
                when (step.status) {
                    CheckStatus.CLEAN -> appendLine("  ${step.step}$shared: clean" + (step.note?.let { " ($it)" } ?: ""))
                    CheckStatus.NOT_CHECKED -> appendLine("  ${step.step}$shared: not checked - ${step.note}")
                    CheckStatus.ERRORS -> {
                        // A step shared by several files (a build) is listed once, under its first file.
                        if (step.files.size > 1 && step.files.first() != file) {
                            appendLine("  ${step.step}$shared: errors, listed under ${step.files.first()}")
                        } else {
                            appendLine("  ${step.step}$shared: ${step.problems.size} problem(s)" + (step.note?.let { " - $it" } ?: ""))
                            step.problems.forEach { problem ->
                                val location = listOfNotNull(
                                    problem.file.takeIf { it.isNotEmpty() },
                                    problem.line?.toString(),
                                    problem.column?.toString(),
                                ).joinToString(":")
                                appendLine("    " + (if (location.isNotEmpty()) "$location " else "") + problem.message)
                            }
                        }
                    }
                }
            }
        }
        if (steps.any { it.status == CheckStatus.ERRORS }) {
            appendLine()
            append("Fix these problems, then run check_code again on the same files.")
        }
    }.trimEnd()

    private fun paths(params: Map<String, Any>): List<String> {
        val raw = params["paths"] ?: params["path"] ?: return emptyList()
        return when (raw) {
            is List<*> -> raw.mapNotNull { it?.toString() }
            is String -> {
                val text = raw.trim()
                if (text.startsWith("[")) {
                    // Some models send the array as a JSON string.
                    runCatching {
                        com.google.gson.JsonParser.parseString(text).asJsonArray.map { it.asString }
                    }.getOrElse { listOf(text) }
                } else {
                    text.split(',').map { it.trim() }
                }
            }
            else -> listOf(raw.toString())
        }.filter { it.isNotBlank() }
    }

    /** Resolves [paths] inside the sandbox; a folder contributes its files that some step can check. */
    private fun expand(paths: List<String>, root: Path): List<Path> {
        val out = linkedSetOf<Path>()
        for (path in paths) {
            val resolved = sandbox.resolve(path.replace('\\', '/'))
            when {
                Files.isRegularFile(resolved) -> out.add(resolved)
                Files.isDirectory(resolved) -> Files.walk(resolved, limits.maxSearchDepth).use { stream ->
                    stream.asSequence()
                        .filter { Files.isRegularFile(it) }
                        .filter { file ->
                            root.relativize(file.toRealPath()).none { limits.shouldExcludeDirectory(it.toString()) }
                        }
                        .filter { SyntaxChecker.grammarFor(it.toString()) != null || it.toString().endsWith(".kt") }
                        .take(MAX_FOLDER_FILES)
                        .forEach { out.add(it.toRealPath()) }
                }
            }
        }
        return out.toList()
    }

    override fun getParameterSchema(): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "paths" to mapOf(
                "type" to "array",
                "items" to mapOf("type" to "string"),
                "description" to "Files (or folders) to check, relative to the project root. Pass the files you changed.",
            ),
            "browser" to mapOf(
                "type" to "boolean",
                "description" to "Run HTML pages in a headless browser (default true).",
            ),
            "compiler" to mapOf(
                "type" to "boolean",
                "description" to "Run the project's compiler or build (default true; AGENT mode only). Turn off for a quick syntax-only check.",
            ),
        ),
        "required" to listOf("paths"),
    )

    companion object {
        private const val MAX_FOLDER_FILES = 50
    }
}
