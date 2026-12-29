package pl.jclab.refio.core.services.context

import mu.KotlinLogging
import pl.jclab.refio.core.tools.staysInProject
import pl.jclab.refio.core.utils.AiIgnoreMatcher
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

private val logger = KotlinLogging.logger {}

// Loads project instruction files (AGENTS.md, .refio/agent.md) and conditional rules
// (.refio/rules/ with YAML frontmatter) into context for LLM consumption.
//
// Supported files:
// - .refio/agent.md — Refio-specific project instructions (highest priority)
// - AGENTS.md — universal standard (cascading: root + subdirectories); CLAUDE.md is read in a
//   folder that has no AGENTS.md
// - .refio/rules/<name>.md — conditional rules with frontmatter (description, globs, alwaysApply)
//
// Instruction files may import other files with `@path` (relative to the importing file, inside
// the project only, at most four levels deep).
class ProjectInstructionsLoader {

    data class InstructionFile(
        val source: String,
        val content: String,
        val priority: Int
    ) {
        /** Loaded because a file of its folder is active (a nested AGENTS.md or CLAUDE.md). */
        val activatedByFiles: Boolean get() = priority >= NESTED_PRIORITY
    }

    data class ConditionalRule(
        val name: String,
        val description: String,
        val globs: List<String>,
        val alwaysApply: Boolean,
        val content: String
    ) {
        /** Included only while an active file matches its globs. */
        val activatedByFiles: Boolean get() = !alwaysApply && globs.isNotEmpty()
    }

    data class LoadedInstructions(
        val instructions: List<InstructionFile>,
        val rules: List<ConditionalRule>,
        val totalChars: Int
    ) {
        val isEmpty get() = instructions.isEmpty() && rules.isEmpty()

        /** Instructions that hold for the whole project, whatever files the agent works on. */
        val stableInstructions get() = instructions.filterNot { it.activatedByFiles }
        val stableRules get() = rules.filterNot { it.activatedByFiles }

        /** Instructions switched on by the active files; they change while a turn runs. */
        val activeInstructions get() = instructions.filter { it.activatedByFiles }
        val activeRules get() = rules.filter { it.activatedByFiles }
    }

