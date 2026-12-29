package pl.jclab.refio.services.core

import pl.jclab.refio.core.security.ProjectTrust
import pl.jclab.refio.core.security.ProjectTrustDecision
import pl.jclab.refio.core.security.ProjectTrustService
import com.intellij.openapi.components.Service
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.tools.base.ToolRegistry
import pl.jclab.refio.core.tools.base.ToolFactory
import pl.jclab.refio.core.context.ContextProviderRegistry
import pl.jclab.refio.core.context.mcp.MCPManager
import pl.jclab.refio.core.utils.ProjectIdGenerator
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.tools.security.FileLimits
import java.io.File

/**
 * Core health state
 */
enum class CoreHealthState {
    CONNECTED,
    DEGRADED,
    DISCONNECTED
}

/**
 * Core health data
 */
data class CoreHealth(
    val state: CoreHealthState,
    val latencyMs: Int? = null,
    val port: Int = 0,
    val lastCheck: Long = System.currentTimeMillis()
)

/**
 * Application-level service managing embedded Kotlin core
 *
 * NOTE: Migrated from HTTP-based Python core to in-process Kotlin core.
 * No HTTP calls, no health checks needed - core runs in-process.
 */
@Service(Service.Level.APP)
class CoreConnectionManager : com.intellij.openapi.Disposable {
    private val logger = dualLogger("CoreConnectionManager")

    // Use proper coroutine scope for Application-level service
    private val cs = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Always CONNECTED since core is in-process
    private val _healthState = MutableStateFlow(CoreHealth(CoreHealthState.CONNECTED, latencyMs = 0))
    val healthState: StateFlow<CoreHealth> = _healthState.asStateFlow()

    private val router: CoreApiRouter

    // Cache for project-specific routers (one per project)
    private val projectRouters = mutableMapOf<String, CoreApiRouter>()
    private val projectRoutersLock = Any()

    /**
     * Whether a project's own commands (hooks, verify.command and MCP servers of its
     * `.refio/config.yaml`, the build check after AGENT turns) may run. One per IDE process, so
     * "trust for this session" lasts until the IDE closes.
     */
    val projectTrustService: ProjectTrustService by lazy { ProjectTrustService() }

