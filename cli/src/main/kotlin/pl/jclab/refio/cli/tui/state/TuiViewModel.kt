package pl.jclab.refio.cli.tui.state

import pl.jclab.refio.core.tools.security.CommandPrefixPolicy
import kotlinx.coroutines.withContext
import pl.jclab.refio.cli.tui.clipboard.ClipboardImage
import pl.jclab.refio.cli.tui.clipboard.ClipboardImageReader
import pl.jclab.refio.core.services.context.ConversationImages
import pl.jclab.refio.core.services.longtask.LongTaskCommand
import pl.jclab.refio.core.services.attempts.AttemptsCommand
import pl.jclab.refio.core.config.ConfigKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mu.KotlinLogging
import pl.jclab.refio.cli.StandaloneCoreBootstrap
import pl.jclab.refio.core.agents.events.AgentEvent
import pl.jclab.refio.core.agents.events.AgentEventBus
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.config.RefioHome
import pl.jclab.refio.core.api.CreateTaskRequest
import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.api.SetDefaultModelRequest
import pl.jclab.refio.core.api.UpdateTaskRequest
import pl.jclab.refio.core.context.mcp.MCPAuthConfig
import pl.jclab.refio.core.context.mcp.MCPAuthType
import pl.jclab.refio.core.context.mcp.MCPEnvVariable
import pl.jclab.refio.core.context.mcp.MCPServerConfig
import pl.jclab.refio.core.context.mcp.MCPServerType
import pl.jclab.refio.core.db.TaskMode as CoreTaskMode
import pl.jclab.refio.core.logging.LogSinkRegistry
import pl.jclab.refio.core.models.api.SetToolPermissionRequest
import pl.jclab.refio.core.models.api.ToolPermissionDto
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.security.NetworkPolicy
import pl.jclab.refio.core.security.ProjectTrust
import pl.jclab.refio.core.security.ProjectTrustDecision
import pl.jclab.refio.core.security.ProjectTrustState
import pl.jclab.refio.core.services.turn.ToolApprovalService
import pl.jclab.refio.core.services.turn.FolderTrustRule
import pl.jclab.refio.core.utils.ProjectIdGenerator
import pl.jclab.refio.cli.tui.screens.TuiSettingsScreen
import java.io.File
import java.nio.file.Path
import java.util.UUID

private val logger = KotlinLogging.logger {}

/** Clock time shown with a settings "saved" note. */
private val NOTICE_TIME: java.time.format.DateTimeFormatter = java.time.format.DateTimeFormatter.ofPattern("HH:mm")

/**
 * TUI ViewModel coordinator -- delegates to three sub-ViewModels:
 *   chat     -> TuiChatViewModel (messages, input, autocomplete, approvals)
 *   session  -> TuiSessionViewModel (session lifecycle, execution, steps, model selector)
 *   obs      -> TuiObservabilityViewModel (RAG, context, logs, API logs, debug, file browser, viewer)
 *
 * Owns: screen/tab navigation, settings editing, initialization/shutdown, stateFlow merge.
 */
