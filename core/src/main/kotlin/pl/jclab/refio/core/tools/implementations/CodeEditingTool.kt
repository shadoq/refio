package pl.jclab.refio.core.tools.implementations

import pl.jclab.refio.core.tools.DiffUtils
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.base.FileTool
import pl.jclab.refio.core.tools.base.ToolCategory
import pl.jclab.refio.core.tools.base.ToolMode
import pl.jclab.refio.core.tools.base.ToolResult
import pl.jclab.refio.core.tools.security.FileLimits
import pl.jclab.refio.core.logging.dualLogger
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile
import kotlin.io.path.isDirectory

private val logger = dualLogger("CodeEditingTool")

/**
 * Code Editing Tool - edits existing files using search-and-replace
 *
 * Parameters:
 * - path: Relative file path
 * - old_string: String to find and replace
 * - new_string: Replacement string
 * - replace_all: Replace all occurrences (default: false)
 *
 * Security:
 * - Path sandbox prevents directory traversal
 * - File must exist
 * - old_string must be unique (unless replace_all=true)
 */
class CodeEditingTool(
    sandbox: PathSandbox,
    private val limits: FileLimits
) : FileTool(sandbox) {

    override val name = "code_editing"
    override val description = "Search-and-replace edit in an existing file. FREE."
    override val mode = ToolMode.WRITE
    override val category = ToolCategory.FILE_MODIFYING
    override val selectionHint = "Small targeted edit in an existing file via exact string match (search/replace)."

    override fun validateParams(params: Map<String, Any>) {
        validatePathParam(params)
        if (params["old_string"] == null) {
            throw IllegalArgumentException("Parameter 'old_string' is required")
        }
        if (params["new_string"] == null) {
            throw IllegalArgumentException("Parameter 'new_string' is required")
        }
    }

    override suspend fun execute(params: Map<String, Any>): ToolResult {
        val startTime = System.currentTimeMillis()

        try {
            val pathStr = validatePathParam(params)
            val oldString = params["old_string"] as? String
                ?: return ToolResult.error("Missing required parameter: 'old_string'")
            val newString = params["new_string"] as? String
                ?: return ToolResult.error("Missing required parameter: 'new_string'")
            val replaceAll = (params["replace_all"] as? Boolean) ?: false

            val startLine = params["start_line"]?.let {
                it.toString().removeSuffix(".0").toIntOrNull()?.takeIf { line -> line > 0 }
                    ?: return ToolResult.error("start_line must be a positive integer")
            }
            if (startLine != null && (replaceAll || oldString.isEmpty())) {
                return ToolResult.error("start_line requires nonempty old_string and a single replacement")
            }
            val path = resolveSandboxPath(pathStr)

            logger.info { "Editing file: relative='$pathStr', absolute='${path.toAbsolutePath()}', sandbox_root='${getSandboxRoot()}', oldString=${oldString.length} chars, newString=${newString.length} chars, replaceAll=$replaceAll" }

            return withLockedFile(path) {

                // Check if file exists
                val fileExists = path.exists()
                val content: String

                if (!fileExists) {
                    // File doesn't exist - can only create if old_string is empty
                    if (oldString.isEmpty()) {
                        logger.info { "Creating new file: $pathStr with content from new_string" }

                        // Create parent directories if needed
                        path.parent?.let { parent ->
                            if (!Files.exists(parent)) {
                                Files.createDirectories(parent)
                                logger.info { "Created parent directories: ${path.parent}" }
                            }
                        }

                        // Create file with new_string content
                        Files.writeString(path, newString)
                        val duration = (System.currentTimeMillis() - startTime).toInt()
                        val newFileSize = path.fileSize()

                        logger.info { "Successfully created file: $pathStr (size: $newFileSize bytes, ${duration}ms)" }

                        val changeSummary = DiffUtils.buildChangeSummary(
                            originalContent = "",
                            newContent = newString,
                            filePath = pathStr,
                            replacements = 1,
                            created = true
                        )
                        val diff = changeSummary.unifiedDiff ?: ""

                        return@withLockedFile ToolResult(
                            success = true,
                            output = buildString {
                                appendLine("File created successfully: $pathStr ($newFileSize bytes)")
                                appendLine("Diff:")
                                appendLine("```diff")
                                diff.lines().forEach { line -> appendLine(line) }
                                append("```")
                            },
                            bytesRead = 0,
                            bytesWritten = newString.toByteArray().size,
                            durationMs = duration,
                            filesChanged = listOf(pathStr),
                            changeSummary = changeSummary,
                            metadata = mapOf(
                                "path" to pathStr,  // Relative path to project root
                                "mode" to "create",
                                "file_size" to newFileSize,
                                "added_lines" to changeSummary.addedLines,
                                "removed_lines" to changeSummary.removedLines,
                                "diff" to diff
                            )
                        )
                    } else {
                        logger.warn { "File not found: $pathStr (resolved to ${path.toAbsolutePath()})" }
                        return@withLockedFile ToolResult.error(
                            message = "File not found: $pathStr",
                            recovery = "To create a new file pass old_string=\"\" with the full new content, or use advance_code_editing with edit_description.",
                            nextActionHints = listOf(
                                "Verify the path with file_search(pattern=\"${path.fileName}\")",
                                "If the file should be created, retry with old_string=\"\"",
                                "For complex new files prefer advance_code_editing"
                            )
                        )
                    }
                }

                // Check if it's a regular file
                if (!path.isRegularFile()) {
                    logger.warn { "Not a regular file: $pathStr (is directory: ${path.isDirectory()})" }
                    return@withLockedFile ToolResult.error("Not a regular file: $pathStr")
                }

                // Check file size
                val fileSize = path.fileSize()
                logger.info { "File size before edit: $fileSize bytes, absolute='${path.toAbsolutePath()}'" }
                if (fileSize > limits.maxFileSize) {
                    return@withLockedFile ToolResult.error(
                        message = "File too large: $fileSize bytes (max ${limits.maxFileSize} bytes)",
                        recovery = "Use multi_line_editor for targeted edits, or split the change into smaller hunks."
                    )
                }

                // Read current content
                content = Files.readString(path)

                // Reconcile line endings: read_file feeds the model LF, but this file may be CRLF
                // on disk (Windows checkout). Match/replace in the file's own EOL so the edit lands
                // and the file keeps its line endings (no whole-file churn).
                val oldMatch = pl.jclab.refio.core.tools.LineEndings.toFileEol(oldString, content)
                val newMatch = pl.jclab.refio.core.tools.LineEndings.toFileEol(newString, content)

                // Check if old_string exists
                if (!content.contains(oldMatch)) {
                    return@withLockedFile ToolResult.error(
                        message = "String not found in file: '${oldString.take(80)}${if (oldString.length > 80) "…" else ""}' (${oldString.length} chars).",
                        recovery = "Read the file first to see the actual content, then retry with the exact substring (including whitespace).",
                        nextActionHints = listOf(
                            "read_file(path=\"$pathStr\") to inspect actual content",
                            "Try grep_search to locate the intended substring",
                            "Use multi_line_editor if the exact bytes are uncertain"
                        )
                    )
                }

                val offset = startLine?.let { line ->
                    val start = if (line == 1) 0 else content.indices.asSequence()
                        .filter { content[it] == '\n' }.drop(line - 2).firstOrNull()?.plus(1)
                        ?: return@withLockedFile ToolResult.error("start_line exceeds the file length")
                    val end = content.indexOf('\n', start).let { if (it < 0) content.length else it }
                    val found = content.indexOf(oldMatch, start)
                    if (found !in start..end || content.indexOf(oldMatch, found + 1) in start..end) {
                        return@withLockedFile ToolResult.error("Expected one exact match starting on line $line. Read that range and retry.")
                    }
                    found
                }
                if (!replaceAll && offset == null) {
                    val occurrences = countOccurrences(content, oldMatch)
                    if (occurrences > 1) {
                        val candidates = Regex(Regex.escape(oldMatch)).findAll(content).take(6)
                            .map { match -> 1 + content.subSequence(0, match.range.first).count { it == '\n' } }
                            .distinct().joinToString()
                        return@withLockedFile ToolResult.error(
                            message = "String appears $occurrences times in file. Candidate lines: $candidates.",
                            recovery = "Choose start_line for one exact match, extend old_string, or pass replace_all=true to change every occurrence.",
                            nextActionHints = listOf(
                                "Add more surrounding context to old_string",
                                "Pass replace_all=true if every occurrence should change"
                            )
                        )
                    }
                }

                // Perform replacement
                val newContent = if (offset != null) {
                    content.replaceRange(offset, offset + oldMatch.length, newMatch)
                } else if (replaceAll) {
                    content.replace(oldMatch, newMatch)
                } else {
                    content.replaceFirst(oldMatch, newMatch)
                }

                val replacements = if (offset == null) countOccurrences(content, oldMatch) else 1

                // Build the unified diff (LCS-based, 3 lines context) via shared DiffUtils BEFORE
                // writing. The diff is the expensive step here, so doing it first means a failure
                // leaves the file untouched instead of losing the result of a completed write.
                val changeSummary = DiffUtils.buildChangeSummary(
                    originalContent = content,
                    newContent = newContent,
                    filePath = pathStr,
                    replacements = replacements
                )
                val diff = changeSummary.unifiedDiff ?: ""

                // Write updated content
                Files.writeString(path, newContent)
                val duration = (System.currentTimeMillis() - startTime).toInt()
                val newFileSize = path.fileSize()

                logger.info { "Successfully edited file: $pathStr ($replacements replacements, ${duration}ms, size: $fileSize → $newFileSize bytes, +${changeSummary.addedLines}/-${changeSummary.removedLines})" }

                ToolResult(
                    success = true,
                    output = buildString {
                        if (changeSummary.noop) {
                            // Replacement applied but before/after content is identical — usually means
                            // `old_string` == `new_string`. Flag explicitly so the agent doesn't assume
                            // progress was made.
                            appendLine("⚠ No changes applied: $replacements replacement(s) matched but old_string and new_string produce identical content ($pathStr).")
                            appendLine("Next step: verify that new_string actually differs from old_string, or re-read the file to confirm whether the desired state is already present.")
                        } else {
                            appendLine("File edited successfully: $pathStr ($replacements replacements made)")
                            if (replaceAll && replacements > 1) {
                                appendLine("Preview shows one replacement pattern applied across all matches.")
                            }
                            appendLine("Diff:")
                            appendLine("```diff")
                            diff.lines().forEach { line -> appendLine(line) }
                            append("```")
                        }
                    },
                    bytesRead = content.toByteArray().size,
                    bytesWritten = newContent.toByteArray().size,
                    durationMs = duration,
                    filesChanged = listOf(pathStr),
                    changeSummary = changeSummary,
                    metadata = mapOf(
                        "path" to pathStr,  // Relative path to project root
                        "replacements" to replacements,
                        "old_length" to content.length,
                        "new_length" to newContent.length,
                        "added_lines" to changeSummary.addedLines,
                        "removed_lines" to changeSummary.removedLines,
                        "noop" to changeSummary.noop,
                        "diff" to diff
                    )
                )
            }

        } catch (e: SecurityException) {
            logger.warn { "Security violation in code_editing: ${e.message}" }
            return ToolResult.error("Security error: ${e.message}")

        } catch (e: Exception) {
            logger.error(e) { "Failed to edit file" }
            return ToolResult.error("Failed to edit file: ${e.message}")
        }
    }

    private fun getSandboxRoot(): String {
        return sandbox.getProjectRoot().toString()
    }

    private fun countOccurrences(text: String, substring: String): Int {
        if (substring.isEmpty()) return 0

        var count = 0
        var index = 0

        while (text.indexOf(substring, index).also { index = it } != -1) {
            count++
            index += substring.length
        }

        return count
    }

    override fun getParameterSchema(): Map<String, Any> {
        return mapOf(
            "type" to "object",
            "properties" to mapOf(
                "path" to mapOf(
                    "type" to "string",
                    "description" to "Relative path to the file to edit"
                ),
                "old_string" to mapOf(
                    "type" to "string",
                    "description" to "String to find and replace"
                ),
                "new_string" to mapOf(
                    "type" to "string",
                    "description" to "Replacement string"
                ),
                "start_line" to mapOf(
                    "type" to "integer",
                    "description" to "Optional 1-based line to disambiguate an exact old_string match"
                ),
                "replace_all" to mapOf(
                    "type" to "boolean",
                    "description" to "Replace all occurrences (default: false)",
                    "default" to false
                )
            ),
            "required" to listOf("path", "old_string", "new_string")
        )
    }
}
