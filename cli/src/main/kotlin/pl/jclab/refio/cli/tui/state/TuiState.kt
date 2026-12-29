package pl.jclab.refio.cli.tui.state

import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.core.api.SubtaskResponse

/**
 * Unified TUI state — all data needed to render the full UI.
 * Pure data classes, no Compose/Swing dependencies.
 *
 * Subtasks / plan use the core [SubtaskResponse] type directly — no TUI-specific
 * projection (DTO de-duplication, 2026-04-16).
 */
data class TuiState(
    val screen: TuiScreen = TuiScreen.MAIN,
    val activeTab: TuiTab = TuiTab.CHAT,
    val messages: List<TuiChatMessage> = emptyList(),
    val isStreaming: Boolean = false,
    val toolCallProgress: pl.jclab.refio.core.api.ToolCallProgress? = null,
    val liveThinking: String? = null,
    val agents: List<TuiAgentState> = emptyList(),
    val subtasks: List<SubtaskResponse> = emptyList(),
    val activePlan: List<SubtaskResponse>? = null,
    val isPaused: Boolean = false,
    val pendingPlanApproval: TuiPlanApproval? = null,
    val selectedStepIndex: Int = 0,
    val contextSections: List<TuiContextSection> = emptyList(),
    val logs: List<TuiLogEntry> = emptyList(),
    val apiLogs: List<TuiApiLogEntry> = emptyList(),
    val debugInfo: TuiDebugInfo = TuiDebugInfo(),
    val pendingApprovals: List<TuiPendingApproval> = emptyList(),
    val pendingToolApproval: TuiToolApprovalRequest? = null,
    /** The project's own commands, waiting for the user to trust the project or not; null when nothing is asked. */
    val pendingProjectTrust: pl.jclab.refio.core.security.ProjectTrust? = null,
    val sessions: List<pl.jclab.refio.core.api.TaskResponse> = emptyList(),
    val activeSessionId: String? = null,
    val selectedHistoryIndex: Int = 0,
    val historyFilter: String = "*", // *, CHAT, PLAN, AGENT
    /** Turns of the session on the rewind screen, oldest first. */
    val rewindTurns: List<pl.jclab.refio.core.services.SessionUndoService.UndoTurn> = emptyList(),
    val rewindSelectedIndex: Int = 0,
    /** The turn picked on the rewind screen, waiting for what to rewind; null on the list. */
    val rewindChoice: TuiRewindChoice? = null,
    /** The /changes list: the whole session, then each turn, files under their header. */
    val changesRows: List<ChangesRow> = emptyList(),
    /** Index in [changesRows] of the selected file, -1 when there is none. */
    val changesSelected: Int = -1,
    val changesDiffScroll: Int = 0,
    val mode: String = "CHAT",
    val model: String? = null,
    val executionMode: String = "AUTO", // AUTO or INTERACTIVE
    val thinkingEnabled: Boolean = false,
    val reasoningEffort: pl.jclab.refio.core.llm.ReasoningEffort = pl.jclab.refio.core.llm.ReasoningEffort.OFF,
    val noEgressEnabled: Boolean = false,
    val inputBuffer: String = "",
    val totalCostUsd: Double = 0.0,
    val totalTokens: Long = 0,
    val scrollOffset: Int = 0,
    val settingsTab: Int = 0,
    /**
     * Bumped whenever the cached settings snapshot (config sections, tool
     * permissions) is refreshed; the snapshot itself lives outside TuiState,
     * so this bump is what makes the renderer's dirty-check see a change.
     */
    val settingsCacheVersion: Int = 0,
    val autocompleteVisible: Boolean = false,
    val autocompleteCandidates: List<String> = emptyList(),
    val autocompleteSelectedIndex: Int = 0,
    val cursorPosition: Int = 0,
    val executionStatus: String = "Idle",
    val coreConnected: Boolean = true,
    val contextUsedTokens: Int = 0,
    /** Context window the engine uses for the selected model; 0 = not known yet. */
    val contextMaxTokens: Int = 0,
    /** Where [contextMaxTokens] came from (explicit provider size, provider default, model table, ...). */
    val contextWindowSource: pl.jclab.refio.core.llm.ContextWindowSource? = null,
    /** Output token limit from `limits.max_output_size` (the default when not set). */
    val maxOutputTokens: Int = pl.jclab.refio.core.config.ConfigKeys.MAX_OUTPUT_SIZE.default,
    val sessionTokensIn: Long = 0,
    val sessionTokensOut: Long = 0,
    val sessionCachedTokens: Long = 0,
    val ragIndexingProgress: Double = -1.0, // -1 = not indexing, 0..1 = progress
    val ragIndexingStatus: String = "",
    val agentFilter: String? = null, // null = show all, "agent-name" = filter to specific agent
    val modelSelectorVisible: Boolean = false,
    val modelSelectorCandidates: List<String> = emptyList(),
    val modelSelectorIndex: Int = 0,
    val pendingQuestionId: String? = null,
    /** State of a running long task (`/until`, `/long`), shown under the prompt; null for single turns. */
    val longTaskLine: String? = null,
    val pendingQuestionOptions: List<String> = emptyList(),
    val settingsSelectedField: Int = 0,
    val settingsEditingField: String? = null,
    val settingsEditBuffer: String = "",
    val settingsResetArmed: Boolean = false,
    val settingsNotice: SettingsNotice? = null,
    /** `rag.enabled` from the config; null until the settings snapshot is loaded. */
    val ragEnabled: Boolean? = null,
    /** `c` was pressed once in the RAG panel: the next `c` clears the index, any other key cancels. */
    val ragClearArmed: Boolean = false,
    val ragIndexedFiles: List<TuiRagFile> = emptyList(),
    val apiLogsFilter: String? = null, // null = show all, or provider name
    val selectedApiLogIndex: Int = 0,
    val apiLogDetailVisible: Boolean = false,
    val ragSelectedFileIndex: Int = 0,
    val ragSearchQuery: String = "",
    val ragSearchResults: List<String> = emptyList(),
    /** -1 = nothing selected (copy takes the last answer); >= 0 = index into the transcript's messages and tool rows. */
    val selectedMessageIndex: Int = -1,
    /** Tool rows whose output is expanded, by row key. */
    val expandedToolRows: Set<String> = emptySet(),
    /** Colour theme by name (`ui.tui_theme`); an unknown name draws with the default theme. */
    val themeName: String = "default",
    /** Theme shown instead of [themeName] while a theme row is selected in Settings > Theme, not saved. */
    val themePreview: String? = null,
    /** Highlighted row of the approval choice list. */
    val approvalChoice: Int = 0,
    /** Session rules allowed with `a` (tool, optional argument pattern), as the core keeps them. */
    val trustRules: List<pl.jclab.refio.core.services.turn.ToolApprovalService.TrustRuleView> = emptyList(),
    val selectedContextIndex: Int = 0,
    val pastedContent: String? = null, // non-null when large paste detected, shows marker
    // File browser state
    val helpScrollOffset: Int = 0,
    /** Text typed after `/` on the help screen; null when not filtering. */
    val helpFilter: String? = null,
    val fileBrowserPath: String = "",
    val fileBrowserEntries: List<TuiFileEntry> = emptyList(),
    val fileBrowserSelectedIndex: Int = 0,
    val fileBrowserShowHidden: Boolean = false,
    // Logs view state
    val logsPaused: Boolean = false,
    val selectedLogIndex: Int = 0,
    val logDetailVisible: Boolean = false,
    val logsFilter: String? = null, // null = show all, or level name (DEBUG, INFO, WARN, ERROR)
    // Context detail view state
    val contextDetailVisible: Boolean = false,
    val contextDetailScrollOffset: Int = 0,
    // API log detail scroll
    val apiLogDetailScrollOffset: Int = 0,
    // Panel focus indicator
    val panelFocused: Boolean = false,
    // Content viewer overlay state (used for file viewer, log detail, API log detail, debug detail)
    val fileViewerVisible: Boolean = false,
    val fileViewerPath: String = "",     // title of the viewer
    val fileViewerContent: String = "",
    val fileViewerScrollOffset: Int = 0,
    val fileViewerShowLineNumbers: Boolean = true,  // false for log/debug/API detail views
    val fileViewerAllowAddContext: Boolean = true,   // false for non-file content
    val fileViewerHintVisible: Boolean = false,      // one-shot "press Esc" hint after an unhandled key
    // Debug panel scroll
    val debugScrollOffset: Int = 0
)

