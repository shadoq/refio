package pl.jclab.refio.cli

import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.config.RefioHome
import pl.jclab.refio.core.context.ContextProviderRegistry
import pl.jclab.refio.core.context.mcp.MCPManager
import pl.jclab.refio.core.context.mcp.MCPServerConfig
import pl.jclab.refio.core.context.providers.ClipboardContextProvider
import pl.jclab.refio.core.context.providers.UrlContextProvider
import pl.jclab.refio.core.context.providers.standalone.*
import pl.jclab.refio.core.project.StandaloneProjectHandle
import pl.jclab.refio.core.security.NetworkPolicy
import pl.jclab.refio.core.security.UrlPolicy
import pl.jclab.refio.core.security.ProjectTrust
import pl.jclab.refio.core.security.ProjectTrustDecision
import pl.jclab.refio.core.security.ProjectTrustService
import pl.jclab.refio.core.utils.ProjectIdGenerator
import pl.jclab.refio.core.logging.dualLogger
import java.io.File
import java.nio.file.Path

private val logger = dualLogger("StandaloneCoreBootstrap")

/**
 * Initializes the Refio core layer without IntelliJ Platform SDK.
 *
 * This is the standalone counterpart of CoreConnectionManager.
 * It performs the same two-tier initialization:
 * 1. App-level router (shared database, config, LLM client)
 * 2. Project-level router (project-specific tools, context)
 *
 * Usage:
 * ```
 * val bootstrap = StandaloneCoreBootstrap(projectPath)
 * val router = bootstrap.initialize()
 * // ... use router ...
 * bootstrap.shutdown()
 * ```
 */
