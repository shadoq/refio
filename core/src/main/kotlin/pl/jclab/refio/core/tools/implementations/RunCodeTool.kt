package pl.jclab.refio.core.tools.implementations

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.ProcessTreeTracker
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.base.Tool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolInternalParams
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult
import pl.jclab.refio.core.security.ChildEnvironment
import pl.jclab.refio.core.security.ExecutionIntent
import pl.jclab.refio.core.security.ExecutionIsolationMode
import pl.jclab.refio.core.security.ExecutionIsolationUnavailable
import pl.jclab.refio.core.security.ExecutionPolicy
import pl.jclab.refio.core.security.ExecutionSandbox
import pl.jclab.refio.core.security.HostExecutionSandbox
import pl.jclab.refio.core.security.IsolationLevel
import pl.jclab.refio.core.security.sandbox.SandboxDenialHint
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private val logger = dualLogger("RunCodeTool")

/**
 * Run Code Tool - executes inline code snippets in supported languages.
 *
 * Parameters:
 * - language: Programming language (python, javascript, kotlin)
 * - code: Source code to execute
 *
 * Workflow:
 * 1. Writes code to a temporary file in project directory
 * 2. Executes using the language runtime
 * 3. Returns stdout/stderr
 * 4. Cleans up temporary file
 *
 * Security:
 * - Under an OS sandbox where [executionSandbox] provides one (macOS `sandbox-exec`, Linux `bwrap`):
 *   writes only in the project and a private temp dir, credentials unreadable, network only
 *   when no-egress is off
 * - Otherwise runs with the user's rights; secret-looking variables are removed from its environment
 * - Timeout enforced (120s default)
 * - Output size limited (200KB)
 */