    private data class CacheEntry(
        val result: LoadedInstructions,
        val loadedAt: Long
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    companion object {
        private const val CACHE_TTL_MS = 30_000L
        private const val MAX_INSTRUCTION_CHARS = 8000
        private const val MAX_SINGLE_FILE_CHARS = 4000
        private const val NESTED_PRIORITY = 3
        private const val MAX_IMPORT_DEPTH = 4
        private const val AGENTS_FILE = "AGENTS.md"
        private const val CLAUDE_FILE = "CLAUDE.md"

        // An import is `@path` at the start of the text or after whitespace, so a mail address
        // (`dev@host`) is not one. Trailing sentence punctuation is not part of the path.
        private val IMPORT_TOKEN = Regex("""(?<=^|\s)@([^\s`]+)""")
        private const val TRAILING_PUNCTUATION = ".,;:!?)]}\"'"

        /**
         * Extensions of the files an import may bring in: text written as instructions. A cloned
         * repository could otherwise import the developer's own `.env` or key files into the prompt.
         */
        private val IMPORTABLE_EXTENSIONS = setOf("md", "markdown", "mdx", "mdc", "txt", "rst", "adoc")
    }

    /**
     * Load all project instructions for given project root and optional working subdirectory.
     * @param projectRoot the project root path
     * @param workingDir optional subdirectory the agent is working in (for cascading AGENTS.md)
     * @param activeFiles optional list of currently active/referenced file paths (for conditional rules)
     */
    fun load(
        projectRoot: Path,
        workingDir: Path? = null,
        activeFiles: List<String> = emptyList()
    ): LoadedInstructions {
        val cacheKey = "${projectRoot}|${workingDir ?: ""}|${activeFiles.hashCode()}"
        val cached = cache[cacheKey]
        if (cached != null && System.currentTimeMillis() - cached.loadedAt < CACHE_TTL_MS) {
            return cached.result
        }

        val root = projectRoot.toAbsolutePath().normalize()
        val included = mutableSetOf<Path>()
        val instructions = mutableListOf<InstructionFile>()

        // 1. .refio/agent.md (highest priority)
        loadFile(root, root.resolve(".refio/agent.md"), "refio", 1, included)?.let {
            instructions.add(it)
        }

        // 2. AGENTS.md (or CLAUDE.md) at project root
        loadFolderInstructions(root, root, 2, included)?.let { instructions.add(it) }

        // 3. Nested AGENTS.md (or CLAUDE.md) of the working directory and of the folders of the
        // active files, with every folder between them and the root; outer folders first.
        val folders = sortedSetOf<String>()
        val startDirs = listOfNotNull(workingDir?.toAbsolutePath()?.normalize()) +
            activeFiles.mapNotNull { activeFileFolder(root, it) }
        for (start in startDirs) {
            var dir: Path? = start
            while (dir != null && dir != root && dir.startsWith(root)) {
                folders.add(root.relativize(dir).toString().replace('\\', '/'))
                dir = dir.parent
            }
        }
        for (folder in folders) {
            loadFolderInstructions(root, root.resolve(folder), NESTED_PRIORITY, included)?.let {
                instructions.add(it)
            }
        }

        // 4. Load conditional rules from .refio/rules/
        val rules = loadConditionalRules(root, activeFiles)

        val totalChars = instructions.sumOf { it.content.length } + rules.sumOf { it.content.length }

        val result = LoadedInstructions(
            instructions = instructions,
            rules = rules,
            totalChars = totalChars
        )

        // The key changes with the active files, so drop expired entries instead of keeping one
        // per file list for the whole session.
        val now = System.currentTimeMillis()
        cache.entries.removeIf { now - it.value.loadedAt >= CACHE_TTL_MS }
        cache[cacheKey] = CacheEntry(result, now)
        return result
    }

    fun invalidateCache() {
        cache.clear()
    }

    /** The folder's AGENTS.md, or its CLAUDE.md when the folder has no AGENTS.md. */
    private fun loadFolderInstructions(root: Path, dir: Path, priority: Int, included: MutableSet<Path>): InstructionFile? {
        val agentsMd = dir.resolve(AGENTS_FILE)
        val file = if (Files.exists(agentsMd)) agentsMd else dir.resolve(CLAUDE_FILE)
        val name = file.fileName.toString()
        val source = if (dir == root) name else "$name (${root.relativize(dir).toString().replace('\\', '/')})"
        return loadFile(root, file, source, priority, included)
    }

    private fun activeFileFolder(root: Path, activeFile: String): Path? {
        if (activeFile.isBlank()) return null
        val path = try {
            root.resolve(activeFile.trim()).normalize()
        } catch (e: java.nio.file.InvalidPathException) {
            return null
        }
        return path.parent?.takeIf { it.startsWith(root) }
    }

    private fun loadFile(root: Path, path: Path, source: String, priority: Int, included: MutableSet<Path>): InstructionFile? {
        if (!Files.exists(path) || !Files.isRegularFile(path)) return null
        if (!staysInProject(root, path)) {
            logger.warn { "Skipped project instructions that lead outside the project: $path" }
            return null
        }
        val key = path.toAbsolutePath().normalize()
        // Already part of an earlier file through an import: loading it again would only repeat it.
        if (!included.add(key)) return null
        return try {
            val content = expandImports(root, key, readCapped(key), depth = 0, included = included).trim()
            if (content.isBlank()) return null
            val truncated = if (content.length > MAX_INSTRUCTION_CHARS) {
                content.take(MAX_INSTRUCTION_CHARS) + "\n... (truncated)"
            } else content
            logger.debug { "Loaded project instructions from $source (${truncated.length} chars)" }
            InstructionFile(source, truncated, priority)
        } catch (e: Exception) {
            logger.warn { "Failed to load project instructions from $path: ${e.message}" }
            null
        }
    }

    private fun readCapped(path: Path): String {
        val content = Files.readString(path).trim()
        return if (content.length > MAX_SINGLE_FILE_CHARS) {
            content.take(MAX_SINGLE_FILE_CHARS) + "\n... (truncated)"
        } else content
    }

    /**
     * Replaces each `@path` import of [file]'s [content] with the imported file's own content.
     * Left as written: imports in fenced code blocks and in backticks, a path that names no file,
     * a file outside the project (a path out of the project would hand any file of the machine
     * to the model), a file already included (this also ends a cycle), and imports nested deeper
     * than [MAX_IMPORT_DEPTH].
     */
    private fun expandImports(root: Path, file: Path, content: String, depth: Int, included: MutableSet<Path>): String {
        if (!content.contains('@')) return content
        var inFence = false
        return content.lines().joinToString("\n") { line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence
                line
            } else if (inFence) {
                line
            } else {
                // Even segments lie outside inline code spans.
                line.split('`').mapIndexed { index, segment ->
                    if (index % 2 == 1) segment
                    else IMPORT_TOKEN.replace(segment) { match -> expandImport(root, file, match, depth, included) }
                }.joinToString("`")
            }
        }
    }