    init {
        logger.info { "Initializing embedded Kotlin core" }

        try {
            // Initialize CoreApiRouter WITHOUT ToolRegistry (will be provided per-project)
            // ToolRegistry is project-specific and will be created by SessionManager
            router = CoreApiRouter(toolRegistry = null, projectRoot = null)

            // Initialize database
            val dbPath = getDbPath()
            logger.info { "Database path: $dbPath" }
            router.initialize(dbPath)

            // Initialize provider API keys from database to System properties
            logger.info { "Initializing provider API keys" }
            router.configRouter.initializeProviderKeys()

            // Load configuration from YAML file (if exists and DB is empty)
            logger.info { "Loading configuration from YAML file (if missing)" }
            router.configService.loadFromYamlIfMissing()

            // Initialize default configuration values (if missing after YAML load)
            logger.info { "Initializing default configuration values" }
            router.configService.initializeDefaults()

            // Initialize Context Provider Registry with IntelliJ-specific providers
            logger.info { "Initializing Context Provider Registry" }
            ContextProviderRegistry.providerFactory = { isIdeEnvironment ->
                // Reflection instead of direct calls: in IntelliJ 261 PluginId is a Kotlin
                // class with a Companion object, so `PluginId.getId(x)` compiles to
                // `PluginId.Companion.getId(x)`. In IntelliJ 241 PluginId is still a Java
                // class with a static `getId`, and has no Companion field — the direct
                // call throws NoSuchFieldError: Companion at load time. Reflection tries
                // the static first, then falls back to the companion accessor.
                val terminalAvailable = try {
                    val pluginIdClass = Class.forName("com.intellij.openapi.extensions.PluginId")
                    val pluginId = try {
                        pluginIdClass.getMethod("getId", String::class.java).invoke(null, "com.intellij.terminal")
                    } catch (_: NoSuchMethodException) {
                        val companion = pluginIdClass.getField("Companion").get(null)
                        companion.javaClass.getMethod("getId", String::class.java).invoke(companion, "com.intellij.terminal")
                    }
                    val pmcClass = Class.forName("com.intellij.ide.plugins.PluginManagerCore")
                    try {
                        pmcClass.getMethod("isPluginInstalled", pluginIdClass).invoke(null, pluginId) as Boolean
                    } catch (_: NoSuchMethodException) {
                        val companion = pmcClass.getField("Companion").get(null)
                        companion.javaClass.getMethod("isPluginInstalled", pluginIdClass).invoke(companion, pluginId) as Boolean
                    }
                } catch (_: Exception) { false }

                buildList {
                    // Phase 1: MVP - Basic file providers
                    add(pl.jclab.refio.core.context.providers.OpenFilesContextProvider())
                    add(pl.jclab.refio.core.context.providers.FileContextProvider())
                    add(pl.jclab.refio.core.context.providers.RecentFilesContextProvider())
                    // Phase 2: Extended file system and clipboard
                    add(pl.jclab.refio.core.context.providers.CurrentFileContextProvider())
                    add(pl.jclab.refio.core.context.providers.FolderContextProvider())
                    add(pl.jclab.refio.core.context.providers.ClipboardContextProvider())
                    // Phase 3: IDE integration
                    if (isIdeEnvironment && terminalAvailable) {
                        add(pl.jclab.refio.core.context.providers.TerminalContextProvider())
                    }
                    add(pl.jclab.refio.core.context.providers.ProblemsContextProvider())
                    add(pl.jclab.refio.core.context.providers.GitDiffContextProvider())
                    // Phase 4: Advanced features
                    add(pl.jclab.refio.core.context.providers.CodebaseContextProvider())
                    add(
                        pl.jclab.refio.core.context.providers.UrlContextProvider(
                            networkPolicyFor = { pl.jclab.refio.core.security.NetworkPolicy.forProject(it) },
                            urlPolicy = pl.jclab.refio.core.security.UrlPolicy.withConfig(router.configService)
                        )
                    )
                    add(pl.jclab.refio.core.context.providers.GrepSearchContextProvider())
                    add(pl.jclab.refio.core.context.providers.GitCommitContextProvider())
                    add(pl.jclab.refio.core.context.providers.DocsContextProvider())
                }
            }
            ContextProviderRegistry.initialize()

            // Initialize MCP Manager
            logger.info { "Initializing MCP Manager" }
            MCPManager.initialize()

            logger.info { "Embedded core initialized successfully (without ToolRegistry)" }
            logger.warn { "ToolRegistry should be initialized per-project by SessionManager" }

            // Update health state to CONNECTED
            _healthState.value = CoreHealth(
                state = CoreHealthState.CONNECTED,
                latencyMs = 0,
                port = 0 // No port for in-process calls
            )
        } catch (e: Exception) {
            logger.error(e) { "Failed to initialize embedded core" }
            _healthState.value = CoreHealth(
                state = CoreHealthState.DISCONNECTED,
                latencyMs = null
            )
            throw e
        }
    }

    /**
     * Get database path for storing plugin data
     */
    private fun getDbPath(): String {
        val userHome = System.getProperty("user.home")
        val dbDir = File(userHome, ".refio/data")

        if (!dbDir.exists()) {
            dbDir.mkdirs()
            logger.info { "Created database directory: ${dbDir.absolutePath}" }
        }

        return File(dbDir, "database.sqlite").absolutePath
    }

    /**
     * Get the base API router for making in-process API calls.
     *
     * NOTE: This router doesn't have ToolRegistry or projectRoot.
     * For project-specific operations, create a new CoreApiRouter with
     * project-specific ToolRegistry and projectRoot.
     */
    fun getApiRouter(): CoreApiRouter {
        return router
    }

