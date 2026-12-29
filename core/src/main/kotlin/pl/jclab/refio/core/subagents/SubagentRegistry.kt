package pl.jclab.refio.core.subagents

import pl.jclab.refio.core.prompts.ContextMentions
import pl.jclab.refio.core.registry.DefinitionScope
import pl.jclab.refio.core.registry.FileBasedRegistry
import pl.jclab.refio.core.subagents.models.SubagentDefinition
import pl.jclab.refio.core.subagents.models.SubagentExecutionMode
import pl.jclab.refio.core.subagents.models.SubagentScope
import pl.jclab.refio.core.tools.staysInProject
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.exists

/**
 * Rejestr subagentów z lazy loading i cache.
 *
 * Hierarchia rozwiązywania (od najwyższego priorytetu):
 * 1. Projekt: .refio/agents/<name>.md
 * 2. User: ~/.refio/agents/<name>.md
 * 3. Built-in: zasoby wbudowane (resources/subagents/)
 *
 * Przy konflikcie nazw, subagent z wyższego poziomu nadpisuje niższy.
 */
class SubagentRegistry(
    private val projectRootPath: Path,
    private val parser: SubagentParser = SubagentParser()
) : FileBasedRegistry<SubagentDefinition>("subagents", projectRootPath) {

    /**
     * In-memory storage for temporary (session-lifetime) subagents.
     * Highest priority in lookup: TEMPORARY > PROJECT > USER > BUILTIN.
     */
    private val temporaryItems = ConcurrentHashMap<String, SubagentDefinition>()

    /**
     * Katalog subagentów w projekcie.
     */
    val projectAgentsDir: Path
        get() = projectRootPath.resolve(".refio/agents")

    /**
     * Katalog subagentów użytkownika.
     */
    val userAgentsDir: Path
        get() = Path.of(System.getProperty("user.home"), ".refio", "agents")

    // ==========================================
    // FileBasedRegistry overrides
    // ==========================================

    override fun parseFile(content: String, sourcePath: Path?, scope: DefinitionScope): SubagentDefinition {
        val subagentScope = when (scope) {
            DefinitionScope.BUILTIN -> SubagentScope.BUILTIN
            DefinitionScope.USER -> SubagentScope.USER
            DefinitionScope.PROJECT -> SubagentScope.PROJECT
        }
        val definition = parser.parse(content, sourcePath, subagentScope)
        // The loader logs the failure and skips the file.
        require(!ContextMentions.isReserved(definition.name)) { reservedNameMessage(definition.name) }
        return definition
    }

    override fun getName(item: SubagentDefinition): String = item.name

    override fun isEnabled(item: SubagentDefinition): Boolean = item.enabled

    /**
     * Override to add legacy fallback when classpath discovery finds nothing.
     */
    override fun discoverBuiltinResources(): List<String> {
        val discovered = super.discoverBuiltinResources()
        if (discovered.isNotEmpty()) return discovered

        // Legacy fallback to keep backward compatibility if discovery fails in uncommon environments.
        logger.warn { "Builtin discovery failed, using legacy fallback list" }
        return listOf("subagents/security-engineer.md", "subagents/code-reviewer.md")
    }

    /**
     * Override loadAll to use subagent-specific directories.
     * Subagents use "subagents/" for builtin resources but "agents/" for user/project directories.
     */
    override fun loadAll() {
        val nextBuiltin = ConcurrentHashMap<String, SubagentDefinition>()
        val nextUser = ConcurrentHashMap<String, SubagentDefinition>()
        val nextProject = ConcurrentHashMap<String, SubagentDefinition>()

        // Layer 1: Builtin (from resources/subagents/)
        loadBuiltinResourcesInto(nextBuiltin)

        // Layer 2: User files (~/.refio/agents/)
        loadFromDirectory(userAgentsDir, DefinitionScope.USER, nextUser)

        // Layer 3: Project files (.refio/agents/)
        loadFromDirectory(projectAgentsDir, DefinitionScope.PROJECT, nextProject)

        builtinItems = nextBuiltin
        userFileItems = nextUser
        projectFileItems = nextProject
    }

    // ==========================================
    // TEMPORARY scope support
    // ==========================================

    /**
     * Register a temporary (in-memory, session-lifetime) subagent.
     * Temporary agents have highest lookup priority.
     */
    fun registerTemporary(definition: SubagentDefinition) {
        require(!ContextMentions.isReserved(definition.name)) { reservedNameMessage(definition.name) }
        val def = definition.copy(scope = SubagentScope.TEMPORARY, sourcePath = null)
        temporaryItems[def.name.lowercase()] = def
        logger.info { "Registered temporary subagent: ${def.name}" }
    }

    /**
     * Clear all temporary subagents (call on session close).
     */
    fun clearTemporary() {
        val count = temporaryItems.size
        temporaryItems.clear()
        if (count > 0) {
            logger.info { "Cleared $count temporary subagents" }
        }
    }

    // ==========================================
    // Override base class lookup to include TEMPORARY layer
    // ==========================================

    /**
     * Priority: TEMPORARY > PROJECT > USER > BUILTIN
     */
    override fun get(name: String): SubagentDefinition? {
        refreshIfNeeded()
        val key = name.lowercase()
        return temporaryItems[key] ?: projectFileItems[key] ?: userFileItems[key] ?: builtinItems[key]
    }

    /**
     * Merged view including temporary agents.
     */
    override fun getAll(includeDisabled: Boolean): List<SubagentDefinition> {
        refreshIfNeeded()
        val merged = LinkedHashMap<String, SubagentDefinition>()
        builtinItems.forEach { (k, v) -> merged[k] = v }
        userFileItems.forEach { (k, v) -> merged[k] = v }
        projectFileItems.forEach { (k, v) -> merged[k] = v }
        temporaryItems.forEach { (k, v) -> merged[k] = v }
        return merged.values
            .let { if (includeDisabled) it.toList() else it.filter { item -> isEnabled(item) } }
    }

    // ==========================================
    // PUBLIC API — subagent-specific
    // ==========================================

    /**
     * Pobiera wszystkie dostępne subagenty.
     * Cache jest odświeżany automatycznie po upływie TTL.
     *
     * @param includeDisabled Czy uwzględnić wyłączone subagenty (dla panelu administracyjnego)
     * @return Lista subagentów posortowana wg priorytetu (malejąco)
     */
    fun getAllSubagents(includeDisabled: Boolean = false): List<SubagentDefinition> {
        return getAll(includeDisabled).sortedByDescending { it.priority }
    }

    /**
     * Pobiera subagenta po nazwie.
     *
     * @param name Nazwa subagenta (case-insensitive)
     * @return Definicja subagenta lub null jeśli nie znaleziono
     */
    fun getSubagent(name: String): SubagentDefinition? {
        return get(name)
    }

    /**
     * Sprawdza czy subagent istnieje.
     */
    fun exists(name: String): Boolean {
        return get(name) != null
    }

    /**
     * Wyszukuje subagentów pasujących do opisu/słów kluczowych.
     * Używane do auto-delegacji.
     *
     * @param keywords Słowa kluczowe do wyszukania
     * @return Lista pasujących subagentów posortowana wg priorytetu
     */
    fun findByKeywords(keywords: List<String>): List<SubagentDefinition> {
        if (keywords.isEmpty()) return emptyList()

        val keywordsLower = keywords.map { it.lowercase() }

        return getAllSubagents().filter { agent ->
            val agentText = "${agent.name} ${agent.description}".lowercase()
            keywordsLower.any { keyword -> agentText.contains(keyword) }
        }
    }

    // ==========================================
    // CRUD — subagent-specific
    // ==========================================

    /**
     * Tworzy nowego subagenta (zapisuje do pliku).
     *
     * @param definition Definicja do zapisania
     * @param targetScope Gdzie zapisać (PROJECT lub USER)
     * @return Zapisana definicja z zaktualizowaną ścieżką
     */
    fun createSubagent(definition: SubagentDefinition, targetScope: SubagentScope): SubagentDefinition {
        require(targetScope != SubagentScope.BUILTIN) { "Cannot create builtin subagent" }

        val targetDir = when (targetScope) {
            SubagentScope.PROJECT -> projectAgentsDir
            SubagentScope.USER -> userAgentsDir
            else -> throw IllegalArgumentException("Invalid scope")
        }

        validateName(definition.name)
        val targetFile = resolveInside(targetDir, "${definition.name}.md")
        requireInProject(targetFile, targetScope)
        Files.createDirectories(targetDir)

        if (targetFile.exists()) {
            throw SubagentAlreadyExistsException("Subagent already exists: ${definition.name}")
        }

        val content = buildSubagentFileContent(definition)
        Files.writeString(targetFile, content)

        val saved = definition.copy(sourcePath = targetFile, scope = targetScope)
        val targetMap = when (targetScope) {
            SubagentScope.PROJECT -> projectFileItems
            SubagentScope.USER -> userFileItems
            else -> builtinItems
        }
        targetMap[saved.name.lowercase()] = saved

        logger.info { "Created subagent: ${saved.name} at $targetFile" }
        return saved
    }

    /**
     * Aktualizuje istniejącego subagenta.
     */
    fun updateSubagent(definition: SubagentDefinition): SubagentDefinition {
        val sourcePath = definition.sourcePath
            ?: throw IllegalArgumentException("Cannot update subagent without source path")

        validateStoredPath(sourcePath, definition.scope)
        if (!sourcePath.exists()) {
            throw SubagentNotFoundException("Subagent file not found: $sourcePath")
        }

        val content = buildSubagentFileContent(definition)
        Files.writeString(sourcePath, content)

        val targetMap = when (definition.scope) {
            SubagentScope.PROJECT -> projectFileItems
            SubagentScope.USER -> userFileItems
            SubagentScope.BUILTIN -> builtinItems
            SubagentScope.TEMPORARY -> temporaryItems
        }
        targetMap[definition.name.lowercase()] = definition

        logger.info { "Updated subagent: ${definition.name}" }
        return definition
    }

    /**
     * Usuwa subagenta.
     */
    fun deleteSubagent(name: String): Boolean {
        val definition = getSubagent(name)
            ?: throw SubagentNotFoundException("Subagent not found: $name")

        if (definition.scope == SubagentScope.BUILTIN) {
            throw IllegalArgumentException("Cannot delete builtin subagent")
        }

        // Temporary agents: just remove from in-memory map
        if (definition.scope == SubagentScope.TEMPORARY) {
            temporaryItems.remove(name.lowercase())
            logger.info { "Deleted temporary subagent: $name" }
            return true
        }

        val sourcePath = definition.sourcePath
            ?: throw IllegalArgumentException("Cannot delete subagent without source path")

        validateStoredPath(sourcePath, definition.scope)
        val deleted = Files.deleteIfExists(sourcePath)
        if (deleted) {
            val targetMap = when (definition.scope) {
                SubagentScope.PROJECT -> projectFileItems
                SubagentScope.USER -> userFileItems
                SubagentScope.BUILTIN -> builtinItems
                SubagentScope.TEMPORARY -> temporaryItems
            }
            targetMap.remove(name.lowercase())
            logger.info { "Deleted subagent: $name" }
        }

        return deleted
    }

    /**
     * Buduje zawartość pliku .md dla subagenta.
     */
    private fun validateName(name: String) {
        require(name.matches(Regex("^[a-z0-9]+(?:-[a-z0-9]+)*$"))) {
            "Invalid subagent name: $name"
        }
        require(!ContextMentions.isReserved(name)) { reservedNameMessage(name) }
    }

    companion object {
        fun reservedNameMessage(name: String): String =
            "Subagent name '$name' is taken by the @$name context reference; pick another name"
    }

    private fun resolveInside(directory: Path, fileName: String): Path {
        val normalizedDirectory = directory.toAbsolutePath().normalize()
        val resolved = normalizedDirectory.resolve(fileName).normalize()
        require(resolved.startsWith(normalizedDirectory)) { "Subagent path escapes registry directory" }
        return resolved
    }

    /** A project may ship its agents folder or an agent file as a link out of the project. */
    private fun requireInProject(file: Path, scope: SubagentScope) {
        require(scope != SubagentScope.PROJECT || staysInProject(projectRootPath, file)) {
            "Subagent file not changed: $file is a link that leads outside the project"
        }
    }

    private fun validateStoredPath(path: Path, scope: SubagentScope) {
        val directory = when (scope) {
            SubagentScope.PROJECT -> projectAgentsDir
            SubagentScope.USER -> userAgentsDir
            else -> throw IllegalArgumentException("Scope $scope does not have a writable registry directory")
        }.toAbsolutePath().normalize()
        val normalized = path.toAbsolutePath().normalize()
        require(normalized.startsWith(directory)) { "Subagent path escapes registry directory" }
        requireInProject(normalized, scope)
        if (normalized.exists()) {
            require(normalized.toRealPath().startsWith(directory.toRealPath())) {
                "Subagent path escapes registry directory through a symbolic link"
            }
        }
    }

    private fun buildSubagentFileContent(definition: SubagentDefinition): String {
        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("name: ${yamlScalar(definition.name)}")
        sb.appendLine("description: ${yamlScalar(definition.description)}")

        definition.allowedTools?.let { tools ->
            if (tools.isNotEmpty()) {
                sb.appendLine("tools: ${tools.joinToString(", ") { SubagentParser.refioToClaudeCodeToolName(it) }}")
            }
        }

        definition.disallowedTools?.let { tools ->
            if (tools.isNotEmpty()) {
                sb.appendLine("disallowedTools: ${tools.joinToString(", ") { SubagentParser.refioToClaudeCodeToolName(it) }}")
            }
        }

        if (definition.model != "default") {
            sb.appendLine("model: ${yamlScalar(definition.model)}")
        }

        definition.reasoningEffort?.let { effort ->
            if (effort.isNotBlank()) {
                sb.appendLine("reasoningEffort: ${yamlScalar(effort)}")
            }
        }

        if (definition.skills.isNotEmpty()) {
            sb.appendLine("skills: [${definition.skills.joinToString(", ") { yamlScalar(it) }}]")
        }

        if (!definition.enabled) {
            sb.appendLine("enabled: false")
        }

        if (definition.priority != 0) {
            sb.appendLine("priority: ${definition.priority}")
        }

        if (definition.executionMode != SubagentExecutionMode.SINGLE_SHOT) {
            sb.appendLine("executionMode: multi_step")
            sb.appendLine("maxSteps: ${definition.maxSteps}")
        }

        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine(definition.systemPrompt)

        return sb.toString()
    }

    private fun yamlScalar(value: String): String {
        val needsQuoting = value.isEmpty() ||
            value.first().isWhitespace() ||
            value.last().isWhitespace() ||
            value.any { it in ":{}[],&*#?|-<>=!%@`\"'\n\r" }
        if (!needsQuoting) return value
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
        return "\"$escaped\""
    }
}

/**
 * Wyjątek: subagent już istnieje.
 */
class SubagentAlreadyExistsException(message: String) : Exception(message)

/**
 * Wyjątek: subagent nie znaleziony.
 */
class SubagentNotFoundException(message: String) : Exception(message)

/**
 * Wyjątek: subagent jest wyłączony.
 */
class SubagentDisabledException(message: String) : Exception(message)