    private fun expandImport(root: Path, file: Path, match: MatchResult, depth: Int, included: MutableSet<Path>): String {
        val token = match.groupValues[1]
        val pathText = token.trimEnd { it in TRAILING_PUNCTUATION }
        if (pathText.isEmpty()) return match.value
        val suffix = token.substring(pathText.length)
        val target = resolveImport(file, pathText) ?: return match.value
        if (!target.startsWith(root) || !staysInProject(root, target)) {
            logger.warn { "Skipped instruction import outside the project: @$pathText in $file" }
            return match.value
        }
        if (!Files.isRegularFile(target)) return match.value
        if (!isImportable(root, target)) {
            logger.warn { "Skipped instruction import that is not a text instruction file or is in .aiignore: @$pathText in $file" }
            return match.value
        }
        if (depth + 1 > MAX_IMPORT_DEPTH) {
            logger.debug { "Skipped instruction import deeper than $MAX_IMPORT_DEPTH levels: @$pathText in $file" }
            return match.value
        }
        if (!included.add(target)) {
            logger.debug { "Skipped instruction import already included: @$pathText in $file" }
            return match.value
        }
        return try {
            expandImports(root, target, readCapped(target), depth + 1, included) + suffix
        } catch (e: Exception) {
            logger.warn { "Failed to read instruction import $target: ${e.message}" }
            match.value
        }
    }

    private fun isImportable(root: Path, target: Path): Boolean {
        val extension = target.fileName.toString().substringAfterLast('.', "").lowercase()
        if (extension !in IMPORTABLE_EXTENSIONS) return false
        val relative = root.relativize(target).toString().replace('\\', '/')
        return AiIgnoreMatcher.load(root)?.isIgnored(relative, isDirectory = false) != true
    }

    private fun resolveImport(file: Path, pathText: String): Path? = try {
        val path = when {
            pathText == "~" || pathText.startsWith("~/") ->
                Path.of(System.getProperty("user.home")).resolve(pathText.removePrefix("~").removePrefix("/"))
            else -> file.parent.resolve(pathText)
        }
        path.toAbsolutePath().normalize()
    } catch (e: java.nio.file.InvalidPathException) {
        null
    }