    /**
     * Get or create a cached project-specific API router with ToolRegistry.
     * Uses caching to avoid recreating routers and re-initializing database.
     *
     * @param projectRoot Project root directory (from project.basePath)
     * @return CoreApiRouter configured for the project (cached)
     */
    fun getOrCreateProjectRouter(
        projectRoot: java.nio.file.Path,
        ideProject: com.intellij.openapi.project.Project? = null
    ): CoreApiRouter {
        val absolutePath = projectRoot.toAbsolutePath().toString()

        // Serialize so concurrent startup callers (RefioMainPanel, ProjectStartupActivity,
        // RagIndexingStartup) don't each build a full router in parallel — that caused
        // three simultaneous PromptsService.initializeDefaults() runs contending on
        // SQLite locks and the UI hanging on "Initializing Refio…".
        synchronized(projectRoutersLock) {
            projectRouters[absolutePath]?.let { cachedRouter ->
                logger.debug { "Using cached router for project: $absolutePath" }
                if (ideProject != null && !cachedRouter.hasIdeProject()) {
                    logger.info { "Recreating cached router with IDE project for: $absolutePath" }
                    val refreshedRouter = createProjectRouterInternal(projectRoot, ideProject)
                    projectRouters[absolutePath] = refreshedRouter
                    // The replaced router still holds HTTP clients and background scopes. This runs
                    // at startup, before any turn, so nothing is using it.
                    runCatching { cachedRouter.close() }
                        .onFailure { logger.warn { "Failed to close replaced router: ${it.message}" } }
                    val projectId = ProjectIdGenerator.generate(projectRoot)
                    MCPManager.setToolRegistry(projectId, refreshedRouter.getToolRegistry())
                    return refreshedRouter
                }
                val projectId = ProjectIdGenerator.generate(projectRoot)
                MCPManager.setToolRegistry(projectId, cachedRouter.getToolRegistry())
                return cachedRouter
            }

            logger.info { "Creating new router for project: $absolutePath" }
            val projectRouter = createProjectRouterInternal(projectRoot, ideProject)
            projectRouters[absolutePath] = projectRouter
            return projectRouter
        }
    }

    /**
     * Internal method to create a project-specific API router.
     */
    private fun createProjectRouterInternal(
        projectRoot: java.nio.file.Path,
        ideProject: com.intellij.openapi.project.Project? = null
    ): CoreApiRouter {
        logger.info { "Creating project-specific router for projectRoot=$projectRoot (absolute=${projectRoot.toAbsolutePath()})" }

        // Create NEW project-specific ToolRegistry (not shared)
        val toolRegistry = ToolRegistry()
        logger.info { "Created new ToolRegistry for project: $projectRoot" }
        val projectId = ProjectIdGenerator.generate(projectRoot)

        // Get required services from base router
        val llmClient = router.llmClient
        val configService = router.configService
        val promptsService = router.promptsService
        val taskRepository = router.taskRepository

        val maxFileSizeBytes = configService.getTyped(ConfigKeys.MAX_FILE_SIZE).toLong() * 1024 * 1024
        val fileLimits = FileLimits(maxFileSize = maxFileSizeBytes)

        // IDE-backed structural refactoring (PSI rename / find usages) when a Project is
        // available; the text fallback engine handles files the IDE cannot resolve.
        val structuralRefactorer = ideProject?.let { project ->
            val sandbox = pl.jclab.refio.core.tools.PathSandbox.withConfig(projectRoot, configService)
            PsiStructuralRefactorer(
                project = project,
                projectRoot = projectRoot.toAbsolutePath().normalize(),
                fallback = pl.jclab.refio.core.tools.refactor.TextStructuralRefactorer(sandbox, fileLimits)
            )
        }

        val toolFactory = ToolFactory(
            projectRoot = projectRoot,
            toolRegistry = toolRegistry,
            llmClient = llmClient,
            configService = configService,
            promptsService = promptsService,
            taskRepository = taskRepository,
            fileLimits = fileLimits,
            structuralRefactorer = structuralRefactorer
        )
        val tools = toolFactory.createAllTools()

        tools.forEach { tool ->
            toolRegistry.register(tool)
            logger.info { "Registered tool for project: ${tool.name} (${tool.mode})" }
        }

        // The project's own commands follow the user's trust decision; attached before the
        // router reads the project's config so nothing of it runs before the decision.
        val trust = projectTrustService.attach(projectRoot)
        logger.info { "Project trust for $projectRoot: ${trust.state}" }

        // Create new router with ToolRegistry, projectRoot, and ideProject
        val projectRouter = CoreApiRouter(toolRegistry, projectRoot, ideProject)

        // Initialize with same database
        val dbPath = getDbPath()
        projectRouter.initialize(dbPath)

        logger.info { "Project-specific router created with ${toolRegistry.size()} tools" }

        // Initialize MCP for this project (loads configs, registers providers/tools)
        MCPManager.initialize(projectId, toolRegistry)
        return projectRouter
    }

