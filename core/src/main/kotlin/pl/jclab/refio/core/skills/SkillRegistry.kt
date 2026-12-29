package pl.jclab.refio.core.skills

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import pl.jclab.refio.core.config.RefioHome
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.tools.staysInProject
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

private val logger = dualLogger("SkillRegistry")

/**
 * A skill: instructions in `<dir>/<name>/SKILL.md`, optionally with scripts or reference files
 * next to it, loaded by the model (the `skill` tool) or by the user (`/name`) only when needed.
 */
data class SkillDefinition(
    val name: String,
    val description: String,
    val body: String,
    /** The skill's own directory, where the files next to SKILL.md live. */
    val directory: Path,
)

/**
 * Finds skills in, by priority: `<project>/.refio/skills`, `<project>/.claude/skills`,
 * `<project>/.agents/skills` and `skills` in the Refio home. A name found earlier wins, so a project
 * skill hides the user's skill of the same name.
 *
 * The directories are scanned again after [ttlMs], so a skill added while the session runs shows up
 * without a restart.
 */
class SkillRegistry(
    private val projectRoot: Path?,
    private val userSkillsDir: () -> Path = { RefioHome.resolve(SKILLS_DIR) },
    private val ttlMs: Long = DEFAULT_TTL_MS,
) {
    @Volatile
    private var cached: List<SkillDefinition> = emptyList()

    @Volatile
    private var loadedAt: Long = 0L

    /** The directories searched, highest priority first. */
    fun searchDirectories(): List<Path> =
        // listOf: a Path is Iterable<Path>, so `+ path` would add its name segments, not the path.
        projectDirectories() + listOf(userSkillsDir())

    private fun projectDirectories(): List<Path> =
        PROJECT_DIRS.mapNotNull { projectRoot?.resolve(it)?.resolve(SKILLS_DIR) }

    /** All skills, sorted by name. */
    fun list(): List<SkillDefinition> {
        val now = System.currentTimeMillis()
        if (loadedAt == 0L || now - loadedAt > ttlMs) {
            cached = scan()
            loadedAt = now
        }
        return cached
    }

    fun get(name: String): SkillDefinition? = list().firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    fun invalidate() {
        loadedAt = 0L
    }

    private fun scan(): List<SkillDefinition> {
        val found = LinkedHashMap<String, SkillDefinition>()
        val projectCount = projectDirectories().size
        searchDirectories().forEachIndexed { index, root ->
            if (!root.isDirectory()) return@forEachIndexed
            val children = runCatching { Files.list(root).use { stream -> stream.sorted().toList() } }
                .getOrElse {
                    logger.warn(it) { "Cannot list skills in $root" }
                    return@forEachIndexed
                }
            children.filter { it.isDirectory() }.forEach { dir ->
                val file = dir.resolve(SKILL_FILE)
                if (index < projectCount && projectRoot != null && !staysInProject(projectRoot, file)) {
                    logger.warn { "Skipping skill $file: it leads outside the project" }
                } else if (file.isRegularFile()) {
                    load(file)?.let { skill -> found.putIfAbsent(skill.name.lowercase(), skill) }
                }
            }
        }
        return found.values.sortedBy { it.name.lowercase() }
    }

    private fun load(file: Path): SkillDefinition? {
        return try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                logger.warn { "Skipping skill $file: larger than $MAX_FILE_BYTES bytes" }
                return null
            }
            parse(Files.readString(file, StandardCharsets.UTF_8), file.parent)
        } catch (e: SkillParseException) {
            logger.warn { "Skipping skill $file: ${e.message}" }
            null
        } catch (e: Exception) {
            logger.warn(e) { "Skipping skill $file: cannot read it" }
            null
        }
    }

    companion object {
        const val SKILL_FILE = "SKILL.md"
        private const val SKILLS_DIR = "skills"
        private val PROJECT_DIRS = listOf(".refio", ".claude", ".agents")
        private const val DEFAULT_TTL_MS = 5_000L
        private const val MAX_FILE_BYTES = 512L * 1024

        private val FRONTMATTER = Regex(
            "^\\s*---\\s*[\\r\\n]+(.*?)[\\r\\n]+---\\s*(?:[\\r\\n]+(.*))?$",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )

        /**
         * Parses SKILL.md text. `description` is required; `name` defaults to the directory name.
         *
         * @throws SkillParseException when the frontmatter is missing, is not valid YAML or has no description
         */
        fun parse(content: String, directory: Path): SkillDefinition {
            val match = FRONTMATTER.find(content.trimStart('﻿'))
                ?: throw SkillParseException("missing YAML frontmatter between --- lines")
            val frontmatter = try {
                Yaml(SafeConstructor(LoaderOptions())).load<Any?>(match.groupValues[1]) as? Map<*, *>
            } catch (e: Exception) {
                throw SkillParseException("invalid YAML frontmatter: ${e.message?.lineSequence()?.firstOrNull()}")
            } ?: throw SkillParseException("frontmatter is not a YAML map")
            val description = frontmatter["description"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw SkillParseException("missing required field: description")
            val name = frontmatter["name"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: directory.name
            return SkillDefinition(
                name = name,
                description = description.lines().joinToString(" ") { it.trim() }.trim(),
                body = match.groupValues[2].trim(),
                directory = directory.toAbsolutePath().normalize(),
            )
        }
    }
}

class SkillParseException(message: String) : Exception(message)