/** Outcome of the last settings change: "saved HH:mm" or what was not saved and why. */
data class SettingsNotice(val text: String, val error: Boolean)

data class TuiRagFile(
    val filePath: String,
    val chunks: Int,
    val embeddings: Int,
    val sizeBytes: Long
)

enum class TuiScreen { MAIN, HISTORY, SETTINGS, HELP, REWIND, CHANGES }

enum class TuiTab(val label: String, val fKey: Int? = null) {
    CHAT("Chat"),
    STEPS("Steps"),
    CONTEXT("Context"),
    RAG("RAG"),
    LOGS("Logs"),
    DEBUG("Debug"),
    API_LOGS("API"),
    FILES("Files", fKey = 8)
}

data class TuiChatMessage(
    val id: String,
    val timestamp: Long,
    val role: String,
    val content: String,
    val agentId: String? = null,
    val agentName: String? = null,
    val agentColorIndex: Int? = null,
    val isStreaming: Boolean = false,
    val isToolStreaming: Boolean = false,
    val messageType: TuiMessageType = TuiMessageType.TEXT,
    val tokensIn: Int = 0,
    val tokensOut: Int = 0,
    val costUsd: Double = 0.0,
    val toolName: String? = null,
    val metadata: Map<String, Any?> = emptyMap(),
    /** For tool messages: the call id that pairs a call with its result. */
    val toolCallId: String? = null
) {
    /**
     * [content] trimmed and made safe to draw, scanned once per instance: the transcript reads it for every
     * tool result on every frame. A changed message is a new instance, so this cannot go stale.
     */
    val cleanContent: String by lazy { TuiRenderBuffer.cleanText(content.trim()) }
}

