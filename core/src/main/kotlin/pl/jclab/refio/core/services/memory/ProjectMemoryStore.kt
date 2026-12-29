package pl.jclab.refio.core.services.memory

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.jclab.refio.core.config.RefioHome
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.tools.FileLockManager
import pl.jclab.refio.core.tools.staysInProject
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

private val logger = dualLogger("ProjectMemoryStore")

/** Which memory file an entry belongs to. */
enum class MemoryScope(val id: String) {
    /** `<project>/.refio/memory.md`: facts about this project, shared by everyone working in it. */
    PROJECT("project"),

    /** `memory.md` in the Refio home: the user's own preferences, shared by all projects. */
    USER("user");

    companion object {
        fun parse(value: String?): MemoryScope? =
            if (value.isNullOrBlank()) PROJECT else entries.firstOrNull { it.id.equals(value.trim(), ignoreCase = true) }
    }
}

/**
 * The two Markdown memory files that carry durable facts from one session to the next.
 *
 * Every read goes to disk, so an edit made by hand or by another session shows up in the next
 * turn. Writes are serialized per file through [FileLockManager] and create the directory when it
 * does not exist yet.
 */
class ProjectMemoryStore(
    private val projectRoot: Path?,
    private val userHome: () -> Path = { RefioHome.resolve() },
) {

    /** The file of [scope], or null for [MemoryScope.PROJECT] when there is no project. */
    fun path(scope: MemoryScope): Path? = when (scope) {
        MemoryScope.PROJECT -> projectRoot?.resolve(PROJECT_DIR)?.resolve(FILE_NAME)
        MemoryScope.USER -> userHome().resolve(FILE_NAME)
    }

    /** The file's text, or null when it does not exist or cannot be read. */
    fun read(scope: MemoryScope): String? {
        val file = path(scope) ?: return null
        if (!Files.isRegularFile(file)) return null
        if (leavesProject(scope, file)) {
            logger.warn { "Project memory not read, it leads outside the project: $file" }
            return null
        }
        return runCatching { Files.readString(file, StandardCharsets.UTF_8) }.getOrNull()
    }

    /** Appends `- <text> (<date>)` as a new line and returns the file written. */
    suspend fun add(scope: MemoryScope, text: String, date: LocalDate = LocalDate.now()): Path {
        val file = path(scope) ?: throw IllegalStateException("No project is open, so there is no project memory")
        val entry = text.lines().joinToString(" ") { it.trim() }.trim()
        require(entry.isNotEmpty()) { "Memory entry is empty" }
        return withContext(Dispatchers.IO) {
            FileLockManager.withFileLock(file.toString()) {
                requireInProject(scope, file)
                Files.createDirectories(file.parent)
                val current = if (Files.isRegularFile(file)) Files.readString(file, StandardCharsets.UTF_8) else ""
                val separator = if (current.isEmpty() || current.endsWith("\n")) "" else "\n"
                Files.writeString(file, current + separator + "- $entry ($date)\n", StandardCharsets.UTF_8)
                file
            }
        }
    }

    /** Deletes every line that contains [text] exactly and returns how many were deleted. */
    suspend fun remove(scope: MemoryScope, text: String): Int {
        require(text.isNotBlank()) { "Text to remove is empty" }
        val file = path(scope) ?: return 0
        return withContext(Dispatchers.IO) {
            FileLockManager.withFileLock(file.toString()) {
                if (!Files.isRegularFile(file)) return@withFileLock 0
                requireInProject(scope, file)
                val lines = Files.readString(file, StandardCharsets.UTF_8).split("\n")
                val kept = lines.filterNot { it.contains(text) }
                val removed = lines.size - kept.size
                if (removed > 0) {
                    Files.writeString(file, kept.joinToString("\n"), StandardCharsets.UTF_8)
                }
                removed
            }
        }
    }

    /** The user's own memory may link anywhere; the project's must stay in the project. */
    private fun leavesProject(scope: MemoryScope, file: Path): Boolean =
        scope == MemoryScope.PROJECT && projectRoot != null && !staysInProject(projectRoot, file)

    private fun requireInProject(scope: MemoryScope, file: Path) {
        require(!leavesProject(scope, file)) {
            "Project memory not written: $file is a link that leads outside the project"
        }
    }

    /** Both files with their paths, for the `/memory` command. */
    fun describe(): String = buildString {
        MemoryScope.entries.forEach { scope ->
            val file = path(scope)
            if (isNotEmpty()) append("\n\n")
            append(if (scope == MemoryScope.PROJECT) "Project memory: " else "User memory: ")
            if (file == null) {
                append("(no project open)")
                return@forEach
            }
            append(file)
            val content = read(scope)?.trim()
            append("\n")
            append(if (content.isNullOrEmpty()) "(empty)" else content)
        }
    }

    companion object {
        const val FILE_NAME = "memory.md"
        private const val PROJECT_DIR = ".refio"
    }
}
