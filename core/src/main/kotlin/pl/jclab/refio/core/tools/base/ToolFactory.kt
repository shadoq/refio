package pl.jclab.refio.core.tools.base

import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.llm.LLMClient
import pl.jclab.refio.core.security.ChildEnvironment
import pl.jclab.refio.core.security.ExecutionIsolationMode
import pl.jclab.refio.core.security.ExecutionIsolationScope
import pl.jclab.refio.core.security.NetworkPolicy
import pl.jclab.refio.core.security.UrlPolicy
import pl.jclab.refio.core.security.sandbox.CommandIsolationPolicy
import pl.jclab.refio.core.security.sandbox.IsolatingExecutionSandbox
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.ProcessManager
import pl.jclab.refio.core.services.PromptsService
import pl.jclab.refio.core.services.turn.ProcessVerificationCommandRunner
import pl.jclab.refio.core.services.turn.UserQuestionService
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.core.tools.check.ToolchainChecker
import pl.jclab.refio.core.tools.implementations.*
import pl.jclab.refio.core.tools.refactor.StructuralRefactorer
import pl.jclab.refio.core.tools.refactor.TextStructuralRefactorer
import pl.jclab.refio.core.tools.security.CommandLimits
import pl.jclab.refio.core.tools.security.CommandRuleDefaults
import pl.jclab.refio.core.tools.security.FileLimits
import pl.jclab.refio.core.logging.dualLogger
import java.nio.file.Path

private val logger = dualLogger("ToolFactory")

/**
 * Factory for creating and registering tools.
 *
 * Handles:
 * - Tool instantiation with dependencies
 * - Tool registration in project-specific registry
 * - Configuration management
 */