class StandaloneCoreBootstrap(
    private val projectPath: Path,
    /**
     * Run-scope config overrides from `--config` / `--config-file`. Threaded into the
     * app router and forwarded to the project router. Highest priority, read-only, never persisted.
     */
    private val runConfigOverrides: Map<String, String> = emptyMap(),
    /**
     * MCP servers declared for this run only (`--mcp-server`). Connected like stored servers but
     * never written to the database, so a test run leaves no server behind.
     */
    private val runScopeMcpServers: List<MCPServerConfig> = emptyList(),
    /** Where `run_terminal_command` runs its commands (an ACP client's terminal); null = local processes. */
    private val commandRunner: pl.jclab.refio.core.tools.CommandRunner? = null,
    /** `--trust` (true) or `--no-trust` (false) for this run only; null when neither was given. */
    private val trustOverride: Boolean? = null,
    private val backgroundJob: Boolean = false,
) {
    private var appRouter: CoreApiRouter? = null

    /** Decides whether the project's own commands run; created in [initialize], after `--refio-home` applied. */
    var trustService: ProjectTrustService? = null
        private set

    /** The project's trust as it was when the core started. */
    var projectTrust: ProjectTrust = ProjectTrust.NOT_NEEDED
        private set
    private var projectRouter: CoreApiRouter? = null
    private var mcpProjectId: String? = null

    val router: CoreApiRouter
        get() = projectRouter ?: throw IllegalStateException("Not initialized. Call initialize() first.")

    /**
     * Initialize the core layer: database, config, tools, context providers.
     *
     * Mirrors CoreConnectionManager initialization sequence:
     * 1. Create app-level router (shared services)
     * 2. Initialize database
     * 3. Load config from YAML
     * 4. Initialize context providers (non-IDE)
     * 5. Create project-level router with tools
     */
    fun initialize(): CoreApiRouter {
        val absolutePath = projectRoot
        logger.info { "Initializing standalone core for project: $absolutePath" }

        val projectHandle = StandaloneProjectHandle(absolutePath)

        // Ensure project .refio dir exists for project-local config files
        val refioDir = absolutePath.resolve(".refio").toFile()
        if (!refioDir.exists()) refioDir.mkdirs()

        // 1. Database path: <refio home>/data/database.sqlite (shared across projects)
        val refioDataDir = RefioHome.resolve("data").toFile()
        if (!refioDataDir.exists()) refioDataDir.mkdirs()
        val dbPath = File(refioDataDir, "database.sqlite").absolutePath

        // 2. App-level router (no tools, no project root — shared services).
        //    Run-scope overrides flow here and are forwarded to the project router below.
        val appRouter = CoreApiRouter(
            toolRegistry = null,
            projectRoot = null,
            runConfigOverrides = runConfigOverrides
        )
        appRouter.initialize(dbPath)
        this.appRouter = appRouter

        // 3. Initialize provider API keys from database → System properties
        appRouter.configRouter.initializeProviderKeys()

        // 4. Load YAML config if database is empty
        appRouter.configService.loadFromYamlIfMissing()
        appRouter.configService.initializeDefaults()

        // 6. The project's own commands (hooks, verify.command, MCP servers from its config file,
        //    the verification of its build) run only when the user trusts the project. Attached
        //    before the project router reads its config, so nothing of it runs before the decision.
        val trust = ProjectTrustService(runOverride = trustOverride)
        trustService = trust
        projectTrust = trust.attach(absolutePath)
        logger.info { "Project trust: ${projectTrust.state} (${projectTrust.skipped.size} commands withheld)" }

        // 7. Project-level router with tools (via CoreApiRouter.createProjectRouter)
        val projectRouter = appRouter.createProjectRouter(
            projectRoot = absolutePath,
            projectHandle = projectHandle,
            platformProject = null,
            commandRunner = commandRunner
        )
        projectRouter.initialize(dbPath)
        this.projectRouter = projectRouter

        // Context providers — non-IDE subset only. Registered after the project router: the ones
        // that reach the network read the no-egress setting from its config.
        //    Note: Most providers (GitDiff, GitCommit, File, Folder, etc.) depend on
        //    IntelliJ APIs and are excluded from the :core module.
        //    Only ClipboardContextProvider and UrlContextProvider are available.
        val projectConfig = projectRouter.configService
        ContextProviderRegistry.providerFactory = { _ ->
            buildList {
                add(ClipboardContextProvider())
                val networkPolicy = NetworkPolicy(projectConfig)
                add(UrlContextProvider(networkPolicyFor = { networkPolicy }, urlPolicy = UrlPolicy.withConfig(projectConfig)))
                // Standalone providers — no IntelliJ dependency
                add(StandaloneFileContextProvider())
                add(StandaloneFolderContextProvider())
                add(StandaloneGitDiffContextProvider())
                add(StandaloneGitCommitContextProvider())
                add(StandaloneGrepSearchContextProvider())
                add(StandaloneCodebaseContextProvider(projectConfig))
                add(StandaloneDocsContextProvider(projectConfig))
            }
        }
        ContextProviderRegistry.initialize(isIdeEnvironment = false)

        if (backgroundJob) {
            require(trustOverride == false)
            val registry = projectRouter.getToolRegistry()
            val allowed = setOf("read_file", "read_directory", "grep_search", "code_editing", "create_new_file")
            registry.getToolNames().filterNot { it in allowed }.forEach { registry.unregister(it) }
            return projectRouter
        }

        // 8. MCP manager (optional, may fail if no configs).
        //    Pass the project ToolRegistry so TOOLS-mode MCP servers actually register their
        //    tools for the agent — without it the CLI connected servers but never exposed tools.
        try {
            val projectId = ProjectIdGenerator.generate(absolutePath)
            mcpProjectId = projectId
            MCPManager.initialize(projectId, projectRouter.getToolRegistry(), runScopeMcpServers)
        } catch (e: Exception) {
            logger.warn { "MCP initialization skipped: ${e.message}" }
        }

        logger.info { "Standalone core initialized" }
        return projectRouter
    }

    private val projectRoot: Path get() = projectPath.toAbsolutePath().normalize()

    /** The project's trust as it is now (the file or a saved decision may have changed since start). */
    fun currentTrust(): ProjectTrust =
        (trustService ?: throw IllegalStateException("Not initialized. Call initialize() first.")).resolve(projectRoot)
            .also { projectTrust = it }

    /**
     * Records the user's answer and applies it from the next turn on: the merged config and the
     * project-scoped values are read again, so hooks and verification follow without a restart.
     *
     * @throws IllegalStateException when the decisions file cannot be read and is therefore not overwritten.
     */
    fun decideTrust(decision: ProjectTrustDecision): ProjectTrust {
        val service = trustService ?: throw IllegalStateException("Not initialized. Call initialize() first.")
        projectTrust = service.decide(projectRoot, decision)
        router.configService.reapplyProjectConfig()
        return projectTrust
    }

    /** Forgets the answer for this project (saved and for this session) and applies that at once. */
    fun revokeTrust(): ProjectTrust {
        val service = trustService ?: throw IllegalStateException("Not initialized. Call initialize() first.")
        projectTrust = service.revoke(projectRoot)
        router.configService.reapplyProjectConfig()
        return projectTrust
    }

    /**
     * Waits until the MCP servers finish connecting, so their tools are in the registry before the
     * first LLM call builds its tool schema.
     *
     * [MCPManager.initialize] connects in the background. A long-lived IDE absorbs that, but a
     * headless run starts its turn immediately: a local stdio server usually wins the race while an
     * HTTP or SSE one, paying for network round trips, does not - and the model then reports the
     * tool as unavailable. Bounded, and a server that never settles only costs the timeout.
     */
    suspend fun awaitMcpReady(timeoutMs: Long = MCP_READY_TIMEOUT_MS) {
        val projectId = mcpProjectId ?: return
        val serverIds = MCPManager.getAllServers(projectId).map { it.id }
        if (serverIds.isEmpty()) return
        McpProbe.awaitSettled(projectId, serverIds, timeoutMs)
        logger.info {
            "MCP settled before turn: " + serverIds.joinToString {
                "$it=${MCPManager.getServerStatus(projectId, it)}"
            }
        }
    }

    /**
     * Gracefully shut down the core layer, releasing all resources.
     */
    fun shutdown() {
        logger.info { "Shutting down standalone core" }
        val localProjectRouter = projectRouter
        val localAppRouter = appRouter

        try {
            // Servers were started under this project's id; a plain shutdown() targets the
            // global scope the CLI never uses and would leave every MCP process running.
            MCPManager.shutdown(mcpProjectId)
        } catch (e: Exception) {
            logger.warn { "Error shutting down MCP: ${e.message}" }
        }

        runCatching { localProjectRouter?.close() }
            .onFailure { logger.warn { "Error closing project router: ${it.message}" } }
        runCatching { localAppRouter?.close() }
            .onFailure { logger.warn { "Error closing app router: ${it.message}" } }

        projectRouter = null
        appRouter = null

        logger.info { "Standalone core shut down" }
    }

    private companion object {
        /** Enough for an HTTP/SSE handshake; a dead server only costs this once. */
        const val MCP_READY_TIMEOUT_MS = 20_000L
    }
}