class TuiViewModel(
    internal val projectPath: Path,
    private val initialMode: pl.jclab.refio.api.models.TaskMode?,
    private val initialModel: String?,
    private val noEgress: Boolean,
    /**
     * Run-scope config overrides (`--config` / `--config-file`) forwarded to the bootstrap so an
     * interactive session can retarget a provider endpoint (Ollama / LM Studio) or any config key
     * without editing config.yaml. Highest priority, read-only, never persisted.
     */
    private val runConfigOverrides: Map<String, String> = emptyMap(),
    /** The session to open at start (`--resume`, `--fork`, `--new`); the last one by default. */
    private val start: pl.jclab.refio.cli.SessionStart = pl.jclab.refio.cli.SessionStart.Last,
    /** `--trust` / `--no-trust` for this run; null asks when the project needs a decision. */
    private val trustOverride: Boolean? = null,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // --- Coordinator-owned state ---
    private val _activeTab = MutableStateFlow(TuiTab.CHAT)
    private val _screen = MutableStateFlow(TuiScreen.MAIN)
    private val _settingsTab = MutableStateFlow(0)
    private val _mode = MutableStateFlow(initialMode?.name ?: "CHAT")
    private val _model = MutableStateFlow(initialModel)
    private val _settingsSelectedField = MutableStateFlow(0)
    private val _settingsEditingField = MutableStateFlow<String?>(null)
    private val _settingsEditBuffer = MutableStateFlow("")
    private val _settingsResetArmed = MutableStateFlow(false)
    private val _ragClearArmed = MutableStateFlow(false)
    /** Result of the last settings change ("saved" or why it was not), shown in the status bar. */
    private val _settingsNotice = MutableStateFlow<SettingsNotice?>(null)
    private val _isInitialized = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    private val _contextMaxTokens = MutableStateFlow(0)
    private val _contextWindowSource = MutableStateFlow<pl.jclab.refio.core.llm.ContextWindowSource?>(null)
    /** The project's commands waiting for a trust answer; null when nothing is asked. */
    private val _pendingProjectTrust = MutableStateFlow<ProjectTrust?>(null)

    // Settings render/input threads read only this cached snapshot; router/DB
    // reads run on Dispatchers.IO. The cache is refreshed on Settings screen
    // entry, on tab switch, and after every write, which keeps the documented
    // "fresh values when Settings is shown" behavior without blocking a frame.
    private val configSectionCache = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    // Built-in defaults of keys set neither in the database nor in YAML, per section. Kept apart from
    // configSectionCache so value fields can still mark them "default", while checkboxes show what
    // the engine will actually use.
    private val configDefaultsCache = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    @Volatile
    private var modelPresetsCache: List<pl.jclab.refio.core.services.ModelPreset> = emptyList()
    @Volatile
    private var toolPermissionsCache: List<ToolPermissionDto> = emptyList()
    private var toolDefinitionsCache: Map<String, pl.jclab.refio.core.api.ToolDefinitionInfo> = emptyMap()
    internal val _settingsCacheVersion = MutableStateFlow(0)

    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()
    val error: StateFlow<String?> = _error.asStateFlow()

    // --- Infrastructure ---
    private var bootstrap: StandaloneCoreBootstrap? = null
    private var router: CoreApiRouter? = null
    /**
     * Core session facade — created after router is up in [initialize]. Sub-VMs read it through
     * [getCoreSession] so they can observe [pl.jclab.refio.core.session.SessionStateManager] flows
     * instead of keeping their own copies of execution state.
     */
    /**
     * Shared session execution state. Created eagerly so sub-VMs can bind their observers
     * before [CoreSessionService] is wired up in [initialize].
     */
    internal val sessionStateManager = pl.jclab.refio.core.session.SessionStateManager()
    private var coreSession: pl.jclab.refio.core.session.CoreSessionService? = null
    fun getCoreSession(): pl.jclab.refio.core.session.CoreSessionService? = coreSession
    var taskId: String? = null
        private set
    val agentEventBus = AgentEventBus()

    private val projectId: String by lazy {
        ProjectIdGenerator.generate(projectPath.toAbsolutePath().normalize())
    }

    // --- Sub-ViewModels ---
    // Created eagerly; wired to router/taskId lazily in initialize().
    // Order: session -> chat -> workflowListener -> obs (no circular deps).

    /** `--model` for every model slot and `--no-egress` for this run; Ctrl+O and Ctrl+N replace them. */
    private val modelOverride = TuiModelOverride(runConfigOverrides, initialModel, noEgress)

    val session = TuiSessionViewModel(
        scope = scope,
        onModelPicked = { modelOverride.modelPicked(it) },
        onNoEgressChosen = { modelOverride.noEgressChosen(it) },
        getRouter = { router },
        getTaskId = { taskId },
        setTaskId = { taskId = it },
        mode = _mode,
        model = _model,
        projectPath = projectPath,
        projectId = projectId,
        stateManager = sessionStateManager
    )

    // chat needs workflowListener but workflowListener needs chat._messages.
    // Break the cycle: create chat first, then workflowListener, then wire.
    val chat = TuiChatViewModel(
        scope = scope,
        getRouter = { router },
        getTaskId = { taskId },
        mode = _mode.asStateFlow(),
        model = _model.asStateFlow(),
        executionMode = session._executionMode.asStateFlow(),
        agentEventBus = agentEventBus,
        getCoreSession = { coreSession },
    )

    private val workflowListener = TuiWorkflowListener(
        agentId = "main",
        agentName = "Refio",
        agentColorIndex = 0,
        messagesState = chat._messages,
        streamingState = chat._isStreaming,
        scope = scope,
        viewModel = this
    )

    init {
        // Wire the workflowListener into chat (breaks the constructor cycle)
        chat.workflowListener = workflowListener
    }

    val rewind = TuiRewindViewModel(
        scope = scope,
        getRouter = { router },
        getTaskId = { taskId },
        getCoreSession = { coreSession },
        isStreaming = { chat._isStreaming.value },
    )

    val changes = TuiChangesViewModel(getRouter = { router }, getTaskId = { taskId })

    val obs = TuiObservabilityViewModel(
        scope = scope,
        getRouter = { router },
        getTaskId = { taskId },
        projectPath = projectPath,
        addSystemMessageFn = { chat.addSystemMessage(it) },
        insertContextFn = { chat.insertStringAtCursor(it) }
    )

    // ========================================================================
    // stateFlow — merges all sub-VM and coordinator flows into TuiState
    // ========================================================================

    private fun coordinatorSignals(): Flow<Unit> = merge(
        _activeTab.map { Unit },
        _screen.map { Unit },
        _settingsTab.map { Unit },
        _mode.map { Unit },
        _model.map { Unit },
        _settingsSelectedField.map { Unit },
        _settingsEditingField.map { Unit },
        _settingsEditBuffer.map { Unit },
        _settingsResetArmed.map { Unit },
        _ragClearArmed.map { Unit },
        _settingsNotice.map { Unit },
        _settingsCacheVersion.map { Unit },
        _contextMaxTokens.map { Unit },
        _contextWindowSource.map { Unit },
        _pendingProjectTrust.map { Unit },
        sessionStateManager.toolCallProgress.map { Unit },
        sessionStateManager.liveThinking.map { Unit },
    )

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val stateFlow: StateFlow<TuiState> = merge(
        coordinatorSignals(),
        chat.stateSignals(),
        session.stateSignals(),
        obs.stateSignals(),
        rewind.stateSignals(),
        changes.stateSignals(),
    ).debounce(16)
    .map { buildCurrentState() }
    .stateIn(scope, SharingStarted.Eagerly, TuiState(mode = _mode.value, model = initialModel))

    // Token sums are cached per messages-list instance: the list is immutable
    // and replaced wholesale on every change, so reference identity is a valid
    // cache key and the O(n) sum runs once per list change, not once per frame.
    private var tokenSumsFor: List<TuiChatMessage>? = null
    private var tokenSums: Pair<Long, Long> = 0L to 0L

    private fun sessionTokenSums(messages: List<TuiChatMessage>): Pair<Long, Long> {
        if (messages !== tokenSumsFor) {
            tokenSums = messages.sumOf { it.tokensIn.toLong() } to messages.sumOf { it.tokensOut.toLong() }
            tokenSumsFor = messages
        }
        return tokenSums
    }

    /** The state as it is now, for key handling; [stateFlow] lags it by one debounce. */
    fun currentState(): TuiState = buildCurrentState()

    private fun buildCurrentState() = TuiState(
        // Coordinator
        screen = _screen.value,
        activeTab = _activeTab.value,
        mode = _mode.value,
        model = _model.value,
        settingsTab = _settingsTab.value,
        settingsSelectedField = _settingsSelectedField.value,
        settingsEditingField = _settingsEditingField.value,
        settingsEditBuffer = _settingsEditBuffer.value,
        settingsResetArmed = _settingsResetArmed.value,
        ragClearArmed = _ragClearArmed.value,
        settingsNotice = _settingsNotice.value,
        settingsCacheVersion = _settingsCacheVersion.value,
        themeName = configSectionCache["ui"]?.get("tui_theme") ?: "default",
        themePreview = TuiSettingsScreen.previewedTheme(_screen.value, _settingsTab.value, _settingsSelectedField.value),
        ragEnabled = (configSectionCache["rag"]?.get("enabled") ?: configDefaultsCache["rag"]?.get("enabled"))?.let { it.lowercase() in setOf("true", "1", "yes") },
        contextMaxTokens = _contextMaxTokens.value,
        contextWindowSource = _contextWindowSource.value,
        maxOutputTokens = configSectionCache["limits"]?.get("max_output_size")?.toIntOrNull()
            ?: pl.jclab.refio.core.config.ConfigKeys.MAX_OUTPUT_SIZE.default,
        activeSessionId = taskId,
        // Chat sub-VM
        messages = chat._messages.value,
        isStreaming = chat._isStreaming.value,
        toolCallProgress = sessionStateManager.toolCallProgress.value,
        liveThinking = sessionStateManager.liveThinking.value,
        inputBuffer = chat._inputBuffer.value,
        cursorPosition = chat._cursorPosition.value,
        scrollOffset = chat._scrollOffset.value,
        selectedMessageIndex = chat._selectedMessageIndex.value,
        expandedToolRows = chat._expandedToolRows.value,
        approvalChoice = chat._approvalChoice.value,
        trustRules = chat._trustRules.value,
        pastedContent = chat._pastedContent.value,
        pendingQuestionId = chat._pendingQuestionId.value,
        longTaskLine = chat._longTaskLine.value,
        pendingQuestionOptions = chat._pendingQuestionOptions.value,
        pendingApprovals = chat._pendingApprovals.value,
        pendingToolApproval = chat._pendingToolApproval.value,
        pendingProjectTrust = _pendingProjectTrust.value,
        agentFilter = chat._agentFilter.value,
        agents = chat._agents.value,
        panelFocused = chat._panelFocused.value,
        autocompleteVisible = chat._autocompleteVisible.value,
        autocompleteCandidates = chat._autocompleteCandidates.value,
        autocompleteSelectedIndex = chat._autocompleteSelectedIndex.value,
        sessionTokensIn = sessionTokenSums(chat._messages.value).first,
        sessionTokensOut = sessionTokenSums(chat._messages.value).second,
        // Session sub-VM
        subtasks = session.subtasks.value,
        activePlan = session.activePlan.value,
        isPaused = session.isPaused.value,
        pendingPlanApproval = session.pendingPlanApproval.value,
        selectedStepIndex = session.selectedStepIndex.value,
        executionStatus = session.executionStatus.value,
        executionMode = session.executionMode.value,
        sessions = session.sessions.value,
        selectedHistoryIndex = session.selectedHistoryIndex.value,
        historyFilter = session.historyFilter.value,
        rewindTurns = rewind._turns.value,
        rewindSelectedIndex = rewind._selectedIndex.value,
        rewindChoice = rewind._choice.value,
        changesRows = changes._rows.value,
        changesSelected = changes._selected.value,
        changesDiffScroll = changes._diffScroll.value,
        modelSelectorVisible = session.modelSelectorVisible.value,
        modelSelectorCandidates = session.modelSelectorCandidates.value,
        modelSelectorIndex = session.modelSelectorIndex.value,
        totalCostUsd = session.totalCost.value,
        totalTokens = session.totalTokens.value,
        sessionCachedTokens = session.cachedTokens.value,
        thinkingEnabled = session.thinkingEnabled.value,
        reasoningEffort = session.reasoningEffort.value,
        noEgressEnabled = session.noEgressEnabled.value,
        // Observability sub-VM
        ragIndexingProgress = obs._ragIndexingProgress.value,
        ragIndexingStatus = obs._ragIndexingStatus.value,
        ragIndexedFiles = obs._ragIndexedFiles.value,
        ragSelectedFileIndex = obs._ragSelectedFileIndex.value,
        ragSearchQuery = obs._ragSearchQuery.value,
        ragSearchResults = obs._ragSearchResults.value,
        contextSections = obs._contextSections.value,
        contextUsedTokens = obs._contextSections.value.sumOf { it.tokensUsed },
        selectedContextIndex = obs._selectedContextIndex.value,
        contextDetailVisible = obs._contextDetailVisible.value,
        contextDetailScrollOffset = obs._contextDetailScrollOffset.value,
        logs = obs._logs.value,
        logsPaused = obs._logsPaused.value,
        selectedLogIndex = obs._selectedLogIndex.value,
        logDetailVisible = obs._logDetailVisible.value,
        logsFilter = obs._logsFilter.value,
        apiLogs = obs._apiLogs.value,
        apiLogsFilter = obs._apiLogsFilter.value,
        selectedApiLogIndex = obs._selectedApiLogIndex.value,
        apiLogDetailVisible = obs._apiLogDetailVisible.value,
        apiLogDetailScrollOffset = obs._apiLogDetailScrollOffset.value,
        debugInfo = obs._debugInfo.value,
        debugScrollOffset = obs._debugScrollOffset.value,
        fileBrowserPath = obs._fileBrowserPath.value,
        fileBrowserEntries = obs._fileBrowserEntries.value,
        fileBrowserSelectedIndex = obs._fileBrowserSelectedIndex.value,
        fileBrowserShowHidden = obs._fileBrowserShowHidden.value,
        fileViewerVisible = obs._fileViewerVisible.value,
        fileViewerPath = obs._fileViewerPath.value,
        fileViewerContent = obs._fileViewerContent.value,
        fileViewerScrollOffset = obs._fileViewerScrollOffset.value,
        fileViewerShowLineNumbers = obs._fileViewerShowLineNumbers.value,
        fileViewerAllowAddContext = obs._fileViewerAllowAddContext.value,
        fileViewerHintVisible = obs._fileViewerHintVisible.value,
        helpScrollOffset = obs._helpScrollOffset.value,
        helpFilter = obs._helpFilter.value,
    )

    // ========================================================================
    // Initialization & shutdown
    // ========================================================================

    suspend fun initialize() {
        try {
            LogSinkRegistry.register(obs.tuiLogSink)

            val boot = StandaloneCoreBootstrap(projectPath, modelOverride.map, trustOverride = trustOverride)
            val r = boot.initialize()
            bootstrap = boot
            router = r
            coreSession = pl.jclab.refio.core.session.CoreSessionServiceFactory.create(
                projectRouter = r,
                projectId = projectId,
                projectPath = projectPath,
                scope = scope,
                stateManager = sessionStateManager,
            )
            _isInitialized.value = true

            // Wire sub-VM callbacks
            wireSubViewModelCallbacks()

            // Wire chat's executionMode to session's (replace the initial dummy)
            // chat reads from session's executionMode via the passed StateFlow constructor param
            // Since TuiChatViewModel.executionMode is a val, we re-assign during wire phase:
            // Actually, we need a proper bridging approach. Let's bridge it:
            chat.projectPath = projectPath

            val restoredTaskId = restoreOrCreateSession(r)
            taskId = restoredTaskId

            // Load persisted UI state from config (same keys as IntelliJ plugin)
            try {
                val uiConfig = r.configRouter.getConfig("ui", "app")
                val settings = uiConfig.settings

                // Mode: CLI --mode flag overrides DB value
                if (initialMode == null) {
                    settings["selected_mode"]?.toString()?.let { dbMode ->
                        val resolved = runCatching {
                            pl.jclab.refio.api.models.TaskMode.valueOf(dbMode)
                        }.getOrNull()
                        if (resolved != null) {
                            _mode.value = resolved.name
                            logger.info { "Loaded mode from config: ${resolved.name}" }
                        }
                    }
                }

                // Reasoning effort (turn reads general.reasoning_effort); restore the level for the
                // status icon and Ctrl+T cycle.
                r.configRouter.getConfig("general", "app").settings["reasoning_effort"]?.toString()?.let {
                    session.applyReasoningEffort(pl.jclab.refio.core.llm.ReasoningEffort.parse(it) ?: pl.jclab.refio.core.llm.ReasoningEffort.OFF)
                }

                // Execution mode
                settings["execution_mode"]?.toString()?.let { dbExecMode ->
                    if (dbExecMode == "AUTO" || dbExecMode == "INTERACTIVE") {
                        session._executionMode.value = dbExecMode
                        logger.info { "Loaded execution mode from config: $dbExecMode" }
                    }
                }
            } catch (e: Exception) {
                logger.debug(e) { "Failed to load UI state from config" }
            }

            showNoEgressInEffect(r)

            // Resolve model if none specified via CLI
            // Uses getModel() which checks ui.selected_model first (same as IntelliJ),
            // then falls back to operation-specific defaults.
            if (initialModel == null) {
                try {
                    val operation = ModelOperation.fromTaskMode(CoreTaskMode.valueOf(_mode.value))
                    val resolvedModel = r.configRouter.getModel(operation)
                    if (resolvedModel.modelId != null && resolvedModel.provider != null) {
                        _model.value = "${resolvedModel.provider}/${resolvedModel.modelId}"
                        resolveContextWindow(_model.value)
                        logger.info { "Resolved model for ${_mode.value}: ${_model.value}" }
                    }
                } catch (e: Exception) {
                    logger.debug(e) { "Failed to resolve model for mode" }
                }
            } else {
                resolveContextWindow(initialModel)
            }

            obs._debugInfo.update {
                it.copy(
                    connected = true,
                    sessionId = restoredTaskId,
                    dbPath = RefioHome.resolve("data", "database.sqlite").toString(),
                    mode = _mode.value,
                    model = _model.value ?: "default"
                )
            }
            logger.info { "Core initialized for project: ${projectPath.toAbsolutePath()}, session: $restoredTaskId" }

            loadMessagesFromDb(r, restoredTaskId)
            loadSubtasksFromDb(r, restoredTaskId)

            bridgeBackendEventBus(r)
            subscribeToAgentEvents()
            subscribeToUserInteraction(r)
            subscribeToToolApprovals(r)
            obs.startAutoRefresh(r) {
                // Refresh only when the data is visible or changing: a turn in
                // progress, an observability tab open, or a non-main screen.
                chat._isStreaming.value ||
                    _screen.value != TuiScreen.MAIN ||
                    _activeTab.value != TuiTab.CHAT
            }
            obs.refreshRagStats(r)

            // Before the first message: a project whose commands have no answer yet asks now.
            announceProjectTrust(boot.projectTrust)

            loadModelsInBackground(r)
            obs.initFileBrowser()
            // Pre-warm the settings snapshot so the Settings screen has data on first entry.
            refreshSettingsCache()
        } catch (e: Exception) {
            logger.error(e) { "Failed to initialize core" }
            _error.value = "Initialization failed: ${e.message}"
        }
    }

    private fun wireSubViewModelCallbacks() {
        // Chat -> coordinator/session callbacks
        chat.onUpdateTotalTokens = { count -> session.addTokens(count) }
        chat.onUpdateTotalCost = { amount -> session.addCost(amount) }
        chat.onUpdateCachedTokens = { total -> session.setCachedTokens(total) }
        chat.onUpdateDebugInfo = { messageCount ->
            obs._debugInfo.update { it.copy(messageCount = messageCount) }
        }
        chat.onUpdateExecutionStatus = { status -> session.updateExecutionStatus(status) }
        chat.onLoadMessagesFromDb = { r, tid -> loadMessagesFromDb(r, tid) }
        chat.onLoadSubtasksFromDb = { r, tid -> loadSubtasksFromDb(r, tid) }
        chat.onRefreshApiLogs = { r -> obs.refreshApiLogs(r) }
        chat.onCreateNewTaskInDb = { r -> createNewTaskInDb(r) }
        chat.onSetTaskId = { id -> taskId = id }

        // Session -> coordinator/chat/obs callbacks
        session.addSystemMessage = { chat.addSystemMessage(it) }
        session.setActiveTab = { setActiveTab(it) }
        session.loadMessagesFromDb = { r, tid -> loadMessagesFromDb(r, tid) }
        session.loadSubtasksFromDb = { r, tid -> loadSubtasksFromDb(r, tid) }
        session.createNewTaskInDb = { r -> createNewTaskInDb(r) }
        session.refreshApiLogs = { r -> obs.refreshApiLogs(r) }
        session.onStreamChunk = { delta -> workflowListener.onStreamChunk(delta) }
        session.onStreamComplete = { response -> workflowListener.onStreamComplete(response) }
        session.clearMessages = { chat._messages.value = emptyList() }
        session.clearSteps = { /* no-op: steps removed, subtasks flow owns UI state */ }
        session.clearContextSections = { obs._contextSections.value = emptyList() }
        session.clearInputBuffer = { chat._inputBuffer.value = "" }
        session.setStreaming = { chat._isStreaming.value = it }
        session.updateDebugInfo = { sessionId, mode ->
            obs._debugInfo.update { info ->
                var updated = info
                if (sessionId != null) updated = updated.copy(sessionId = sessionId)
                if (mode != null) updated = updated.copy(mode = mode)
                updated.copy(selectedModel = _model.value ?: "auto")
            }
        }
        session.setScreen = { screen -> _screen.value = screen }

        // Rewind -> chat/coordinator callbacks
        rewind.addSystemMessage = { chat.addSystemMessage(it) }
        rewind.reloadConversation = { r, tid ->
            loadMessagesFromDb(r, tid)
            loadSubtasksFromDb(r, tid)
        }
        rewind.setInput = { text ->
            chat._inputBuffer.value = text
            chat._cursorPosition.value = text.length
        }
        rewind.closeScreen = { _screen.value = TuiScreen.MAIN }
        session.resolveContextWindow = { modelStr -> resolveContextWindow(modelStr) }
    }

    fun shutdown() {
        taskId?.let { pl.jclab.refio.core.services.monitoring.GlobalMetrics.removeAgent(it) }
        chat.currentJob?.cancel()
        chat.currentJob = null
        scope.cancel()
        pl.jclab.refio.cli.tui.screens.TuiSettingsScreen.clearViewModel()
        LogSinkRegistry.clear()
        TuiChatMessageMapper.reset()
        bootstrap?.shutdown()
        bootstrap = null
        router = null
    }

    // ========================================================================
    // Tab / screen navigation (coordinator-owned)
    // ========================================================================

    fun setActiveTab(tab: TuiTab) {
        _activeTab.value = if (_activeTab.value == tab && tab != TuiTab.CHAT) TuiTab.CHAT else tab
        // A closed panel keeps no focus, or opening it again later would take the letters typed for the prompt.
        if (_activeTab.value == TuiTab.CHAT) chat._panelFocused.value = false
    }

    fun setScreen(screen: TuiScreen) {
        _screen.value = if (_screen.value == screen && screen != TuiScreen.MAIN) TuiScreen.MAIN else screen
        // Help opens without the last filter.
        if (_screen.value != TuiScreen.HELP) obs.setHelpFilter(null)
        if (_screen.value == TuiScreen.SETTINGS) {
            refreshSettingsCache()
        }
        if (_screen.value == TuiScreen.CHANGES && !changes.load()) {
            _screen.value = TuiScreen.MAIN
            chat.addSystemMessage("No changes to show: no session yet.")
        }
    }

    fun setSettingsTab(index: Int) {
        _settingsTab.value = index.coerceIn(0, 10)
        TuiSettingsScreen.presetListOpen = false
        refreshSettingsCache()
        // Field indices are per-tab; start on the first field, or on the saved theme in the Theme tab so
        // its preview does not switch the colours before a key is pressed.
        _settingsSelectedField.value = TuiSettingsScreen.firstField(_settingsTab.value)
        _settingsResetArmed.value = false
        _settingsNotice.value = null
    }

    // ========================================================================
    // Session / task helpers (coordinator-owned, used by sub-VMs via callbacks)
    // ========================================================================

    private fun restoreOrCreateSession(r: CoreApiRouter): String {
        if (start is pl.jclab.refio.cli.SessionStart.Resume || start is pl.jclab.refio.cli.SessionStart.Fork) {
            // A task named on the command line that cannot be opened stops the start with its reason.
            val taskId = pl.jclab.refio.cli.SessionStart.taskFor(start, r.taskRouter, projectPath, projectId)
                ?: return createNewTaskInDb(r)
            r.taskRouter.getTask(taskId)?.let { task ->
                if (initialMode == null) {
                    _mode.value = task.mode
                }
            }
            logger.info { "Opened session from the command line: $taskId ($start)" }
            return taskId
        }
        if (start == pl.jclab.refio.cli.SessionStart.New) {
            return createNewTaskInDb(r)
        }
        try {
            val lastTask = r.taskRouter.getLastSessionForProject(projectId)
            if (lastTask != null) {
                _mode.value = lastTask.mode
                logger.info { "Restored last project session: ${lastTask.id} (mode=${lastTask.mode})" }
                return lastTask.id
            }
        } catch (e: Exception) {
            logger.debug(e) { "No previous session found" }
        }

        return createNewTaskInDb(r)
    }

    internal fun createNewTaskInDb(r: CoreApiRouter): String {
        val taskMode = try { CoreTaskMode.valueOf(_mode.value) } catch (_: Exception) { CoreTaskMode.CHAT }
        val task = r.taskRouter.createTask(CreateTaskRequest(
            name = "New Session",
            mode = taskMode,
            projectId = projectId,
            projectPath = projectPath.toAbsolutePath().toString()
        ))
        logger.info { "Created new session: ${task.id} (mode=${taskMode})" }
        return task.id
    }

    internal fun loadMessagesFromDb(r: CoreApiRouter, tid: String) {
        try {
            val response = r.chatRouter.getMessages(tid)
            chat._messages.value = StoredChatMessages.toChatMessages(response.messages, chat.toolDurations)
            logger.info { "Loaded ${response.messages.size} messages from DB" }
        } catch (e: Exception) {
            logger.debug(e) { "Failed to load messages from DB" }
        }
    }

    internal fun loadSubtasksFromDb(r: CoreApiRouter, tid: String) {
        try {
            val response = r.subtaskRouter.getSubtasks(tid)
            session.setSubtasks(response.subtasks)
            logger.info { "Loaded ${response.subtasks.size} subtasks from DB" }
        } catch (e: Exception) {
            logger.debug(e) { "Failed to load subtasks from DB" }
        }
    }

    // ========================================================================
    // Event bus bridging
    // ========================================================================

    private fun bridgeBackendEventBus(router: CoreApiRouter) {
        scope.launch {
            router.agentEventBus.events.collect { event ->
                agentEventBus.emit(event)
            }
        }
    }

    private fun subscribeToAgentEvents() {
        scope.launch {
            agentEventBus.events.collect { event ->
                handleAgentEvent(event)
            }
        }
    }

    private fun subscribeToUserInteraction(r: CoreApiRouter) {
        scope.launch {
            r.userInteraction.currentQuestionId.collect { questionId ->
                chat._pendingQuestionId.value = questionId
                if (questionId == null) {
                    chat._pendingQuestionOptions.value = emptyList()
                }
            }
        }
    }

    private fun subscribeToToolApprovals(r: CoreApiRouter) {
        scope.launch {
            r.toolApprovalService.pendingRequests.collect { requests ->
                val first = requests.firstOrNull()
                if (first?.requestId != chat._pendingToolApproval.value?.requestId) chat._approvalChoice.value = 0
                refreshTrustRules()
                chat._pendingToolApproval.value = if (first != null) {
                    TuiToolApprovalRequest(
                        requestId = first.requestId,
                        toolName = first.toolName,
                        description = first.description,
                        arguments = first.arguments,
                        proposedChange = first.proposedChange,
                        commandPrefix = first.commandPrefix,
                    )
                } else null
            }
        }
    }

    private fun handleAgentEvent(event: AgentEvent) {
        val chatMsg = TuiChatMessageMapper.mapEvent(event)
        if (chatMsg != null) {
            chat._messages.update { it + chatMsg }
        }

        when (event) {
            is AgentEvent.AgentStarted -> {
                val colorIdx = TuiChatMessageMapper.getAgentColorIndex(event.sourceAgentId)
                chat._agents.update { agents ->
                    agents + TuiAgentState(
                        id = event.sourceAgentId,
                        name = event.agentName,
                        status = "RUNNING",
                        colorIndex = colorIdx,
                        dependsOn = event.dependsOn
                    )
                }
            }
            is AgentEvent.AgentCompleted -> {
                chat._agents.update { agents ->
                    agents.map {
                        if (it.id == event.sourceAgentId) it.copy(
                            status = "COMPLETED",
                            tokensUsed = event.tokensUsed,
                            costUsd = event.costUsd
                        ) else it
                    }
                }
                session.addTokens(event.tokensUsed)
                session.addCost(event.costUsd)
            }
            is AgentEvent.AgentFailed -> {
                chat._agents.update { agents ->
                    agents.map {
                        if (it.id == event.sourceAgentId) it.copy(status = "FAILED") else it
                    }
                }
            }
            is AgentEvent.ProgressUpdate -> {
                chat._agents.update { agents ->
                    agents.map {
                        if (it.id == event.sourceAgentId) it.copy(currentPhase = event.phase) else it
                    }
                }
            }
            is AgentEvent.ApprovalRequired -> {
                if (chat.isAgentTrusted(event.sourceAgentId)) {
                    chat.approve(event.id)
                    return
                }
                val agentState = chat._agents.value.find { it.id == event.sourceAgentId }
                chat._pendingApprovals.update { approvals ->
                    approvals + TuiPendingApproval(
                        id = event.id,
                        agentId = event.sourceAgentId,
                        agentName = agentState?.name ?: event.sourceAgentId,
                        action = event.action,
                        risk = event.risk,
                        details = event.details
                    )
                }
                chat._agents.update { agents ->
                    agents.map {
                        if (it.id == event.sourceAgentId) it.copy(status = "WAITING_APPROVAL") else it
                    }
                }
            }
            is AgentEvent.ApprovalDecision -> {
                chat._pendingApprovals.update { approvals ->
                    approvals.filter { it.id != event.approvalId }
                }
                if (event.approved) {
                    chat._agents.update { agents ->
                        agents.map {
                            if (it.id == event.sourceAgentId) it.copy(status = "RUNNING") else it
                        }
                    }
                }
            }
            else -> {}
        }
    }

    // ========================================================================
    // Model / context window resolution
    // ========================================================================

    /**
     * Asks the core for the context window the engine will really use for [modelString] (the same lookup
     * the plugin's status bar makes), and remembers where the number came from. On failure the window
     * stays unknown instead of showing an invented one.
     */
    private fun resolveContextWindow(modelString: String?) {
        val r = router ?: return
        try {
            val resolved = r.configRouter.resolveContextWindow(taskId, modelString)
            _contextMaxTokens.value = resolved.tokens
            _contextWindowSource.value = resolved.source
        } catch (e: Exception) {
            logger.warn(e) { "Could not resolve the context window for $modelString" }
            _contextMaxTokens.value = 0
            _contextWindowSource.value = null
        }
    }

    private fun loadModelsInBackground(r: CoreApiRouter) {
        scope.launch {
            try {
                fetchAndCacheModels(r)
                logger.info { "Pre-loaded ${TuiSettingsScreen.getCachedModelCount()} models from providers" }
            } catch (e: Exception) {
                logger.debug(e) { "Background model loading failed (non-critical)" }
            }
        }
    }

    private suspend fun fetchAndCacheModels(r: CoreApiRouter, fetchIfMissing: Boolean = true) {
        val models = r.configRouter.getModelsWithVisibility(fetchIfMissing = fetchIfMissing)
        val entries = models.map { model ->
            TuiSettingsScreen.CachedModelEntry(
                id = model.id,
                provider = model.provider,
                name = model.name,
                contextSize = model.contextSize,
                pricing = model.pricing?.let {
                    TuiSettingsScreen.CachedPricing(it.inputPer1MTokens, it.outputPer1MTokens)
                },
                showInDropdown = model.showInDropdown
            )
        }
        _settingsSelectedField.value = TuiSettingsScreen.fieldAfter(_settingsTab.value, _settingsSelectedField.value) {
            TuiSettingsScreen.refreshModels(entries)
        }
        _settingsCacheVersion.update { it + 1 }
    }

    /** Built-in and config.yaml model presets, as last loaded with the settings snapshot. */
    fun getModelPresets(): List<pl.jclab.refio.core.services.ModelPreset> = modelPresetsCache

    /** Space/Enter on a model row: offer it in the model pickers or stop offering it. */
    fun toggleModelShown(provider: String, modelId: String) {
        val model = TuiSettingsScreen.filteredModels().firstOrNull { it.provider == provider && it.id == modelId } ?: return
        setModelsShown(listOf(model.id), !model.showInDropdown)
    }

    /** `a` / `n` on the Models tab: show or hide every model the (filtered) list shows. */
    fun setListedModelsShown(shown: Boolean) {
        val ids = TuiSettingsScreen.filteredModels().map { it.id }
        if (ids.isEmpty()) return
        if (!bulkShowGuard.confirm(shown, ids.size)) {
            val key = if (shown) "a" else "n"
            settingsNotice("press $key again to ${if (shown) "show" else "hide"} all ${ids.size} listed models, or / to filter first")
            return
        }
        setModelsShown(ids, shown)
    }

    private val bulkShowGuard = BulkShowGuard()

    private fun setModelsShown(modelIds: List<String>, shown: Boolean) {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            try {
                r.configRouter.setModelsShown(modelIds, shown)
                fetchAndCacheModels(r, fetchIfMissing = false)
                settingsNotice(
                    (if (modelIds.size == 1) modelIds.first() else "${modelIds.size} models") +
                        (if (shown) " shown" else " hidden") + " in the model pickers"
                )
            } catch (e: Exception) {
                logger.warn(e) { "Failed to change model visibility" }
                noteNotSaved("model visibility", e)
            }
        }
    }

    /** Opens or closes the list of presets; the cursor goes to the picked preset, or back to its row. */
    fun showModelPresetList(open: Boolean) {
        TuiSettingsScreen.presetListOpen = open
        selectSettingsField(if (open) "${TuiSettingsScreen.MODEL_PRESET_PREFIX}${TuiSettingsScreen.presetIndex}" else TuiSettingsScreen.PRESET_FIELD)
    }

    /** Enter in the open list: the preset becomes the picked one; nothing is applied yet. */
    fun pickModelPreset(index: Int) {
        TuiSettingsScreen.presetIndex = index
        TuiSettingsScreen.presetListOpen = false
        selectSettingsField(TuiSettingsScreen.PRESET_APPLY_FIELD)
    }

    private fun selectSettingsField(sectionKey: String) {
        val index = TuiSettingsScreen.fieldsFor(_settingsTab.value).indexOfFirst { it.sectionKey == sectionKey }
        if (index >= 0) settingsSelectField(index)
        _settingsCacheVersion.update { it + 1 }
    }

    /** Put the models of a preset in the model slots. */
    fun applyModelPreset(index: Int) {
        val r = router ?: return
        val preset = modelPresetsCache.getOrNull(index) ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val result = r.configRouter.applyModelPreset(preset)
                refreshSettingsCacheBlocking(r)
                fetchAndCacheModels(r, fetchIfMissing = false)
                settingsNotice(
                    when {
                        !result.applied -> "preset ${preset.name} not applied: ${result.missingModels.joinToString()} not available (API key or model missing)"
                        result.missingModels.isEmpty() -> "preset ${preset.name} applied"
                        else -> "preset ${preset.name} applied; not available, inherit the default: ${result.missingModels.joinToString()}"
                    },
                    error = result.missingModels.isNotEmpty()
                )
            } catch (e: Exception) {
                logger.warn(e) { "Failed to apply preset ${preset.name}" }
                noteNotSaved("preset ${preset.name}", e)
            }
        }
    }

    /** Filter of the model list on the Models tab; applied while typing. */
    private fun setModelFilter(text: String) {
        _settingsSelectedField.value = TuiSettingsScreen.fieldAfter(_settingsTab.value, _settingsSelectedField.value) {
            TuiSettingsScreen.modelFilter = text
        }
        _settingsCacheVersion.update { it + 1 }
    }

    // ========================================================================
    // Settings methods (coordinator-owned)
    // ========================================================================

    private val settingsSections = listOf(
        "general", "providers", "default_model", "models", "prompts", "rag",
        "mcp", "docs", "tools", "subagents", "advanced", "theme", "limits", "attempts", "ui"
    )

    /** Cached config section snapshot. Safe to call from render/input threads. */
    fun getConfigSection(section: String): Map<String, String> =
        (configSectionCache[section] ?: emptyMap()).let { stored ->
            // The network block can come from `--no-egress`; the stored value would then contradict the status.
            if (section == "general") stored + ("no_egress_enabled" to session.noEgressEnabled.value.toString()) else stored
        }

    /** Built-in defaults of the section's keys that no database row or YAML file sets. */
    fun getConfigDefaults(section: String): Map<String, String> =
        configDefaultsCache[section] ?: emptyMap()

    /** Reload the settings snapshot (config sections + tool permissions) off the render thread. */
    fun refreshSettingsCache() {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            refreshSettingsCacheBlocking(r)
        }
    }

    /** The status shows what the network gate does, wherever the setting came from. */
    private fun showNoEgressInEffect(r: CoreApiRouter) =
        session.setNoEgressEnabled(NetworkPolicy(r.configService).isNoEgressEnabled(taskId))

    private fun refreshSettingsCacheBlocking(r: CoreApiRouter) {
        showNoEgressInEffect(r)
        for (section in settingsSections) {
            val stored = try {
                r.configRouter.getConfig(section, "app").settings.mapValues { it.value.toString() }
            } catch (e: Exception) {
                logger.warn(e) { "Failed to get config section: $section" }
                emptyMap()
            }
            // A key with no database row is still in effect from ~/.refio/config.yaml or its default;
            // without this a flag the engine reads as on is drawn as an empty checkbox.
            val unstored = try {
                r.configRouter.getUnstoredValues(section)
            } catch (e: Exception) {
                logger.warn(e) { "Failed to resolve unstored config values: $section" }
                emptyMap()
            }
            configSectionCache[section] = unstored.filterValues { it.fromYaml }.mapValues { it.value.value } + stored
            configDefaultsCache[section] = unstored.filterValues { !it.fromYaml }.mapValues { it.value.value }
        }
        modelPresetsCache = try {
            r.configRouter.listModelPresets()
        } catch (e: Exception) {
            logger.warn(e) { "Failed to load model presets" }
            emptyList()
        }
        toolPermissionsCache = try {
            r.toolRouter.getToolPermissions().tools
        } catch (e: Exception) {
            logger.warn(e) { "Failed to load tool permissions" }
            emptyList()
        }
        toolDefinitionsCache = try {
            r.toolRouter.getAvailableToolDefinitions().associateBy { it.name }
        } catch (e: Exception) {
            logger.warn(e) { "Failed to load tool definitions" }
            emptyMap()
        }
        // Bump the version so the merged state flow re-renders with the new snapshot.
        _settingsCacheVersion.update { it + 1 }
    }

    fun updateConfig(section: String, key: String, value: String) {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            try {
                r.configRouter.updateConfig(section, "app", null, mapOf(key to value))
                if ("$section.$key" == ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key) modelOverride.noEgressChosen(value.toBoolean())
                noteSaved()
            } catch (e: Exception) {
                logger.warn(e) { "Failed to update config: $section.$key" }
                noteNotSaved("$section.$key", e)
            }
            // Reloading shows the stored value again, so a refused change visibly goes back.
            refreshSettingsCacheBlocking(r)
            // Provider context sizes and the context ceiling change the window the engine uses.
            resolveContextWindow(_model.value)
        }
    }

    fun resetAllSettings() {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            try {
                r.configRouter.resetAllSettingsToDefaults()
                settingsNotice("reset to defaults ${java.time.LocalTime.now().format(NOTICE_TIME)}")
            } catch (e: Exception) {
                logger.warn(e) { "Failed to reset settings" }
                noteNotSaved("reset", e)
            }
            refreshSettingsCacheBlocking(r)
        }
    }

    fun refreshSettingsModels() {
        val r = router ?: return
        scope.launch {
            try {
                settingsNotice("refreshing models${Typography.ellipsis}")
                fetchAndCacheModels(r)
                settingsNotice("loaded ${TuiSettingsScreen.getCachedModelCount()} models")
            } catch (e: Exception) {
                logger.warn(e) { "Failed to refresh models" }
                settingsNotice("models not refreshed: ${e.message ?: e.javaClass.simpleName}", error = true)
            }
        }
    }

    fun settingsFieldUp() {
        _settingsSelectedField.update { (it - 1).coerceAtLeast(0) }
    }

    fun settingsSelectField(index: Int) {
        val lastIndex = (TuiSettingsScreen.fieldCount(_settingsTab.value) - 1).coerceAtLeast(0)
        _settingsSelectedField.value = index.coerceIn(0, lastIndex)
    }

    fun settingsFieldDown() {
        val lastIndex = (TuiSettingsScreen.fieldCount(_settingsTab.value) - 1).coerceAtLeast(0)
        _settingsSelectedField.update { (it + 1).coerceAtMost(lastIndex) }
    }

    /**
     * Two-step reset guard: first R arms, second R within the armed state resets.
     * Any other settings action disarms via [disarmSettingsReset].
     */
    fun armSettingsReset() {
        _settingsResetArmed.value = true
    }

    fun disarmSettingsReset() {
        if (_settingsResetArmed.value) {
            _settingsResetArmed.value = false
        }
    }

    fun isSettingsResetArmed(): Boolean = _settingsResetArmed.value

    /** Cached tool permissions snapshot (refreshed by [refreshSettingsCache]). */
    fun getToolPermissions(): List<ToolPermissionDto> = toolPermissionsCache

    /** Cached tool definitions by name: category and description for the Tools settings tab. */
    fun getToolDefinitions(): Map<String, pl.jclab.refio.core.api.ToolDefinitionInfo> = toolDefinitionsCache

    /** `a`/`k`/`x` on the Tools tab: one value for every tool of a group, in the plan or the agent column. */
    fun setToolGroupPermission(toolNames: List<String>, agentMode: Boolean, value: String) {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            val failed = mutableListOf<String>()
            val current = try {
                r.toolRouter.getToolPermissions().tools.associateBy { it.toolName }
            } catch (e: Exception) {
                logger.warn(e) { "Failed to read tool permissions" }
                noteNotSaved("tool permissions could not be read", e)
                return@launch
            }
            for (name in toolNames) {
                val perm = current[name]
                if (perm == null) {
                    failed += name
                    continue
                }
                val request = if (agentMode) {
                    SetToolPermissionRequest(planMode = perm.planMode, agentMode = value)
                } else {
                    SetToolPermissionRequest(planMode = value, agentMode = perm.agentMode)
                }
                try {
                    r.toolRouter.setToolPermission(name, request)
                } catch (e: Exception) {
                    logger.warn(e) { "Failed to set permission for $name" }
                    failed += name
                }
            }
            _settingsNotice.value = if (failed.isEmpty()) {
                SettingsNotice("saved ${java.time.LocalTime.now().format(NOTICE_TIME)}", error = false)
            } else {
                SettingsNotice("not saved: ${failed.joinToString(", ")}", error = true)
            }
            refreshSettingsCacheBlocking(r)
        }
    }

    private fun noteSaved() = settingsNotice("saved ${java.time.LocalTime.now().format(NOTICE_TIME)}")

    /** Feedback of a settings action, shown in the status bar of the Settings screen (the chat is not visible there). */
    private fun settingsNotice(text: String, error: Boolean = false) {
        _settingsNotice.value = SettingsNotice(text, error)
    }

    private fun noteNotSaved(what: String, e: Exception) {
        _settingsNotice.value = SettingsNotice("not saved: $what (${e.message ?: e.javaClass.simpleName})", error = true)
    }

    /** Cycle ON -> ASK -> OFF for one tool/mode; persists through the tool-permissions API. */
    fun cycleToolPermission(toolName: String, agentMode: Boolean) {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val current = r.toolRouter.getToolPermissions().tools.firstOrNull { it.toolName == toolName }
                    ?: return@launch
                val cycle = listOf("ON", "ASK", "OFF")
                fun next(value: String): String {
                    val idx = cycle.indexOf(value.uppercase())
                    return cycle[(idx + 1).mod(cycle.size)]
                }
                val request = if (agentMode) {
                    SetToolPermissionRequest(planMode = current.planMode, agentMode = next(current.agentMode))
                } else {
                    SetToolPermissionRequest(planMode = next(current.planMode), agentMode = current.agentMode)
                }
                r.toolRouter.setToolPermission(toolName, request)
                noteSaved()
            } catch (e: Exception) {
                logger.warn(e) { "Failed to cycle permission for $toolName" }
                noteNotSaved(toolName, e)
            }
            refreshSettingsCacheBlocking(r)
        }
    }

    fun settingsStartEdit(fieldKey: String, currentValue: String) {
        _settingsEditingField.value = fieldKey
        _settingsEditBuffer.value = currentValue
    }

    fun settingsUpdateEditBuffer(text: String) {
        _settingsEditBuffer.value = text
        if (_settingsEditingField.value == TuiSettingsScreen.MODEL_FILTER_KEY) setModelFilter(text)
    }

    fun settingsCancelEdit() {
        if (_settingsEditingField.value == TuiSettingsScreen.MODEL_FILTER_KEY) setModelFilter("")
        _settingsEditingField.value = null
        _settingsEditBuffer.value = ""
    }

    fun settingsCommitEdit() {
        val field = _settingsEditingField.value ?: return
        val value = _settingsEditBuffer.value
        if (field == TuiSettingsScreen.MODEL_FILTER_KEY) {
            // The filter is view state, not a setting: keep it and close the editor.
            setModelFilter(value)
            _settingsEditingField.value = null
            _settingsEditBuffer.value = ""
            return
        }
        val modelOperation = when (field) {
            "default_model.chat" -> ModelOperation.DEFAULT
            "default_model.plan" -> ModelOperation.PLAN
            "default_model.agent" -> ModelOperation.CODING
            "default_model.weak" -> ModelOperation.WEAK
            "default_model.strong" -> ModelOperation.STRONG
            "default_model.decision" -> ModelOperation.DECISION
            else -> null
        }
        if (modelOperation != null) {
            // Model slots persist as JSON {"modelId","provider"} via setDefaultModel — the shape
            // ModelSelectionService reads back. The generic raw-string updateConfig path below
            // would write an unparseable "provider/model" string (the bug this routing fixes).
            commitModelSlot(modelOperation, value)
        } else {
            val parts = field.split(".", limit = 2)
            if (parts.size == 2) {
                updateConfig(parts[0], parts[1], value)
            }
        }
        _settingsEditingField.value = null
        _settingsEditBuffer.value = ""
    }

    /**
     * Persist a `default_model.*` slot through [setDefaultModel] (JSON shape). Accepts the friendly
     * `provider/modelId` form, the already-stored JSON, or blank/`inherit` (clears to the parent slot).
     */
    private fun commitModelSlot(operation: ModelOperation, value: String) {
        val r = router ?: return
        val trimmed = value.trim()
        val (provider, modelId) = when {
            trimmed.isEmpty() || trimmed.equals(ConfigService.INHERIT_MODEL_VALUE, ignoreCase = true) ->
                ConfigService.INHERIT_MODEL_VALUE to ConfigService.INHERIT_MODEL_VALUE
            trimmed.startsWith("{") -> {
                val id = Regex(""""modelId"\s*:\s*"([^"]*)"""").find(trimmed)?.groupValues?.get(1)
                val prov = Regex(""""provider"\s*:\s*"([^"]*)"""").find(trimmed)?.groupValues?.get(1)
                if (id == null || prov == null) {
                    settingsNotice("not saved: '$value' is not provider/model (e.g. ollama/qwen3.5:9b)", error = true)
                    return
                }
                prov to id
            }
            else -> {
                // Split on the FIRST slash only — a modelId may itself contain slashes.
                val slash = trimmed.indexOf('/')
                if (slash <= 0 || slash == trimmed.length - 1) {
                    settingsNotice("not saved: '$value' is not provider/model (e.g. ollama/qwen3.5:9b)", error = true)
                    return
                }
                trimmed.substring(0, slash) to trimmed.substring(slash + 1)
            }
        }
        scope.launch(Dispatchers.IO) {
            try {
                r.configRouter.setDefaultModel(SetDefaultModelRequest(operation, modelId, provider), taskId = null)
                noteSaved()
            } catch (e: Exception) {
                logger.warn(e) { "Failed to set model slot $operation = $provider/$modelId" }
                noteNotSaved("model ${operation.name.lowercase()}", e)
            }
            refreshSettingsCacheBlocking(r)
        }
    }

    fun settingsToggleBool(section: String, key: String, currentValue: Boolean) {
        updateConfig(section, key, (!currentValue).toString())
    }

    fun exportUserConfig() {
        scope.launch {
            try {
                val r = router ?: return@launch
                val configFile = File(System.getProperty("user.home"), ".refio/config.yaml")
                configFile.parentFile?.mkdirs()
                val sections = listOf("general", "providers", "models", "limits", "advanced", "tools", "rag", "ui")
                val yaml = buildString {
                    appendLine("# Refio configuration — exported from TUI")
                    for (section in sections) {
                        val resp = r.configRouter.getConfig(section, "APP")
                        val settings = resp.settings
                        if (settings.isNotEmpty()) {
                            appendLine("$section:")
                            for ((key, value) in settings.entries.sortedBy { it.key }) {
                                val safe = if (key.contains("api_key") || key.contains("token")) "****" else value.toString()
                                appendLine("  $key: $safe")
                            }
                        }
                    }
                }
                configFile.writeText(yaml)
                settingsNotice("exported to ${configFile.absolutePath}")
            } catch (e: Exception) {
                settingsNotice("export failed: ${e.message ?: e.javaClass.simpleName}", error = true)
            }
        }
    }

    fun exportProjectConfig() {
        scope.launch {
            try {
                val r = router ?: return@launch
                val configFile = File(projectPath.toFile(), ".refio/config.yaml")
                configFile.parentFile?.mkdirs()
                val sections = listOf("general", "limits", "tools", "rag", "ui")
                val yaml = buildString {
                    appendLine("# Refio project configuration — exported from TUI")
                    for (section in sections) {
                        val resp = r.configRouter.getConfig(section, "PROJECT")
                        val settings = resp.settings
                        if (settings.isNotEmpty()) {
                            appendLine("$section:")
                            for ((key, value) in settings.entries.sortedBy { it.key }) {
                                appendLine("  $key: $value")
                            }
                        }
                    }
                }
                configFile.writeText(yaml)
                settingsNotice("exported to ${configFile.absolutePath}")
            } catch (e: Exception) {
                settingsNotice("export failed: ${e.message ?: e.javaClass.simpleName}", error = true)
            }
        }
    }

    fun reloadConfig() {
        refreshSettingsCache()
        settingsNotice("reloaded ${java.time.LocalTime.now().format(NOTICE_TIME)}")
    }

    fun testProviderConnection(provider: String) {
        scope.launch {
            val r = router ?: return@launch
            try {
                chat.addSystemMessage("Testing connection to $provider...")
                val config = getConfigSection("providers")
                val result = r.configRouter.testProviderConnection(provider, config)
                if (result.success) {
                    chat.addSystemMessage("$provider: Connected (${result.latencyMs}ms)")
                } else {
                    chat.addSystemMessage("$provider: ${result.message}")
                }
            } catch (e: Exception) {
                chat.addSystemMessage("$provider test failed: ${e.message}")
            }
        }
    }

    // ========================================================================
    // Delegation methods — forward to sub-VMs so callers (TuiInputHandler) work unchanged
    // ========================================================================

    // --- Chat delegations ---
    fun sendMessage(input: String) = chat.sendMessage(input)
    fun getSlashPrompts() = chat.getSlashPrompts()
    fun processSlashPrompts(text: String) = chat.processSlashPrompts(text)
    fun updateInputBuffer(input: String) = chat.updateInputBuffer(input)
    fun moveCursorLeft() = chat.moveCursorLeft()
    fun moveCursorRight() = chat.moveCursorRight()
    fun insertAtCursor(char: Char) = chat.insertAtCursor(char)
    fun insertStringAtCursor(text: String) = chat.insertStringAtCursor(text)
    fun clearPasteMarker() = chat.clearPasteMarker()
    fun deleteAtCursor() = chat.deleteAtCursor()
    fun chatScrollUp() = chat.chatScrollUp()
    fun chatScrollDown() = chat.chatScrollDown()
    fun chatScrollReset() = chat.chatScrollReset()
    fun addSystemMessage(content: String) = chat.addSystemMessage(content)
    fun messageSelectionUp() = chat.messageSelectionUp()
    fun messageSelectionDown() = chat.messageSelectionDown()
    fun clearMessageSelection() = chat.clearMessageSelection()
    fun selectedTranscriptUnit(): TranscriptUnit? = chat.selectedUnit()
    fun toggleToolRowExpanded(key: String) = chat.toggleToolRow(key)
    fun toggleLastToolGroup() = chat.toggleLastToolGroup()

    /** Opens a tool call's whole output in the content viewer. */
    fun openToolOutput(row: ToolCallRow) =
        obs.openContentViewer(listOf(row.toolName, row.argument).filter { it.isNotBlank() }.joinToString("  "), row.result.ifEmpty { "(no output yet)" })

    /** Opens a whole message (a long prompt shown clipped) in the content viewer. */
    fun viewFullMessage(message: TuiChatMessage) =
        obs.openContentViewer(if (message.role == "user") "Prompt" else "Message", message.content)
    fun answerQuestion(answer: String) = chat.answerQuestion(answer)
    fun approve(approvalId: String) = chat.approve(approvalId)
    fun reject(approvalId: String) = chat.reject(approvalId)
    fun trustAgent(agentId: String) = chat.trustAgent(agentId)
    fun isAgentTrusted(agentId: String) = chat.isAgentTrusted(agentId)

    // Tool approval (PermissionLevel.ASK)
    private val approvals get() = router?.toolApprovalService

    fun approveToolExecution(requestId: String) {
        approvals?.resolveApproval(requestId, ToolApprovalService.ApprovalDecision.Approved)
        refreshTrustRules()
    }

    /** The prompt text right now, without the few milliseconds the state snapshot lags behind typing. */
    fun liveInputBuffer(): String = chat._inputBuffer.value

    /** Whether the suggestion list is open now; the state snapshot lags it by one debounce. */
    fun liveAutocompleteVisible(): Boolean = chat._autocompleteVisible.value

    /** The suggestion picked now, as the list stands after the last key, not as the last frame drew it. */
    fun liveAutocompleteSelection(): String? =
        chat._autocompleteCandidates.value.getOrNull(chat._autocompleteSelectedIndex.value)

    /**
     * `t` does what `a` does: allow the tool for this session, limited to the file's folder when it has one,
     * and for a terminal command to the commands starting with the same words.
     */
    fun trustToolExecution(requestId: String, toolName: String) {
        val req = chat._pendingToolApproval.value?.takeIf { it.requestId == requestId }
        if (toolName in CommandPrefixPolicy.COMMAND_TOOLS) {
            allowCommandForSession(requestId, toolName, req?.commandPrefix)
            return
        }
        allowToolForSession(requestId, toolName, (req?.arguments?.get("path") as? String))
    }

    /**
     * `a` for a terminal command: approve and allow the commands starting with [prefix] for the rest of the
     * session. Without a prefix (a chained command, a shell) the call is approved once.
     */
    fun allowCommandForSession(requestId: String, toolName: String, prefix: List<String>?) {
        val service = approvals ?: return
        if (prefix == null) {
            service.resolveApproval(requestId, ToolApprovalService.ApprovalDecision.Approved)
            addSystemMessage("Approved once: this command cannot be turned into a rule.")
        } else {
            service.resolveApproval(requestId, ToolApprovalService.ApprovalDecision.Trusted(toolName, commandPrefix = prefix))
        }
        refreshTrustRules()
    }

    /** `p`: approve and stop asking about commands starting with [prefix] in this project, in later sessions too. */
    fun approveCommandPrefix(requestId: String, prefix: List<String>) {
        val service = approvals ?: return
        service.resolveApproval(requestId, ToolApprovalService.ApprovalDecision.ApprovedPrefix(prefix))
        if (CommandPrefixPolicy.display(prefix) !in router?.toolRouter?.approvedCommandPrefixes().orEmpty().map { CommandPrefixPolicy.display(it) }) {
            addSystemMessage("Approved once: the prefix could not be saved for this project.")
        } else {
            addSystemMessage("Commands starting with `${CommandPrefixPolicy.display(prefix)}` no longer ask in this project. /rules lists them.")
        }
        refreshTrustRules()
    }

    /** `/rules`: the approved prefixes of this project, numbered for `/rules remove N`. */
    fun showCommandRules() {
        val prefixes = router?.toolRouter?.approvedCommandPrefixes().orEmpty()
        if (prefixes.isEmpty()) {
            addSystemMessage("No command prefixes approved in this project. Approve one with `p` when a command asks, or see /rules suggest.")
            return
        }
        val lines = prefixes.mapIndexed { i, p -> "${i + 1}. ${CommandPrefixPolicy.display(p)}" }
        addSystemMessage("Commands that run without asking in this project:\n" + lines.joinToString("\n") + "\n/rules remove N forgets one.")
    }

    /** `/rules allow|ask|block ...`: shows or edits one of the command rule lists. */
    fun runRuleListCommand(command: pl.jclab.refio.cli.tui.input.RuleListCommand) {
        val tools = router?.toolRouter ?: run { addSystemMessage("Command rules are not available."); return }
        val action = command.action
        val name = action.name.lowercase()
        fun current(): List<pl.jclab.refio.core.tools.security.CommandRule> = when (action) {
            pl.jclab.refio.core.tools.security.RuleAction.ALLOW -> tools.commandAllowRules()
            pl.jclab.refio.core.tools.security.RuleAction.ASK -> tools.commandAskRules()
            pl.jclab.refio.core.tools.security.RuleAction.BLOCK -> tools.userCommandBlockRules()
        }
        fun store(rules: List<pl.jclab.refio.core.tools.security.CommandRule>?) = when (action) {
            pl.jclab.refio.core.tools.security.RuleAction.ALLOW -> tools.setCommandAllowRules(rules)
            pl.jclab.refio.core.tools.security.RuleAction.ASK -> tools.setCommandAskRules(rules)
            pl.jclab.refio.core.tools.security.RuleAction.BLOCK -> tools.setUserCommandBlockRules(rules.orEmpty())
        }
        val meaning = when (action) {
            pl.jclab.refio.core.tools.security.RuleAction.ALLOW ->
                "run without asking when the terminal tool is set to Ask (only if the line runs nothing else and stays in the project)"
            pl.jclab.refio.core.tools.security.RuleAction.ASK -> "always ask, even when the terminal tool is set to On"
            pl.jclab.refio.core.tools.security.RuleAction.BLOCK -> "are refused in every project, on top of the built-in rules"
        }
        try {
            when (command) {
                is pl.jclab.refio.cli.tui.input.RuleListCommand.Show -> {
                    val rules = current()
                    val builtIn = when (action) {
                        pl.jclab.refio.core.tools.security.RuleAction.ALLOW -> tools.commandAllowRulesAreDefault()
                        pl.jclab.refio.core.tools.security.RuleAction.ASK -> tools.commandAskRulesAreDefault()
                        pl.jclab.refio.core.tools.security.RuleAction.BLOCK -> false
                    }
                    val lines = rules.mapIndexed { i, r -> "${i + 1}. ${r.pattern}" + (if (r.description.isNotBlank()) "  (${r.description})" else "") }
                    addSystemMessage(
                        "Commands that $meaning" + (if (builtIn) " - built-in list" else "") + ":\n" +
                            (if (lines.isEmpty()) "(none)" else lines.joinToString("\n")) +
                            "\n/rules $name add <regex> [-- why], /rules $name remove N" +
                            (if (action != pl.jclab.refio.core.tools.security.RuleAction.BLOCK) ", /rules $name reset" else "")
                    )
                }
                is pl.jclab.refio.cli.tui.input.RuleListCommand.Add -> {
                    pl.jclab.refio.core.tools.security.UserCommandBlockRules.problemWith(command.pattern)?.let {
                        addSystemMessage("Not added: $it")
                        return
                    }
                    store(current() + pl.jclab.refio.core.tools.security.UserCommandBlockRules.rule(command.pattern, command.description, action))
                    addSystemMessage("Added to the $name rules: ${command.pattern}")
                }
                is pl.jclab.refio.cli.tui.input.RuleListCommand.Remove -> {
                    val rules = current()
                    val rule = rules.getOrNull(command.number - 1)
                    if (rule == null) {
                        addSystemMessage("No $name rule number ${command.number}. /rules $name lists them.")
                        return
                    }
                    store(rules - rule)
                    addSystemMessage("Removed from the $name rules: ${rule.pattern}")
                }
                is pl.jclab.refio.cli.tui.input.RuleListCommand.Reset -> {
                    store(null)
                    addSystemMessage("The $name rules are the built-in list again.")
                }
            }
        } catch (e: Exception) {
            logger.warn(e) { "Command rule list change failed" }
            addSystemMessage("Could not change the $name rules: ${e.message}")
        }
    }

    /** `/rules remove N`. */
    fun removeCommandRule(number: Int) {
        val prefixes = router?.toolRouter?.approvedCommandPrefixes().orEmpty()
        val prefix = prefixes.getOrNull(number - 1)
        if (prefix == null) {
            addSystemMessage("No prefix number $number. /rules lists them.")
            return
        }
        router?.toolRouter?.removeApprovedCommandPrefix(prefix)
        addSystemMessage("`${CommandPrefixPolicy.display(prefix)}` asks again from now on.")
    }

    /** The last `/rules suggest` list, so `/rules suggest apply 1,3` picks from what the user saw. */
    private var lastCommandSuggestions: List<pl.jclab.refio.core.services.CommandRuleSuggester.Suggestion> = emptyList()

    /** `/rules suggest`: prefixes proposed from the commands approved here; nothing is saved. */
    fun suggestCommandRules() {
        val suggestions = router?.toolRouter?.suggestCommandPrefixes().orEmpty()
        lastCommandSuggestions = suggestions
        if (suggestions.isEmpty()) {
            addSystemMessage("Nothing to propose: no command was approved by you three times in the last 90 days that is not already allowed.")
            return
        }
        val lines = suggestions.mapIndexed { i, s ->
            "${i + 1}. ${CommandPrefixPolicy.display(s.prefix)}  (approved ${s.count} times; e.g. ${s.examples.joinToString("; ")})"
        }
        addSystemMessage("Prefixes you could stop being asked about in this project:\n" + lines.joinToString("\n") +
            "\n/rules suggest apply 1,3 approves the ones you pick.")
    }

    /** `/rules suggest apply 1,3`: approves the picked proposals of the last list. */
    fun applyCommandSuggestions(numbers: List<Int>) {
        if (lastCommandSuggestions.isEmpty()) {
            addSystemMessage("Run /rules suggest first.")
            return
        }
        val picked = numbers.distinct().mapNotNull { lastCommandSuggestions.getOrNull(it - 1) }
        if (picked.isEmpty() || picked.size != numbers.distinct().size) {
            addSystemMessage("Pick numbers from 1 to ${lastCommandSuggestions.size}.")
            return
        }
        val saved = picked.filter { router?.toolRouter?.addApprovedCommandPrefix(it.prefix) == true }
        addSystemMessage("Approved: " + saved.joinToString(", ") { "`${CommandPrefixPolicy.display(it.prefix)}`" }.ifEmpty { "nothing" })
    }

    /**
     * `a`: approve and allow [toolName] for the rest of the session. A call with a file path is allowed only
     * in that file's folder; a tool without a path (a command, a search) is allowed everywhere, as the
     * plugin's trust button does. A path that cannot become a safe rule is approved once instead.
     */
    fun allowToolForSession(requestId: String, toolName: String, path: String?) {
        val service = approvals ?: return
        val folder = path?.let { FolderTrustRule.folderOf(it) }
        if (path != null && folder == null) {
            service.resolveApproval(requestId, ToolApprovalService.ApprovalDecision.Approved)
            addSystemMessage("Approved once: $path cannot be turned into a folder rule.")
            refreshTrustRules()
            return
        }
        val decision = ToolApprovalService.ApprovalDecision.Trusted(toolName, folder?.let { Regex(FolderTrustRule.pattern(it)) })
        try {
            service.resolveApproval(requestId, decision)
        } catch (e: IllegalArgumentException) {
            logger.warn(e) { "Folder rule refused by the approval service" }
            service.resolveApproval(requestId, ToolApprovalService.ApprovalDecision.Approved)
            addSystemMessage("Approved once: the folder rule could not be saved (${e.message}).")
        }
        refreshTrustRules()
    }

    fun rejectToolExecution(requestId: String) {
        approvals?.resolveApproval(requestId, ToolApprovalService.ApprovalDecision.Rejected())
        refreshTrustRules()
    }

    /** `n`: reject and put the cursor in the prompt so the user can say what to do instead. */
    fun rejectWithChangeRequest(requestId: String) {
        rejectToolExecution(requestId)
        chat.updateInputBuffer(pl.jclab.refio.cli.tui.components.ApprovalFrame.CHANGE_REQUEST_PREFIX)
    }

    /** `d`: the full diff of a write, or every argument of any other call, while the approval keeps waiting. */
    fun openApprovalDiff() {
        val req = chat._pendingToolApproval.value ?: return
        val title = req.proposedChange?.let { "diff  ${it.filePath}" } ?: "call  ${req.toolName}"
        obs.openContentViewer(title, pl.jclab.refio.cli.tui.components.ApprovalFrame.fullText(req))
    }

    fun approvalChoiceUp() = chat._approvalChoice.update { (it - 1).coerceAtLeast(0) }
    fun approvalChoiceDown(choices: Int) = chat._approvalChoice.update { (it + 1).coerceAtMost((choices - 1).coerceAtLeast(0)) }

    private fun refreshTrustRules() {
        chat._trustRules.value = runCatching { approvals?.activeTrustRules() }.getOrNull().orEmpty()
    }

    /** Names of the prompt templates; a template wins over a slash action of the same name. */
    fun slashTemplateNames(): List<String> = chat.getSlashPrompts().map { it.name }

    /** Switches straight to [mode] (`/plan`), unlike [cycleMode]. */
    fun switchMode(mode: String) = session.switchMode(mode)

    fun cycleAgentFilter() = chat.cycleAgentFilter()
    fun togglePanelFocus() = chat.togglePanelFocus()
    fun copyLastMessageToClipboard() = chat.copyLastMessageToClipboard()
    fun copyAllConversation() = chat.copyAllConversation()
    fun showCurrentPrompt() = chat.showCurrentPrompt()
    /** `/undo`: show what undoing the last turn that changed files would do. */
    fun prepareUndo() = rewind.prepareUndo()
    /** `/undo confirm`: apply it. */
    fun confirmUndo() = rewind.confirmUndo()

    /** `/rewind`: the screen of the session's turns. */
    fun openRewind() {
        rewind.load()
        _screen.value = TuiScreen.REWIND
    }

    /** `/rewind` with the turn of [userMessageId] selected, as `r` on the changes screen opens it. */
    fun openRewindAt(userMessageId: String) {
        openRewind()
        rewind.select(userMessageId)
    }

    /** `/changes`: what each turn and the whole session did to the files. */
    fun openChanges() {
        if (_screen.value != TuiScreen.CHANGES) setScreen(TuiScreen.CHANGES)
    }

    /** Enter on the changes screen: the selected file's whole diff in the viewer. */
    fun openSelectedChangeDiff() {
        val row = changes.selected() ?: return
        val file = row.file ?: return
        val where = row.turn?.preview?.let { "turn \"$it\"" } ?: "whole session"
        obs.openContentViewer("${file.path} · $where", file.diff)
    }
    fun resendLastMessage() = chat.resendLastMessage()
    fun editMessage(messageIndex: Int?) = chat.editMessage(messageIndex)
    fun continueConversation() = chat.continueConversation()

    /**
     * Output-limit notice `s`: switch the task to PLAN (as Shift+Tab would) and put a request to split the task
     * into the prompt. Nothing goes to the model until the user sends it.
     */
    fun splitIntoSteps() {
        session.switchMode("PLAN")
        chat.updateInputBuffer(pl.jclab.refio.cli.tui.components.OutputLimitNotice.SPLIT_PROMPT)
        chat.addSystemMessage("PLAN mode. Enter sends the request to split the task into steps; edit it first if you like.")
    }

    /**
     * Output-limit notice `l`: double `limits.max_output_size` (saved like any setting, as the plugin's
     * settings would) and continue once the new value is stored.
     */
    fun raiseOutputLimitAndContinue() {
        val r = router ?: return
        val raised = pl.jclab.refio.cli.tui.components.OutputLimitNotice.raisedLimit(stateFlow.value.maxOutputTokens)
        scope.launch(Dispatchers.IO) {
            try {
                r.configRouter.updateConfig("limits", "app", null, mapOf("max_output_size" to raised.toString()))
            } catch (e: Exception) {
                logger.warn(e) { "Failed to raise the output limit" }
                addSystemMessage("Could not raise the output limit: ${e.message}")
                return@launch
            }
            refreshSettingsCacheBlocking(r)
            addSystemMessage("Output limit raised to $raised tokens (Settings, limits.max_output_size).")
            chat.continueConversation()
        }
    }
    fun summarizeConversation() = chat.summarizeConversation()
    fun exportConversation(path: String) = chat.exportConversation(path)

    /** `!command`: run it in the project directory without the model; see [TuiChatViewModel.runShellCommand]. */
    fun runShellCommand(command: String, askModel: Boolean = false) = chat.runShellCommand(command, askModel)

    /** `/export [file]`: the conversation as Markdown, by default `refio-<session>.md` in the project. */
    fun exportConversationTo(path: String?) {
        val target = path?.let { projectPath.resolve(it) }
            ?: projectPath.resolve("refio-${(taskId ?: "session").take(8)}.md")
        if (chat.exportConversation(target.toString())) chat.addSystemMessage("Conversation written to $target")
        else chat.addSystemMessage("Nothing written: the conversation is empty or $target cannot be written.")
    }

    /** `/status` and `/cost`: what this session runs on and what it has used so far. */
    fun showStatus() {
        val st = stateFlow.value
        val context = if (st.contextMaxTokens > 0) {
            "${st.contextUsedTokens} of ${st.contextMaxTokens} tokens (${st.contextUsedTokens.toLong() * 100 / st.contextMaxTokens}%)"
        } else "not known"
        val lines = buildList {
            add("model    ${st.model ?: "default"}")
            add("mode     ${st.mode.lowercase()} · exec ${st.executionMode.lowercase()} · effort ${st.reasoningEffort.name.lowercase()}")
            add("egress   ${if (st.noEgressEnabled) "blocked" else "allowed"}")
            add("tokens   ${st.totalTokens}")
            add("cost     $" + String.format(java.util.Locale.US, "%.4f", st.totalCostUsd))
            add("context  $context")
        }
        chat.addSystemMessage(lines.joinToString("\n"))
    }

    /** `/agents`: the subagents a message can call with `@name`. */
    fun showSubagents() {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            val agents = runCatching { r.subagentRouter?.listSubagents().orEmpty() }.getOrDefault(emptyList())
            chat.addSystemMessage(
                if (agents.isEmpty()) "No subagents. Add one under .refio/agents/ or ~/.refio/agents/."
                else "Subagents (call with @name, in PLAN or AGENT mode):\n" +
                    agents.sortedBy { it.name }.joinToString("\n") { "@${it.name}  ${it.description.lineSequence().first()}" }
            )
        }
    }

    /** `/search <words>`: messages of earlier sessions of this project, with the session ids `/resume` opens. */
    fun searchSessions(query: String) {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val hits = r.taskRouter.searchSessions(projectId, query, excludeTaskId = taskId)
                chat.addSystemMessage(pl.jclab.refio.core.services.SessionSearchService.format(query, hits))
            } catch (e: Exception) {
                logger.warn(e) { "Session search failed" }
                chat.addSystemMessage("Session search failed: ${e.message}")
            }
        }
    }

    /** Keeps the colour theme [name] (Settings > Theme); the settings status line says whether it was saved. */
    fun setTheme(name: String) = updateConfig("ui", "tui_theme", pl.jclab.refio.cli.tui.theme.ThemePalette.byName(name).name)

    /** `/theme [name|next|prev]`: list the colour themes or switch to one; the choice is saved as `ui.tui_theme`. */
    fun themeCommand(argument: String) {
        when (val outcome = pl.jclab.refio.cli.tui.theme.ThemeCommand.resolve(argument, getConfigSection("ui")["tui_theme"])) {
            is pl.jclab.refio.cli.tui.theme.ThemeCommand.Outcome.Say -> chat.addSystemMessage(outcome.text)
            is pl.jclab.refio.cli.tui.theme.ThemeCommand.Outcome.Switch -> {
                updateConfig("ui", "tui_theme", outcome.theme.name)
                chat.addSystemMessage("Theme: ${outcome.theme.name} - ${outcome.theme.description}")
            }
        }
    }

    /** `/skills`: the skills a message can call with `/name`. */
    fun showSkills() {
        val skills = chat.getSlashPrompts().filter { it.category == pl.jclab.refio.core.prompts.PromptInputProcessor.SKILL_CATEGORY }
        chat.addSystemMessage(
            if (skills.isEmpty()) "No skills. Add <name>/SKILL.md under .refio/skills/, .claude/skills/ or ~/.refio/skills/."
            else "Skills (call with /name):\n" +
                skills.sortedBy { it.name }.joinToString("\n") { "/${it.name}  ${it.description.lineSequence().first()}" }
        )
    }
    fun cancelCurrentOperation() = chat.cancelCurrentOperation()
    fun triggerAutocomplete() = chat.triggerAutocomplete()
    fun triggerCommandAutocomplete() = chat.triggerCommandAutocomplete()
    fun updateAutocompleteFilter() = chat.updateAutocompleteFilter()
    fun autocompleteNext() = chat.autocompleteNext()
    fun autocompletePrev() = chat.autocompletePrev()
    fun autocompleteAccept() = chat.autocompleteAccept()
    fun autocompleteDismiss() = chat.autocompleteDismiss()

    // --- Session delegations ---
    fun updateExecutionStatus(status: String) = session.updateExecutionStatus(status)
    fun setSubtasks(subtasks: List<pl.jclab.refio.core.api.SubtaskResponse>) = session.setSubtasks(subtasks)
    fun updateSubtaskStatus(subtaskId: String, status: String, error: String? = null) = session.updateSubtaskStatus(subtaskId, status, error)
    fun cycleMode() = session.cycleMode()
    fun cycleReasoningEffort() = session.cycleReasoningEffort()
    fun toggleNoEgress() = session.toggleNoEgress()
    fun toggleExecutionMode() = session.toggleExecutionMode()
    fun showModelSelector() = session.showModelSelector()
    fun isModelSelectorVisible() = session.isModelSelectorVisible()
    fun modelSelectorNext() = session.modelSelectorNext()
    fun modelSelectorPrev() = session.modelSelectorPrev()
    fun modelSelectorAccept() = session.modelSelectorAccept()
    fun dismissModelSelector() = session.dismissModelSelector()
    fun getModelSelectorState() = session.getModelSelectorState()
    fun showNewSessionDialog() = session.showNewSessionDialog()

    /** `/fork`: continue in a copy of this session; refused while a turn is still writing to it. */
    fun forkSession() {
        if (chat._isStreaming.value) {
            chat.addSystemMessage("Wait for the turn to finish before forking the session")
            return
        }
        session.forkSession()
    }
    fun switchSession(sessionId: String) = session.switchSession(sessionId)
    fun loadSessions() = session.loadSessions()
    fun refreshSessions() = session.refreshSessions()
    fun selectHistoryUp() = session.selectHistoryUp()
    fun selectHistoryDown() = session.selectHistoryDown()
    fun loadSelectedSession() = session.loadSelectedSession()
    fun deleteSelectedSession() = session.deleteSelectedSession()
    fun togglePinSession() = session.togglePinSession()
    fun setHistoryFilter(filter: String) = session.setHistoryFilter(filter)
    /** The history filter as it is now, not as the last frame drew it: keys can arrive faster than a frame. */
    fun liveHistoryFilter(): String = session.historyFilter.value
    fun approvePlan() = session.approvePlan()
    fun rejectPlan() = session.rejectPlan()
    fun approveSubtask(subtaskId: String) = session.approveSubtask(subtaskId)
    fun skipSubtask(subtaskId: String) = session.skipSubtask(subtaskId)
    fun deleteSubtask(subtaskId: String) = session.deleteSubtask(subtaskId)
    fun moveStepUp(index: Int) = session.moveStepUp(index)
    fun moveStepDown(index: Int) = session.moveStepDown(index)
    fun cancelAllPending() = session.cancelAllPending()
    fun replanSteps() = session.replanSteps()
    fun addStep(description: String) = session.addStep(description)
    fun togglePause() = session.togglePause()
    fun selectStep(index: Int) = session.selectStep(index)
    fun selectStepUp() = session.selectStepUp()
    fun selectStepDown() = session.selectStepDown()

    // --- Observability delegations ---
    fun ragReindex() = obs.ragReindex()
    fun ragGenerateEmbeddings() = obs.ragGenerateEmbeddings()
    fun ragSearch(query: String) = obs.ragSearch(query)
    fun ragFileUp() = obs.ragFileUp()
    fun ragFileDown() = obs.ragFileDown()
    fun ragOpenSelectedFile() = obs.ragOpenSelectedFile()
    fun ragViewSelectedChunks() = obs.ragViewSelectedChunks()
    fun ragViewChunks(filePath: String) = obs.ragViewChunks(filePath)
    fun ragStopIndexing() = obs.ragStopIndexing()
    fun ragClearIndex() = obs.ragClearIndex()

    /** `c` in the RAG panel: the first press asks, the second clears the whole index. */
    fun ragClearPressed() {
        if (_ragClearArmed.value) {
            _ragClearArmed.value = false
            obs.ragClearIndex()
        } else {
            _ragClearArmed.value = true
        }
    }

    fun disarmRagClear() {
        _ragClearArmed.value = false
    }
    fun docsAdd(url: String, depth: Int = 2) = obs.docsAdd(url, depth)
    fun docsDelete(docId: Int) = obs.docsDelete(docId)
    fun docsReindex(docId: Int) = obs.docsReindex(docId)
    fun contextSectionUp() = obs.contextSectionUp()
    fun contextSectionDown() = obs.contextSectionDown()
    fun toggleContextDetail() = obs.toggleContextDetail()
    fun contextDetailScrollUp() = obs.contextDetailScrollUp()
    fun contextDetailScrollDown() = obs.contextDetailScrollDown()
    fun toggleLogPause() = obs.toggleLogPause()
    fun logUp() = obs.logUp()
    fun logDown() = obs.logDown()
    fun toggleLogDetail() = obs.toggleLogDetail()
    fun cycleLogFilter() = obs.cycleLogFilter()
    fun openLogDetailViewer() = obs.openLogDetailViewer()
    fun cycleApiLogsFilter() = obs.cycleApiLogsFilter()
    fun apiLogUp() = obs.apiLogUp()
    fun apiLogDown() = obs.apiLogDown()
    fun toggleApiLogDetail() = obs.toggleApiLogDetail()
    fun openApiLogDetailViewer() = obs.openApiLogDetailViewer()
    fun apiLogDetailScrollUp() = obs.apiLogDetailScrollUp()
    fun apiLogDetailScrollDown() = obs.apiLogDetailScrollDown()
    fun resetApiLogDetailScroll() = obs.resetApiLogDetailScroll()
    fun debugScrollUp() = obs.debugScrollUp()
    fun debugScrollDown() = obs.debugScrollDown()
    fun fileBrowserUp() = obs.fileBrowserUp()
    fun fileBrowserDown() = obs.fileBrowserDown()
    fun fileBrowserEnter() = obs.fileBrowserEnter()
    fun fileBrowserGoUp() = obs.fileBrowserGoUp()
    fun fileBrowserToggleHidden() = obs.fileBrowserToggleHidden()
    fun fileBrowserAddAsContext() = obs.fileBrowserAddAsContext()
    fun fileBrowserOpenExternal() = obs.fileBrowserOpenExternal()
    fun fileBrowserShowInfo() = obs.fileBrowserShowInfo()
    fun fileBrowserRefresh() = obs.fileBrowserRefresh()
    fun openFileViewer(path: String, content: String) = obs.openFileViewer(path, content)
    fun openContentViewer(title: String, content: String, showLineNumbers: Boolean = false, allowAddContext: Boolean = false) =
        obs.openContentViewer(title, content, showLineNumbers, allowAddContext)
    fun closeFileViewer() = obs.closeFileViewer()
    fun showFileViewerHint() = obs.showFileViewerHint()
    fun fileViewerScrollUp() = obs.fileViewerScrollUp()
    fun fileViewerScrollDown() = obs.fileViewerScrollDown()
    fun fileViewerPageUp() = obs.fileViewerPageUp()
    fun fileViewerPageDown() = obs.fileViewerPageDown()
    fun fileViewerAddAsContext() = obs.fileViewerAddAsContext()
    fun fileViewerCopyToClipboard() = obs.fileViewerCopyToClipboard()
    fun setHelpFilter(filter: String?) = obs.setHelpFilter(filter)
    fun helpScrollUp() = obs.helpScrollUp()
    fun helpScrollDown() = obs.helpScrollDown()
    fun helpPageUp() = obs.helpPageUp()
    fun helpPageDown() = obs.helpPageDown()

    // ========================================================================
    // Methods kept on coordinator (called from main.kt, not sub-VM territory)
    // ========================================================================

    fun rateConversation(rating: Int) {
        val r = router ?: return
        val tid = taskId ?: run {
            chat.addSystemMessage("No active session to rate.")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                r.taskRouter.updateTask(tid, UpdateTaskRequest(rate = rating))
                val label = if (rating > 0) "positive" else "negative"
                chat.addSystemMessage("Conversation rated: $label")
            } catch (e: Exception) {
                chat.addSystemMessage("Failed to rate: ${e.message}")
            }
        }
    }

    /**
     * `/goal <condition>` — set a completion condition for the active task. When set, the
     * next-speaker judge (in AGENT mode) switches to strict goal-aware evaluation: it
     * keeps pushing the loop back until the transcript demonstrates that the condition
     * holds, instead of accepting the agent's first "Done." reply.
     *
     * The condition persists across session restarts (stored on the task in the DB).
     * Pass an empty/blank string from the caller side to surface a usage hint instead.
     */
    fun setGoal(condition: String) {
        val r = router ?: return
        if (condition.isBlank()) {
            chat.addSystemMessage("Usage: /goal <completion condition>  (e.g. \"all tests in src/test pass\")")
            return
        }
        // A goal set before the first message creates the session, so a long task can start with it.
        val tid = taskId ?: createNewTaskInDb(r).also { taskId = it }
        scope.launch(Dispatchers.IO) {
            try {
                r.taskRouter.setGoal(tid, condition)
                chat.addSystemMessage("◎ goal set: ${condition.take(120)}${if (condition.length > 120) "…" else ""}")
            } catch (e: IllegalArgumentException) {
                chat.addSystemMessage("Failed to set goal: ${e.message}")
            } catch (e: Exception) {
                chat.addSystemMessage("Failed to set goal: ${e.message}")
            }
        }
    }

    /**
     * `/goal clear` — remove the active completion condition. The judge falls back to
     * generic "is the turn finished?" evaluation.
     */
    fun clearGoal() {
        val r = router ?: return
        val tid = taskId ?: run {
            chat.addSystemMessage("No active session.")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val had = r.taskRouter.getGoal(tid) != null
                r.taskRouter.clearGoal(tid)
                chat.addSystemMessage(if (had) "goal cleared" else "no goal was set")
            } catch (e: Exception) {
                chat.addSystemMessage("Failed to clear goal: ${e.message}")
            }
        }
    }

    /**
     * `/goal` (no args) — print the currently active condition or report none.
     */
    /** Reads the clipboard image; replaceable so a test needs no real clipboard. */
    internal var clipboardImages: () -> ClipboardImage = { ClipboardImageReader().read() }

    /**
     * Ctrl+V / Alt+V / `/paste-image`: saves the clipboard image to `.refio/images` in the project
     * and puts an `@image:` reference to it at the cursor, the same reference a typed path gives.
     */
    fun pasteImageFromClipboard() {
        scope.launch {
            val reference = withContext(Dispatchers.IO) {
                when (val image = clipboardImages()) {
                    is ClipboardImage.Missing -> Result.failure(IllegalStateException(image.reason))
                    is ClipboardImage.Found -> runCatching {
                        ConversationImages.save(projectPath.toAbsolutePath().normalize(), image.bytes, image.mediaType)
                    }
                }
            }
            reference
                .onSuccess { path ->
                    val buffer = chat._inputBuffer.value
                    val cursor = chat._cursorPosition.value.coerceIn(0, buffer.length)
                    val before = if (cursor > 0 && !buffer[cursor - 1].isWhitespace()) " " else ""
                    chat.insertStringAtCursor("$before@image:$path ")
                    chat.addSystemMessage("Image pasted: $path")
                }
                .onFailure { e ->
                    logger.debug(e) { "Clipboard image paste failed" }
                    chat.addSystemMessage(e.message ?: "Cannot paste the clipboard image.")
                }
        }
    }

    /**
     * At start: ask when the project's commands have no answer (or changed since they were
     * trusted); say once what stays off when the answer was no.
     */
    private fun announceProjectTrust(trust: ProjectTrust) {
        when {
            trust.needsDecision -> _pendingProjectTrust.value = trust
            trust.state == ProjectTrustState.UNTRUSTED && trust.skipped.isNotEmpty() ->
                chat.addSystemMessage(
                    "Project not trusted: ${trust.skipped.size} of its command(s) stay off " +
                        "(hooks, verify.command, MCP servers or the build check). /trust shows them and asks again."
                )
        }
        bootstrap?.trustService?.storeProblem?.let { chat.addSystemMessage(it) }
    }

    /** `/trust`: the project's commands and its state, then the question again. */
    fun askProjectTrust() {
        val boot = bootstrap ?: return
        val trust = boot.currentTrust()
        if (trust.state == ProjectTrustState.NOT_NEEDED) {
            chat.addSystemMessage("This project brings no commands (hooks, verify.command, MCP servers, a build to check), so there is nothing to trust.")
            return
        }
        chat.addSystemMessage("Project trust: ${trust.state.name.lowercase()}.")
        _pendingProjectTrust.value = trust
    }

    /** The answer in the trust frame; applied from the next turn on. */
    fun decideProjectTrust(decision: ProjectTrustDecision) {
        val boot = bootstrap ?: return
        _pendingProjectTrust.value = null
        scope.launch(Dispatchers.IO) {
            try {
                val trust = boot.decideTrust(decision)
                chat.addSystemMessage(
                    when (decision) {
                        ProjectTrustDecision.TRUST -> "Project trusted: its commands run from the next turn. /trust off takes it back."
                        ProjectTrustDecision.TRUST_FOR_SESSION -> "Project trusted until Refio closes: its commands run from the next turn."
                        ProjectTrustDecision.DISTRUST -> "Project not trusted: ${trust.skipped.size} of its command(s) stay off. /trust asks again."
                    }
                )
            } catch (e: IllegalStateException) {
                chat.addSystemMessage("Could not save the answer: ${e.message}")
            }
        }
    }

    /** `/trust off`: forget the answer; the project is asked about again. */
    fun revokeProjectTrust() {
        val boot = bootstrap ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val trust = boot.revokeTrust()
                chat.addSystemMessage("Project trust forgotten: ${trust.state.name.lowercase()} now. /trust asks again.")
            } catch (e: IllegalStateException) {
                chat.addSystemMessage("Could not forget the answer: ${e.message}")
            }
        }
    }

    /** `/memory`: both memory files with their paths, as a system message. */
    fun showMemory() {
        val r = router ?: return
        scope.launch(Dispatchers.IO) {
            chat.addSystemMessage(r.projectMemoryStore.describe())
        }
    }

    fun showGoalStatus() {
        val r = router ?: return
        val tid = taskId ?: run {
            chat.addSystemMessage("No active session.")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val goal = r.taskRouter.getGoal(tid)
                chat.addSystemMessage(if (goal != null) "◎ goal: $goal" else "(no goal set — use /goal <condition> to set one)")
            } catch (e: Exception) {
                chat.addSystemMessage("Failed to get goal: ${e.message}")
            }
        }
    }

    /**
     * `/until` and `/long`: the task's long-task settings, applied by the same core router the IDE
     * uses. A setting made before the first message creates the session, so the first message
     * already runs in rounds.
     */
    fun applyLongTaskCommand(command: LongTaskCommand) {
        val r = router ?: return
        val creates = command is LongTaskCommand.Until || command is LongTaskCommand.On ||
            command is LongTaskCommand.Rounds || command is LongTaskCommand.Hours
        val tid = taskId ?: if (creates) createNewTaskInDb(r).also { taskId = it } else null
        if (tid == null) {
            chat.addSystemMessage(if (command is LongTaskCommand.Invalid) command.message else "Long task mode is off.")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                chat.addSystemMessage("⟳ " + r.longTaskRouter.handle(tid, command))
            } catch (e: Exception) {
                chat.addSystemMessage("Failed to change the long task settings: ${e.message}")
            }
        }
    }

    /**
     * `/attempts`: how many independent attempts the task's next message runs and where. Changing it
     * before the first message creates the session, so that message already runs as attempts.
     */
    fun applyAttemptsCommand(command: AttemptsCommand) {
        val r = router ?: return
        if (command is AttemptsCommand.Invalid) {
            chat.addSystemMessage(command.message)
            return
        }
        val tid = taskId ?: if (command is AttemptsCommand.Set) createNewTaskInDb(r).also { taskId = it } else null
        if (tid == null) {
            chat.addSystemMessage("⟳ " + attemptsDefaultsLine())
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                chat.addSystemMessage("⟳ " + r.longTaskRouter.handleAttempts(tid, command))
            } catch (e: Exception) {
                chat.addSystemMessage("Failed to change the attempts settings: ${e.message}")
            }
        }
    }

    /** Without a session there is no task setting yet; the defaults from Settings › Advanced apply. */
    private fun attemptsDefaultsLine(): String {
        val config = getConfigSection("attempts")
        val count = config["count"]?.toIntOrNull() ?: ConfigKeys.ATTEMPTS_COUNT.default
        return if (count <= 1) {
            "Attempts are off: each message runs once. Turn them on with /attempts <2-${AttemptsCommand.MAX_ATTEMPTS}>."
        } else {
            "Attempts are on: each message runs as $count attempts (${config["isolation"] ?: ConfigKeys.ATTEMPTS_ISOLATION.default})."
        }
    }

    fun addSnippetContext(filePath: String, startLine: Int?, endLine: Int?) {
        if (filePath.isBlank()) {
            chat.addSystemMessage("Usage: /snippet <file> [startLine] [endLine]")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val resolved = projectPath.resolve(filePath).toRealPath()
                if (!java.nio.file.Files.exists(resolved)) {
                    chat.addSystemMessage("File not found: $filePath")
                    return@launch
                }
                val allLines = java.nio.file.Files.readAllLines(resolved)
                val start = ((startLine ?: 1) - 1).coerceIn(0, allLines.size)
                val end = (endLine ?: allLines.size).coerceIn(start, allLines.size)
                val snippet = allLines.subList(start, end).joinToString("\n")

                if (snippet.length > 100_000) {
                    chat.addSystemMessage("Snippet too large (${snippet.length} chars). Max 100K.")
                    return@launch
                }

                val lineInfo = if (startLine != null || endLine != null) ":${start + 1}-$end" else ""
                val currentInput = chat._inputBuffer.value
                val ref = "@file:${filePath}$lineInfo"
                chat._inputBuffer.value = if (currentInput.isBlank()) ref else "$currentInput $ref"
                chat.addSystemMessage("Added snippet: $filePath lines ${start + 1}-$end (${end - start} lines)")
            } catch (e: Exception) {
                chat.addSystemMessage("Failed to read snippet: ${e.message}")
            }
        }
    }

    fun openFileInEditor(filePath: String) {
        if (filePath.isBlank()) {
            chat.addSystemMessage("Usage: /open <file-path>")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val resolved = projectPath.resolve(filePath).toRealPath()
                if (!java.nio.file.Files.exists(resolved)) {
                    chat.addSystemMessage("File not found: $filePath")
                    return@launch
                }
                val editor = System.getenv("EDITOR") ?: System.getenv("VISUAL") ?: "vi"
                val pb = ProcessBuilder(editor, resolved.toString())
                pb.inheritIO()
                val proc = pb.start()
                proc.waitFor()
                chat.addSystemMessage("Closed editor for: $filePath")
            } catch (e: Exception) {
                chat.addSystemMessage("Failed to open editor: ${e.message}")
            }
        }
    }
}