enum class TuiMessageType {
    TEXT,
    AGENT_STARTED,
    AGENT_COMPLETED,
    AGENT_FAILED,
    DATA_EXCHANGE,
    APPROVAL_REQUEST,
    ARTIFACT,
    TOOL_CALL,
    PLAN,
    EXECUTION_SUMMARY,
    ORCHESTRATOR_QUESTION
}

data class TuiAgentState(
    val id: String,
    val name: String,
    val status: String,
    val colorIndex: Int,
    val currentPhase: String? = null,
    val dependsOn: List<String> = emptyList(),
    val tokensUsed: Long = 0,
    val costUsd: Double = 0.0
)

data class TuiContextSection(
    val name: String,
    val category: String,
    val tokensUsed: Int,
    val tokensMax: Int,
    val percentage: Double = 0.0,
    val colorIndex: Int = 0, // index into a palette for token bar visualization
    val content: String? = null // truncated content preview
)

data class TuiLogEntry(
    val timestamp: String,
    val level: String,
    val message: String
)

data class TuiApiLogEntry(
    val id: String = "",
    val timestamp: String,
    val provider: String,
    val model: String,
    val tokensIn: Long,
    val tokensOut: Long,
    val costUsd: Double,
    val latencyMs: Int = 0,
    val httpStatus: Int? = null,
    val source: String? = null,
    val errorType: String? = null,
    val errorMessage: String? = null,
    val endpoint: String = "",
    val requestPayload: String = "",
    val responsePayload: String = "",
    val taskId: String? = null,
    val subtaskId: String? = null
)

data class TuiDebugInfo(
    val sessionId: String = "",
    val mode: String = "CHAT",
    val model: String = "default",
    val status: String = "IDLE",
    val tokensIn: Long = 0,
    val tokensOut: Long = 0,
    val costUsd: Double = 0.0,
    val messageCount: Int = 0,
    val subtaskCount: Int = 0,
    val selectedModel: String = "auto",
    val connected: Boolean = false,
    val dbPath: String = "",
    val projectRoot: String = "",
    val sessionCreatedAt: Long = 0,
    val lastUpdate: Long = 0,
    // Global LLM statistics
    val totalApiCalls: Long = 0,
    val globalTokensIn: Long = 0,
    val globalTokensOut: Long = 0,
    val globalCost: Double = 0.0,
    val avgLatencyMs: Int = 0,
    val errorCount: Long = 0
)

data class TuiPendingApproval(
    val id: String,
    val agentId: String,
    val agentName: String,
    val action: String,
    val risk: String,
    val details: Map<String, String> = emptyMap()
)

/**
 * Pending tool approval request (from PermissionLevel.ASK).
 * Displayed as inline Y/T/N prompt in TUI.
 */
data class TuiToolApprovalRequest(
    val requestId: String,
    val toolName: String,
    val description: String,
    val arguments: Map<String, Any>,
    /** Proposed file change (editing tools): rendered as a colored diff in the approval box. */
    val proposedChange: pl.jclab.refio.core.services.turn.ProposedChange? = null,
    /**
     * For a terminal command: the words "allow for this session" and "always allow in this project"
     * would cover; null when none can be offered safely.
     */
    val commandPrefix: List<String>? = null,
)

data class TuiPlanApproval(
    val taskId: String,
    val steps: List<SubtaskResponse>,
    val isVisible: Boolean = true,
)

data class TuiFileEntry(
    val name: String,
    val isDirectory: Boolean,
    val size: Long = 0,
    val lastModified: Long = 0,
    val isSymlink: Boolean = false
)