    /**
     * Records the user's trust answer for [projectRoot] and applies it to the project's router from
     * its next turn on.
     *
     * @throws IllegalStateException when the decisions file cannot be read and is therefore not overwritten.
     */
    fun decideProjectTrust(projectRoot: java.nio.file.Path, decision: ProjectTrustDecision): ProjectTrust {
        val trust = projectTrustService.decide(projectRoot, decision)
        reapplyProjectConfig(projectRoot)
        return trust
    }

    /** Forgets the trust answer for [projectRoot] and applies that to the project's router at once. */
    fun revokeProjectTrust(projectRoot: java.nio.file.Path): ProjectTrust {
        val trust = projectTrustService.revoke(projectRoot)
        reapplyProjectConfig(projectRoot)
        return trust
    }

    private fun reapplyProjectConfig(projectRoot: java.nio.file.Path) {
        val cached = synchronized(projectRoutersLock) { projectRouters[projectRoot.toAbsolutePath().toString()] }
        cached?.configService?.reapplyProjectConfig()
    }

    /**
     * Get the database path
     */
    fun getDatabasePath(): String {
        return getDbPath()
    }

    /**
     * Re-synchronize provider API keys from database to System properties.
     * Call this after updating API keys in Settings UI to ensure they're immediately available.
     *
     * Note: This is also called automatically by CoreApiRouter.updateConfig() when provider
     * settings are updated, but this method provides explicit control when needed.
     */
    fun resyncProviderKeys() {
        logger.info { "Re-synchronizing provider API keys from database" }
        router.configRouter.initializeProviderKeys()
        logger.info { "Provider API keys re-synchronized" }
    }

    /**
     * Release everything held for a project that is being closed.
     *
     * Without this, every project opened in a session kept its whole router graph - HTTP clients,
     * caches, background scopes - plus its MCP child processes alive until the IDE exited.
     */
    fun closeProject(projectRoot: java.nio.file.Path) {
        val absolutePath = projectRoot.toAbsolutePath().toString()
        val removed = synchronized(projectRoutersLock) { projectRouters.remove(absolutePath) } ?: return

        logger.info { "Closing project router: $absolutePath" }
        runCatching { MCPManager.shutdown(ProjectIdGenerator.generate(projectRoot)) }
            .onFailure { logger.warn { "MCP shutdown failed for $absolutePath: ${it.message}" } }
        runCatching { removed.close() }
            .onFailure { logger.warn { "Router close failed for $absolutePath: ${it.message}" } }
    }

    /**
     * Dispose resources
     */
    override fun dispose() {
        projectRouters.values.forEach { router ->
            runCatching { router.close() }
                .onFailure { logger.warn { "Failed to close project router: ${it.message}" } }
        }
        projectRouters.clear()
        runCatching { router.close() }
            .onFailure { logger.warn { "Failed to close app router: ${it.message}" } }
        cs.cancel()
    }

    companion object {
        fun getInstance(): CoreConnectionManager {
            return com.intellij.openapi.components.service()
        }
    }
}