    private fun loadConditionalRules(
        projectRoot: Path,
        activeFiles: List<String>
    ): List<ConditionalRule> {
        val rulesDir = projectRoot.resolve(".refio/rules")
        if (!Files.exists(rulesDir) || !Files.isDirectory(rulesDir)) return emptyList()

        val rules = mutableListOf<ConditionalRule>()

        try {
            Files.list(rulesDir)
                .filter { it.toString().endsWith(".md") }
                .sorted()
                .forEach { rulePath ->
                    try {
                        if (!staysInProject(projectRoot, rulePath)) {
                            logger.warn { "Skipped rule file that leads outside the project: $rulePath" }
                            return@forEach
                        }
                        val content = Files.readString(rulePath).trim()
                        if (content.isBlank()) return@forEach

                        val rule = parseRule(rulePath.fileName.toString().removeSuffix(".md"), content)
                        if (rule != null && shouldIncludeRule(rule, activeFiles)) {
                            rules.add(rule)
                        }
                    } catch (e: Exception) {
                        logger.warn { "Failed to parse rule file $rulePath: ${e.message}" }
                    }
                }
        } catch (e: Exception) {
            logger.warn { "Failed to list rules directory: ${e.message}" }
        }

        return rules
    }

    internal fun parseRule(name: String, content: String): ConditionalRule? {
        // Parse YAML frontmatter
        if (!content.startsWith("---")) {
            // No frontmatter — treat as always-apply rule
            return ConditionalRule(
                name = name,
                description = "",
                globs = emptyList(),
                alwaysApply = true,
                content = content.take(MAX_SINGLE_FILE_CHARS)
            )
        }

        val endIndex = content.indexOf("---", 3)
        if (endIndex < 0) return null

        val frontmatter = content.substring(3, endIndex).trim()
        val body = content.substring(endIndex + 3).trim()
        if (body.isBlank()) return null

        var description = ""
        var globs = emptyList<String>()
        var alwaysApply = false

        frontmatter.lines().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("description:") -> {
                    description = trimmed.substringAfter("description:").trim().removeSurrounding("\"")
                }
                trimmed.startsWith("globs:") -> {
                    val globValue = trimmed.substringAfter("globs:").trim().removeSurrounding("\"")
                    globs = globValue.split(",").map { it.trim() }.filter { it.isNotBlank() }
                }
                trimmed.startsWith("alwaysApply:") -> {
                    alwaysApply = trimmed.substringAfter("alwaysApply:").trim().toBoolean()
                }
            }
        }

        return ConditionalRule(
            name = name,
            description = description,
            globs = globs,
            alwaysApply = alwaysApply,
            content = body.take(MAX_SINGLE_FILE_CHARS)
        )
    }

    internal fun shouldIncludeRule(rule: ConditionalRule, activeFiles: List<String>): Boolean {
        // Always-apply rules are always included
        if (rule.alwaysApply) return true

        // Glob-based rules: include only while an active file matches
        if (rule.globs.isNotEmpty()) {
            return activeFiles.any { file -> matchesAnyGlob(file, rule.globs) }
        }

        // No globs + not alwaysApply + no description = manual only (skip)
        // Has description but no globs = agent-requested (include for now, let LLM decide)
        return rule.description.isNotBlank()
    }

    internal fun matchesAnyGlob(filePath: String, globs: List<String>): Boolean {
        val normalizedPath = filePath.replace('\\', '/')
        return globs.any { glob -> matchGlob(normalizedPath, glob.trim()) }
    }

    private fun matchGlob(path: String, glob: String): Boolean {
        // Convert glob to regex
        val regex = buildString {
            append("^")
            var i = 0
            while (i < glob.length) {
                when (glob[i]) {
                    '*' -> {
                        if (i + 1 < glob.length && glob[i + 1] == '*') {
                            // ** matches any path
                            if (i + 2 < glob.length && glob[i + 2] == '/') {
                                append("(.*/)?")
                                i += 3
                            } else {
                                append(".*")
                                i += 2
                            }
                        } else {
                            append("[^/]*")
                            i++
                        }
                    }
                    '?' -> { append("[^/]"); i++ }
                    '.' -> { append("\\."); i++ }
                    else -> { append(glob[i]); i++ }
                }
            }
            append("$")
        }

        return try {
            Regex(regex).matches(path) || Regex(regex).matches(path.substringAfterLast('/'))
        } catch (e: Exception) {
            false
        }
    }
}