class ToolFactory(
    private val projectRoot: Path,
    private val toolRegistry: ToolRegistry,
    private val llmClient: LLMClient,
    private val configService: ConfigService,
    private val promptsService: PromptsService,
    private val taskRepository: pl.jclab.refio.core.db.repositories.TaskRepository,
    private val userQuestionService: UserQuestionService = UserQuestionService(),
    private val fileLimits: FileLimits = FileLimits.DEFAULT,
    private val commandLimits: CommandLimits = CommandLimits.DEFAULT,
    structuralRefactorer: StructuralRefactorer? = null,
    /** Where `run_terminal_command` runs its commands; null keeps local processes. */
    private val commandRunner: pl.jclab.refio.core.tools.CommandRunner? = null
) {
    init {
        logger.info { "ToolFactory initializing with projectRoot=$projectRoot (absolute=${projectRoot.toAbsolutePath()})" }
    }

    private val sandbox = PathSandbox.withConfig(projectRoot, configService)
    // Structural refactoring engine: the IntelliJ plugin injects a PSI-backed implementation;
    // CLI/headless falls back to the word-boundary text engine.
    private val refactorer = structuralRefactorer ?: TextStructuralRefactorer(sandbox, fileLimits)
    private val registry = toolRegistry
    private val networkPolicy = NetworkPolicy(configService)
    // One execution policy for every process this run spawns, so run_code, run_terminal_command
    // and the MCP servers cannot drift apart on what is allowed. The mode is read per call to
    // honour run-scope config overrides. Code the model writes goes into the OS sandbox of this
    // machine when there is one; everything else runs on the host as before.
    private val executionSandbox = IsolatingExecutionSandbox({
        ExecutionIsolationMode.parse(
            runCatching { configService.getTyped(ConfigKeys.GENERAL_EXECUTION_ISOLATION) }.getOrNull()
        )
    })
    // Secret-looking variables are taken out of every process the model starts; the user's
    // passthrough list is read per call to honour run-scope config overrides.
    private val childEnvironment = ChildEnvironment {
        runCatching { configService.getTyped(ConfigKeys.TOOLS_ENV_PASSTHROUGH) }.getOrDefault(emptyList())
    }
    // Owned by the registry, not by this factory: the factory is discarded right after it fills the
    // registry, while the background processes (and the reaper thread behind them) have to live as
    // long as the tools do and be released with them.
    // Terminal commands and background processes go into the sandbox only when the user set
    // execution_isolation.scope=all_commands; every value is read per command.
    private val commandIsolationPolicy = CommandIsolationPolicy(
        projectRoot = projectRoot,
        scope = {
            ExecutionIsolationScope.parse(
                runCatching { configService.getTyped(ConfigKeys.EXECUTION_ISOLATION_SCOPE) }.getOrNull()
            )
        },
        excludedCommands = {
            runCatching { configService.getTyped(ConfigKeys.EXECUTION_ISOLATION_EXCLUDED_COMMANDS) }.getOrDefault(emptyList())
        },
        networkAllowed = { !networkPolicy.isNoEgressEnabled() },
        extraWritableRoots = ::extraWritableRoots,
    )
    private val processManager = ProcessManager(
        executionSandbox = executionSandbox,
        childEnvironment = childEnvironment,
        commandIsolationPolicy = commandIsolationPolicy,
    ).also { toolRegistry.addCloseable(it) }

    private fun extraWritableRoots(): List<Path> =
        runCatching { configService.getTyped(ConfigKeys.EXECUTION_ISOLATION_EXTRA_WRITABLE_ROOTS) }
            .getOrDefault(emptyList())
            .map { Path.of(it) }
            // A relative path would resolve against wherever Refio was started.
            .filter { it.isAbsolute }
    // One SSRF guard shared by every outbound tool, so http_request and fetch_webpage can never
    // diverge. The loopback opt-in is resolved per call to honour run-scope config overrides.
    private val urlPolicy = UrlPolicy(
        allowLoopback = { runCatching { configService.getTyped(ConfigKeys.SECURITY_ALLOW_LOOPBACK) }.getOrDefault(false) }
    )
    // Built-in command rules plus the user's own BLOCK rules, read per command so a rule added in
    // the settings applies to the next command. A failed read fails the command, not the rule.
    private fun commandRuleMatcher() =
        CommandRuleDefaults.createDefaultMatcher { configService.getTyped(ConfigKeys.TOOLS_COMMAND_BLOCK_RULES) }

    /**
     * Create and register all available tools
     *
     * @return Number of tools registered
     */
    fun registerAllTools(): Int {
        val tools = createAllTools()

        tools.forEach { tool ->
            try {
                registry.register(tool)
            } catch (e: IllegalArgumentException) {
                logger.warn { "Tool already registered: ${tool.name}" }
            }
        }

        logger.info { "Registered ${tools.size} tools" }
        return tools.size
    }

    /**
     * Create all available tools
     *
     * @return List of all tool instances
     */
    fun createAllTools(): List<Tool> {
        return createReadOnlyTools() + createWriteTools()
    }

    /**
     * Create read-only tools (safe for PLAN/CHAT modes)
     *
     * @return List of read-only tool instances
     */
    fun createReadOnlyTools(): List<Tool> {
        return listOf(
            // File operations (read-only)
            ReadFileTool(sandbox, fileLimits),
            ReadDirectoryTool(sandbox, fileLimits),

            // Search operations
            FileSearchTool(sandbox, fileLimits),
            GrepSearchTool(sandbox, fileLimits),

            // Diff and comparison
            ViewDiffTool(sandbox, fileLimits),

            // Reasoning slot (no-op, gives the model an explicit place to think
            // between tool calls — used as a loop-breaker and pre-action checkpoint)
            ThinkTool(),

            // Web tools
            WebSearchTool(configService, networkPolicy),
            FetchWebpageTool(llmClient, configService, networkPolicy, urlPolicy),

            // Code intelligence
            CodeIntelligenceTool(sandbox, fileLimits, commandRuleMatcher(), executionSandbox),
            FindUsagesTool(refactorer),

            // Error checking: syntax, HTML pages in a headless browser, the project's compiler
            CheckCodeTool(
                projectRoot = projectRoot,
                sandbox = sandbox,
                limits = fileLimits,
                toolchainChecker = ToolchainChecker(
                    projectRoot,
                    commandRuleMatcher(),
                    runner = ProcessVerificationCommandRunner(childEnvironment = childEnvironment),
                    projectTrusted = configService::isProjectTrusted,
                ),
                networkAllowed = { taskId -> !networkPolicy.isNoEgressEnabled(taskId) },
                compilerTimeoutSeconds = { taskId -> configService.getTyped(ConfigKeys.TOOL_EXECUTION_TIMEOUT, taskId) },
            ),

            // Process monitoring (read-only — only reads output)
            MonitorProcessTool(processManager),

            // User interaction
            AskUserTool(userQuestionService),

            // Utilities
            SleepTool()
        )
    }

    /**
     * Create write tools (requires AGENT mode)
     *
     * @return List of write tool instances
     */
    fun createWriteTools(): List<Tool> {
        return listOf(
            // File operations (write)
            CreateNewFileTool(sandbox, fileLimits),
            MultiLineEditorTool(sandbox, fileLimits, llmClient, configService, promptsService, taskRepository),
            AdvanceCodeEditingTool(sandbox, fileLimits, llmClient, configService, promptsService, taskRepository),
            CodeEditingTool(sandbox, fileLimits),

            // Batch operations
            MultiEditTool(sandbox, fileLimits),

            // Structural refactoring
            RenameSymbolTool(refactorer),

            // Terminal operations
            RunTerminalCommandTool(
                sandbox, commandLimits, commandRuleMatcher(), executionSandbox, commandRunner, childEnvironment,
                commandIsolationPolicy = commandIsolationPolicy,
            ),

            // Network operations
            HttpRequestTool(sandbox = sandbox, networkPolicy = networkPolicy, urlPolicy = urlPolicy),

            // Code execution
            RunCodeTool(
                sandbox, executionSandbox, childEnvironment = childEnvironment,
                extraWritableRoots = ::extraWritableRoots,
                networkAllowed = { taskId -> !networkPolicy.isNoEgressEnabled(taskId) },
            ),

            // LLM call (raw single-turn call, no agent loop)
            LlmCallTool(llmClient, configService, sandbox, fileLimits),

            // Background process execution
            RunProcessBackgroundTool(sandbox, processManager, commandRuleMatcher())
        )
    }
}