class RunCodeTool(
    private val sandbox: PathSandbox,
    /**
     * Starts the process under an execution policy. This tool runs code the model wrote itself,
     * which is the one intent an isolation backend is for, so the policy is [ExecutionIntent
     * .MODEL_AUTHORED] and a mode that demands isolation refuses the call outright.
     */
    private val executionSandbox: ExecutionSandbox = HostExecutionSandbox { ExecutionIsolationMode.OFF },
    private val timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
    private val maxOutputSize: Int = DEFAULT_MAX_OUTPUT_SIZE,
    /** Takes secret-looking variables out of the script's environment. */
    private val childEnvironment: ChildEnvironment = ChildEnvironment(),
    /** Extra directories the user lets sandboxed code write to; read on every call. */
    private val extraWritableRoots: () -> List<java.nio.file.Path> = { emptyList() },
    /** Whether the script may reach the network for this task; false when no-egress is on. */
    private val networkAllowed: (taskId: String?) -> Boolean = { true },
) : Tool {

    override val name = "run_code"
    override val description = "Execute Python, JavaScript, or Kotlin script inline."
    override val mode = ToolMode.WRITE
    override val category = ToolCategory.DATA_PRODUCING
    // Worked out once per session: the backend of a machine does not change while Refio runs, and a
    // hint that changes between turns would only confuse the model.
    override val selectionHint: String by lazy {
        if (executionSandbox.isolationLevel == IsolationLevel.OS_SANDBOX) {
            "Data processing and calculations (Python/JS/Kotlin) in a sandbox: writes only inside the " +
                "project. " +
                "Prefer over run_terminal_command for cross-platform logic - no shell quoting issues."
        } else {
            "Data processing and calculations (Python/JS/Kotlin), run without isolation with the " +
                "user's rights. Prefer over run_terminal_command for cross-platform logic - no shell quoting issues."
        }
    }

    override fun validateParams(params: Map<String, Any>) {
        val language = languageOf(params)
        if (language.isNullOrBlank()) {
            throw IllegalArgumentException(MISSING_LANGUAGE)
        }
        if (language.lowercase() !in SUPPORTED_LANGUAGES) {
            throw IllegalArgumentException(
                "Unsupported language: $language. Supported: ${SUPPORTED_LANGUAGES.keys.joinToString()}"
            )
        }
        val code = params["code"] as? String
        if (code.isNullOrBlank()) {
            throw IllegalArgumentException("Parameter 'code' is required and cannot be empty")
        }
    }

    /** The `language` argument, or when the call left it out, the language the code is plainly written in. */
    private fun languageOf(params: Map<String, Any>): String? {
        if (params.containsKey("language")) return params["language"] as? String
        return (params["code"] as? String)?.let(::inferLanguage)
    }

    override suspend fun execute(params: Map<String, Any>): ToolResult = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()

        val language = languageOf(params)?.lowercase()
            ?: return@withContext ToolResult.error(MISSING_LANGUAGE)
        val code = params["code"] as? String
            ?: return@withContext ToolResult.error("Missing required parameter: 'code'")

        val langConfig = SUPPORTED_LANGUAGES[language]
            ?: return@withContext ToolResult.error("Unsupported language: $language")

        // Optional timeout override from LLM (clamped to safe bounds)
        val effectiveTimeout = (params["timeout_seconds"] as? Number)?.toLong()
            ?.coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS)
            ?: timeoutSeconds

        var tempFile: java.nio.file.Path? = null

        try {
            val workingDir = sandbox.resolve(".").toAbsolutePath()
            val tempFileName = ".refio_run_${System.currentTimeMillis()}${langConfig.extension}"
            tempFile = workingDir.resolve(tempFileName)

            Files.writeString(tempFile, code)

            logger.info {
                "Executing $language code (${code.length} chars) in $workingDir"
            }

            val command = langConfig.buildCommand(tempFileName)
            val shellCommand = getShellCommand(command)

            val prepared = executionSandbox.prepare(
                shellCommand,
                ExecutionPolicy.forModelCode(
                    workingDir,
                    extraWritableRoots = extraWritableRoots(),
                    networkAllowed = networkAllowed(params[ToolInternalParams.TASK_ID] as? String),
                ),
            )
            // Closing deletes the run's private temp dir, also after a timeout or a failed start.
            prepared.use {
                val confinement = prepared.confinement
                val processBuilder = prepared.processBuilder.redirectErrorStream(true)
                // Force UTF-8 stdio so non-ASCII (e.g. Polish) output is not mangled by the platform
                // default code page (Windows uses CP1250/CP852; the JVM reads UTF-8 since JEP 400).
                // PYTHONUTF8 additionally makes Python read source/data files as UTF-8 by default.
                processBuilder.environment().apply {
                    put("PYTHONUTF8", "1")
                    put("PYTHONIOENCODING", "utf-8")
                }
                val removedVariables = childEnvironment.scrub(processBuilder.environment())
                if (removedVariables.isNotEmpty()) {
                    logger.debug { "Removed from the script's environment: ${removedVariables.joinToString(", ")}" }
                }
                val process = processBuilder.start()

                // The script runs under a shell, and anything it spawns inherits stdout. Killing only
                // the shell leaves that child holding the pipe open, so retain the descendant tree.
                val processTree = ProcessTreeTracker(process, threadName = "run-code-descendants")

                // Drain on a plain daemon thread: a blocking pipe read ignores coroutine cancellation,
                // and as a child coroutine it would keep this withContext from ever returning.
                val outputBuffer = StringBuilder()
                val hardBufferCap = (maxOutputSize + 4096).coerceAtLeast(16_384)
                val reader = thread(isDaemon = true, name = "run-code-reader") {
                    try {
                        process.inputStream.bufferedReader(Charsets.UTF_8).use { br ->
                            val buffer = CharArray(READER_CHUNK_CHARS)
                            while (true) {
                                val read = br.read(buffer)
                                if (read < 0) {
                                    break
                                }
                                synchronized(outputBuffer) {
                                    val remaining = hardBufferCap - outputBuffer.length
                                    if (remaining > 0) {
                                        outputBuffer.append(buffer, 0, minOf(read, remaining))
                                    }
                                }
                            }
                        }
                    } catch (streamClosed: Exception) {
                        // Stream was closed (e.g. process tree destroyed) - stop draining.
                    }
                }

                fun snapshotOutput(): String = synchronized(outputBuffer) { outputBuffer.toString() }

                val completed = process.waitFor(effectiveTimeout, TimeUnit.SECONDS)
                processTree.close()

                if (!completed) {
                    processTree.destroyTree()
                    reader.join(READER_FINAL_GRACE_MS)
                    // Capture partial output instead of discarding it
                    val partialOutput = snapshotOutput()
                    val duration = (System.currentTimeMillis() - startTime).toInt()

                    logger.warn { "Code execution timed out after ${effectiveTimeout}s, partial output=${partialOutput.length} chars" }

                    val truncatedPartial = if (partialOutput.length > maxOutputSize) {
                        partialOutput.take(maxOutputSize) + "\n\n... (output truncated)"
                    } else {
                        partialOutput
                    }

                    val removedOnTimeout = prepared.removeCreatedProtectedEntries()
                    val message = buildString {
                        append("Code execution timed out after $effectiveTimeout seconds.")
                        if (truncatedPartial.isNotBlank()) {
                            append("\n\nPartial output before timeout:\n")
                            append(truncatedPartial)
                        }
                        SandboxDenialHint.removedEntriesNote(removedOnTimeout)?.let { append("\n\n").append(it) }
                    }

                    return@withContext ToolResult(
                        success = false,
                        output = message,
                        exitCode = -1,
                        durationMs = duration,
                        metadata = mapOf(
                            "language" to language,
                            "timed_out" to true,
                            "timeout_seconds" to effectiveTimeout,
                            "partial_output_length" to partialOutput.length,
                            "sandboxed" to (confinement != null),
                        )
                    )
                }

                // The script exited, but a child it left running may still hold stdout open.
                reader.join(READER_DRAIN_GRACE_MS)
                if (reader.isAlive) {
                    logger.warn { "Code exited but left a child holding stdout open; killing surviving process tree" }
                    processTree.destroyTree()
                    reader.join(READER_FINAL_GRACE_MS)
                }

                val output = snapshotOutput()
                val exitCode = process.exitValue()
                val removedProtected = prepared.removeCreatedProtectedEntries()
                if (removedProtected.isNotEmpty()) {
                    logger.warn { "[EXECUTION_ISOLATION] Model code created protected entries, removed: $removedProtected" }
                }
                val sandboxNotes = listOfNotNull(
                    SandboxDenialHint.note(confinement, exitCode, output),
                    SandboxDenialHint.removedEntriesNote(removedProtected),
                )
                val duration = (System.currentTimeMillis() - startTime).toInt()

                // For large outputs: persist the FULL stdout to a file inside the project
                // sandbox and feed only a head/tail snippet back to the LLM. This stops the
                // summarizer from collapsing structured outputs to useless prose and gives
                // the model an explicit way to retrieve more via read_file.
                var savedPath: String? = null
                var savedFullSize: Int? = null
                val shownOutput = if (output.length > maxOutputSize) {
                    // Hard cap (200 KB) — save full output, return head only.
                    val snapshot = saveOutputSnapshot(workingDir, output)
                    savedPath = snapshot
                    savedFullSize = output.length
                    buildLargeOutputMessage(
                        head = output.take(LARGE_OUTPUT_HEAD_CHARS),
                        tail = output.takeLast(LARGE_OUTPUT_TAIL_CHARS),
                        fullSize = output.length,
                        path = snapshot,
                        capExceeded = true
                    )
                } else if (output.length > LARGE_OUTPUT_AUTOSAVE_THRESHOLD) {
                    // Soft threshold (8 KB) — save full output but ALSO return everything,
                    // so the model can use it directly OR re-read later. The summarizer is
                    // told not to crush this since the file path is already in the message.
                    val snapshot = saveOutputSnapshot(workingDir, output)
                    savedPath = snapshot
                    savedFullSize = output.length
                    output + buildString {
                        append("\n\n[NOTE: full output (${output.length} chars) also saved to ")
                        append("`$snapshot`. If this gets summarised later, re-read with ")
                        append("read_file(path=\"$snapshot\") to recover the raw data.]")
                    }
                } else {
                    output
                }
                val displayOutput = if (sandboxNotes.isEmpty()) {
                    shownOutput
                } else {
                    shownOutput + "\n\n" + sandboxNotes.joinToString("\n")
                }

                logger.info {
                    "Code execution completed: language=$language, exitCode=$exitCode, " +
                        "output=${output.length} chars, ${duration}ms" +
                        if (savedPath != null) ", saved=$savedPath" else ""
                }

                val metadata = mutableMapOf<String, Any>(
                    "language" to language,
                    "exit_code" to exitCode,
                    "code_length" to code.length,
                    "output_length" to output.length,
                    "truncated" to (output.length > maxOutputSize)
                )
                if (savedPath != null) {
                    metadata["output_saved_path"] = savedPath
                    metadata["output_full_size"] = savedFullSize ?: output.length
                }
                metadata["sandboxed"] = confinement != null
                if (confinement != null) {
                    metadata["sandbox_backend"] = confinement.backend
                    metadata["sandbox_denial_likely"] = SandboxDenialHint.note(confinement, exitCode, output) != null
                }
                if (removedProtected.isNotEmpty()) {
                    metadata["protected_entries_removed"] = removedProtected.map { it.toString() }
                }

                ToolResult(
                    success = exitCode == 0,
                    output = displayOutput,
                    exitCode = exitCode,
                    durationMs = duration,
                    metadata = metadata
                )
            }

        } catch (e: ExecutionIsolationUnavailable) {
            // Not a failure of the code: a deliberate refusal to run it. Say so plainly, or the
            // model reads it as a broken runtime and keeps retrying.
            logger.warn { "[EXECUTION_ISOLATION] Refused to run model-authored code: ${e.message}" }
            ToolResult.error(e.message ?: "Execution refused: no isolation backend available.")
        } catch (e: Exception) {
            logger.error(e) { "Code execution failed" }
            ToolResult.error("Code execution failed: ${e.message}")
        } finally {
            tempFile?.let { file ->
                runCatching {
                    Files.deleteIfExists(file)
                    logger.debug { "Cleaned up temp file: ${file.fileName}" }
                }
            }
        }
    }

    /**
     * Save full stdout to a workspace file so the model can re-read it via `read_file`.
     * Returns the relative path (forward-slash) for use in messages.
     */
    private fun saveOutputSnapshot(workingDir: java.nio.file.Path, content: String): String {
        return try {
            val fileName = ".refio_output_${System.currentTimeMillis()}.txt"
            val target = workingDir.resolve(fileName)
            Files.writeString(target, content)
            // Relative form so the LLM can pass it straight to read_file.
            fileName
        } catch (e: Exception) {
            logger.warn(e) { "Failed to persist run_code output snapshot: ${e.message}" }
            "(failed to save: ${e.message})"
        }
    }

    /**
     * Compose a head+tail message that tells the model exactly how to recover the
     * full output via read_file. Used when the hard cap (maxOutputSize) is exceeded.
     */
    private fun buildLargeOutputMessage(
        head: String,
        tail: String,
        fullSize: Int,
        path: String,
        capExceeded: Boolean
    ): String = buildString {
        if (capExceeded) {
            append("[!! LARGE OUTPUT — full ${fullSize} chars exceeds inline cap. ")
            append("Saved to `$path`. Read it with read_file(path=\"$path\") ")
            append("(use offset/limit for paging). Below: head ${head.length} + tail ${tail.length} chars only. !!]\n\n")
        } else {
            append("[!! LARGE OUTPUT — ${fullSize} chars saved to `$path`. ")
            append("Re-read with read_file(path=\"$path\") if needed. !!]\n\n")
        }
        append("--- HEAD ---\n")
        append(head)
        append("\n\n--- TAIL ---\n")
        append(tail)
    }

    private fun getShellCommand(command: String): List<String> {
        val os = System.getProperty("os.name").lowercase()
        return when {
            os.contains("windows") -> listOf(
                "powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive",
                "-Command", command
            )
            else -> listOf("/bin/sh", "-c", command)
        }
    }

    override fun getParameterSchema(): Map<String, Any> {
        return mapOf(
            "type" to "object",
            "properties" to mapOf(
                "language" to mapOf(
                    "type" to "string",
                    "description" to "Programming language: python, javascript, or kotlin",
                    "enum" to SUPPORTED_LANGUAGES.keys.toList()
                ),
                "code" to mapOf(
                    "type" to "string",
                    "description" to "Source code to execute."
                ),
                "timeout_seconds" to mapOf(
                    "type" to "integer",
                    "description" to "Timeout in seconds (default: $DEFAULT_TIMEOUT_SECONDS, max: $MAX_TIMEOUT_SECONDS)."
                )
            ),
            "required" to listOf("language", "code")
        )
    }

    data class LanguageConfig(
        val extension: String,
        val runtimeCommands: List<String>,
        val buildCommand: (fileName: String) -> String
    )

    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 120L
        const val MIN_TIMEOUT_SECONDS = 30L
        const val MAX_TIMEOUT_SECONDS = 600L
        const val DEFAULT_MAX_OUTPUT_SIZE = 200 * 1024 // 200KB
        const val LARGE_OUTPUT_WARNING_THRESHOLD = 16_000 // 16KB - warn about saving to file

        /** Outputs above this size are auto-persisted to a workspace file
         *  so the model can recover them via read_file even after summarization. */
        const val LARGE_OUTPUT_AUTOSAVE_THRESHOLD = 8_000  // 8 KB

        /** Head/tail snippet sizes returned to the model when the hard cap is exceeded. */
        const val LARGE_OUTPUT_HEAD_CHARS = 4_000
        const val LARGE_OUTPUT_TAIL_CHARS = 2_000

        private const val MISSING_LANGUAGE =
            "Missing required parameter: 'language' (python, javascript or kotlin); it could not be told from the code"

        private const val READER_CHUNK_CHARS = 8192
        /** How long the reader may keep flushing after the script exits before survivors are killed. */
        private const val READER_DRAIN_GRACE_MS = 2000L
        /** How long to wait for the reader once the process tree has been killed. */
        private const val READER_FINAL_GRACE_MS = 3000L

        private val LANGUAGE_SIGNS = mapOf(
            "python" to listOf(
                Regex("""^\s*import [\w.]+(\s+as \w+)?(\s*,\s*[\w.]+)*\s*$""", RegexOption.MULTILINE),
                Regex("""^\s*from [\w.]+ import """, RegexOption.MULTILINE),
                Regex("""^\s*def \w+\(.*\)\s*(->.*)?:\s*$""", RegexOption.MULTILINE),
                Regex("""\bprint\("""),
                Regex("""\bwith open\("""),
                Regex("""^\s*(elif|except)\b""", RegexOption.MULTILINE),
            ),
            "javascript" to listOf(
                Regex("""\bconsole\.\w+\("""),
                Regex("""\brequire\("""),
                Regex("""\b(const|let)\s+\w+\s*="""),
                Regex("""=>"""),
                Regex("""\bfunction\b"""),
                Regex("""\b(document|process)\."""),
            ),
            "kotlin" to listOf(
                Regex("""\bfun \w+\("""),
                Regex("""\bprintln\("""),
                Regex("""\bval \w+\s*[=:]"""),
            ),
        )

        /**
         * The language [code] is written in, when its own syntax says so unambiguously; null otherwise.
         *
         * Weak local models often send only `code` (92 of 300 benchmark attempts of one model failed a
         * call this way, nearly all of them plain Python), and the call then fails on a parameter
         * the code already answers.
         */
        fun inferLanguage(code: String): String? {
            val scores = LANGUAGE_SIGNS.mapValues { (_, signs) -> signs.count { it.containsMatchIn(code) } }
            val best = scores.maxByOrNull { it.value } ?: return null
            if (best.value == 0 || scores.count { it.value == best.value } > 1) return null
            return best.key
        }

        val SUPPORTED_LANGUAGES = mapOf(
            "python" to LanguageConfig(
                extension = ".py",
                runtimeCommands = listOf("python3", "python"),
                buildCommand = { fileName ->
                    val os = System.getProperty("os.name").lowercase()
                    if (os.contains("windows")) "python $fileName" else "python3 $fileName"
                }
            ),
            "javascript" to LanguageConfig(
                extension = ".mjs",
                runtimeCommands = listOf("node"),
                buildCommand = { fileName -> "node $fileName" }
            ),
            "kotlin" to LanguageConfig(
                extension = ".kts",
                runtimeCommands = listOf("kotlin"),
                buildCommand = { fileName -> "kotlin $fileName" }
            )
        )
    }
}
