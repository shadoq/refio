package pl.jclab.refio.cli.tui.state

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mu.KotlinLogging
import pl.jclab.refio.api.models.ContextReference
import pl.jclab.refio.api.models.SlashPrompt
import pl.jclab.refio.cli.tui.input.TuiContextValidator
import pl.jclab.refio.core.agents.events.AgentEvent
import pl.jclab.refio.core.agents.events.AgentEventBus
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.api.TurnRequest
import pl.jclab.refio.core.db.TaskMode as CoreTaskMode
import pl.jclab.refio.core.db.ExecutionMode as CoreExecutionMode
import pl.jclab.refio.core.models.api.ChatRequest
import pl.jclab.refio.core.models.api.LLMParams
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.prompts.ContextMentions
import pl.jclab.refio.core.prompts.PromptInputProcessor
import pl.jclab.refio.core.prompts.PromptTemplateContext
import pl.jclab.refio.core.services.AgentTurnLoop
import pl.jclab.refio.core.services.TurnResult
import pl.jclab.refio.core.services.longtask.LongTaskListener
import pl.jclab.refio.core.services.longtask.LongTaskState
import pl.jclab.refio.core.services.longtask.LongTaskStatusLine
import pl.jclab.refio.core.services.longtask.RoundRecord
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import pl.jclab.refio.core.session.CoreSessionService
import kotlin.coroutines.cancellation.CancellationException
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val logger = KotlinLogging.logger {}

/**
 * Chat/messaging and autocomplete state and methods, extracted from TuiViewModel.
 */
class TuiChatViewModel(
    val scope: CoroutineScope,
    internal val getRouter: () -> CoreApiRouter?,
    internal val getTaskId: () -> String?,
    internal val mode: StateFlow<String>,
    internal val model: StateFlow<String?>,
    internal val executionMode: StateFlow<String>,
    internal val agentEventBus: AgentEventBus,
    internal val getCoreSession: () -> CoreSessionService? = { null },
) {
    /** Set by coordinator after construction (breaks circular dependency with TuiWorkflowListener). */
    internal lateinit var workflowListener: TuiWorkflowListener

    // --- StateFlow fields (moved from TuiViewModel) ---

    val _messages = MutableStateFlow<List<TuiChatMessage>>(emptyList())
    val _isStreaming = MutableStateFlow(false)
    val _inputBuffer = MutableStateFlow("")
    val _cursorPosition = MutableStateFlow(0)
    val _scrollOffset = MutableStateFlow(0)
    val _selectedMessageIndex = MutableStateFlow(-1)
    val _expandedToolRows = MutableStateFlow<Set<String>>(emptySet())
    /** Highlighted row of the approval choice list (Enter picks it). */
    val _approvalChoice = MutableStateFlow(0)
    /** Rules allowed with `a` in this session, as the core keeps them. */
    val _trustRules = MutableStateFlow<List<pl.jclab.refio.core.services.turn.ToolApprovalService.TrustRuleView>>(emptyList())
    val _pastedContent = MutableStateFlow<String?>(null)
    val _pendingQuestionId = MutableStateFlow<String?>(null)
    /** Round, time and last check of a running long task, shown under the prompt. */
    val _longTaskLine = MutableStateFlow<String?>(null)
    val _pendingQuestionOptions = MutableStateFlow<List<String>>(emptyList())
    val _pendingApprovals = MutableStateFlow<List<TuiPendingApproval>>(emptyList())
    val _pendingToolApproval = MutableStateFlow<TuiToolApprovalRequest?>(null)
    val _agentFilter = MutableStateFlow<String?>(null)
    val _agents = MutableStateFlow<List<TuiAgentState>>(emptyList())
    val _panelFocused = MutableStateFlow(false)
    val _autocompleteVisible = MutableStateFlow(false)
    val _autocompleteCandidates = MutableStateFlow<List<String>>(emptyList())
    val _autocompleteSelectedIndex = MutableStateFlow(0)
    /** How long each tool call of this session took, by call id; the database does not store it. */
    internal val toolDurations = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // --- Paste detection fields ---
    @Volatile private var lastInsertTime = 0L
    @Volatile private var rapidInsertCount = 0
    private val PASTE_THRESHOLD_CHARS = 20 // chars in rapid succession to detect paste
    private val PASTE_THRESHOLD_MS = 100L // time window for rapid insertion

    // --- Agent trust (auto-approve, thread-safe) ---
    private val trustedAgents: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    // --- Cached slash prompts (custom from DB + built-in fallback) ---
    @Volatile private var cachedSlashPrompts: List<SlashPrompt> = SlashPrompt.BUILTINS
    @Volatile private var slashPromptsLoadedAt: Long = 0L

    internal fun stateSignals(): Flow<Unit> = merge(
        _messages.map { Unit },
        _isStreaming.map { Unit },
        _inputBuffer.map { Unit },
        _cursorPosition.map { Unit },
        _scrollOffset.map { Unit },
        _selectedMessageIndex.map { Unit },
        _expandedToolRows.map { Unit },
        _approvalChoice.map { Unit },
        _trustRules.map { Unit },
        _pastedContent.map { Unit },
        _pendingQuestionId.map { Unit },
        _longTaskLine.map { Unit },
        _pendingQuestionOptions.map { Unit },
        _pendingApprovals.map { Unit },
        _pendingToolApproval.map { Unit },
        _agentFilter.map { Unit },
        _agents.map { Unit },
        _panelFocused.map { Unit },
        _autocompleteVisible.map { Unit },
        _autocompleteCandidates.map { Unit },
        _autocompleteSelectedIndex.map { Unit },
    )

    // --- Current operation job ---
    internal var currentJob: kotlinx.coroutines.Job? = null

    // --- Internal callbacks for state that lives in TuiViewModel ---
    // These must be wired by TuiViewModel after construction.
    internal var projectPath: Path = Path.of(".")
    internal var onUpdateTotalTokens: (Long) -> Unit = {}
    internal var onUpdateTotalCost: (Double) -> Unit = {}
    // Absolute (not additive): the task's cumulative cache-read tokens at turn end.
    internal var onUpdateCachedTokens: (Int) -> Unit = {}
    internal var onUpdateDebugInfo: (Int) -> Unit = {} // messageCount
    internal var onUpdateExecutionStatus: (String) -> Unit = {}
    internal var onLoadMessagesFromDb: (CoreApiRouter, String) -> Unit = { _, _ -> }
    internal var onLoadSubtasksFromDb: (CoreApiRouter, String) -> Unit = { _, _ -> }
    internal var onRefreshApiLogs: (CoreApiRouter) -> Unit = {}
    internal var onCreateNewTaskInDb: (CoreApiRouter) -> String = { "" }
    internal var onSetTaskId: (String) -> Unit = {}

    // --- Time formatter for export ---
    private val apiLogTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

    // --- Input buffer methods ---

    fun updateInputBuffer(input: String) {
        _inputBuffer.value = input
        _cursorPosition.value = input.length
    }

    fun moveCursorLeft() {
        _cursorPosition.value = (_cursorPosition.value - 1).coerceAtLeast(0)
    }

    fun moveCursorRight() {
        _cursorPosition.value = (_cursorPosition.value + 1).coerceAtMost(_inputBuffer.value.length)
    }

    fun insertAtCursor(char: Char) {
        val buf = _inputBuffer.value
        val pos = _cursorPosition.value.coerceIn(0, buf.length)
        _inputBuffer.value = buf.substring(0, pos) + char + buf.substring(pos)
        _cursorPosition.value = pos + 1

        // Detect paste: many chars in quick succession
        val now = System.currentTimeMillis()
        if (now - lastInsertTime < PASTE_THRESHOLD_MS) {
            rapidInsertCount++
        } else {
            rapidInsertCount = 1
        }
        lastInsertTime = now
    }

    /**
     * Insert a string at cursor (used for paste operations).
     * For large pastes (>100 chars), stores as pastedContent for marker display.
     */
    fun insertStringAtCursor(text: String) {
        if (text.isEmpty()) return
        val buf = _inputBuffer.value
        val pos = _cursorPosition.value.coerceIn(0, buf.length)
        _inputBuffer.value = buf.substring(0, pos) + text + buf.substring(pos)
        _cursorPosition.value = pos + text.length

        // Large paste marker
        if (text.length > 200) {
            _pastedContent.value = text
        }
    }

    /** Clear paste marker (called before sending message) */
    fun clearPasteMarker() {
        _pastedContent.value = null
    }

    fun deleteAtCursor() {
        val buf = _inputBuffer.value
        val pos = _cursorPosition.value.coerceIn(0, buf.length)
        if (pos > 0) {
            _inputBuffer.value = buf.substring(0, pos - 1) + buf.substring(pos)
            _cursorPosition.value = pos - 1
        }
    }

    // --- Chat scroll ---

    fun chatScrollUp() {
        _scrollOffset.value = (_scrollOffset.value + 3).coerceAtLeast(0)
    }

    fun chatScrollDown() {
        _scrollOffset.value = (_scrollOffset.value - 3).coerceAtLeast(0)
    }

    fun chatScrollReset() {
        _scrollOffset.value = 0
    }

    // --- System message ---

    fun addSystemMessage(content: String) {
        _messages.update { it + TuiChatMessage(
            id = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            role = "system",
            content = content
        )}
    }

    // --- Message selection (moves over messages and tool rows, as the transcript shows them) ---

    /** Messages and tool rows in the order the transcript shows them under the current agent filter. */
    fun transcriptUnits(): List<TranscriptUnit> =
        TranscriptBuilder.units(TranscriptBuilder.build(TranscriptBuilder.visibleMessages(_messages.value, _agentFilter.value)))

    fun messageSelectionUp() {
        val count = transcriptUnits().size
        if (count == 0) return
        val current = _selectedMessageIndex.value
        _selectedMessageIndex.value = if (current <= 0 || current > count - 1) count - 1 else current - 1
    }

    fun messageSelectionDown() {
        val count = transcriptUnits().size
        if (count == 0) return
        val current = _selectedMessageIndex.value
        _selectedMessageIndex.value = if (current < 0 || current >= count - 1) 0 else current + 1
    }

    fun clearMessageSelection() {
        _selectedMessageIndex.value = -1
    }

    fun selectedUnit(): TranscriptUnit? = transcriptUnits().getOrNull(_selectedMessageIndex.value)

    fun toggleToolRow(key: String) {
        _expandedToolRows.update { if (key in it) it - key else it + key }
    }

    /** Expands every row of the last tool group, or folds them when one is already expanded. */
    fun toggleLastToolGroup() {
        val items = TranscriptBuilder.build(TranscriptBuilder.visibleMessages(_messages.value, _agentFilter.value))
        _expandedToolRows.update { TranscriptBuilder.toggleLastToolGroup(items, it) }
    }

    // --- Answer question ---

    fun answerQuestion(answer: String) {
        val questionId = _pendingQuestionId.value ?: return
        val r = getRouter() ?: return
        scope.launch {
            try {
                r.userInteraction.provideResponse(questionId, answer)
                _pendingQuestionId.value = null
                _pendingQuestionOptions.value = emptyList()
                // Add user answer to chat for display
                _messages.update { it + TuiChatMessage(
                    id = UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    role = "user",
                    content = answer
                )}
            } catch (e: Exception) {
                logger.error(e) { "Failed to answer question" }
                addSystemMessage("Error answering question: ${e.message}")
            }
        }
    }

    // --- Slash prompts (prompt templates) ---

    fun getSlashPrompts(): List<SlashPrompt> {
        val router = getRouter() ?: return SlashPrompt.BUILTINS
        val now = System.currentTimeMillis()
        if (now - slashPromptsLoadedAt > 5_000L) {
            // Skills follow the templates and never take the name of a template or a command.
            cachedSlashPrompts = PromptInputProcessor.withSkills(
                prompts = PromptInputProcessor.loadSlashPrompts(router.promptsRouter),
                skills = runCatching { router.skillRegistry.list() }.getOrDefault(emptyList()),
                reservedNames = pl.jclab.refio.cli.tui.input.SlashActions.RESERVED_NAMES,
            )
            slashPromptsLoadedAt = now
            pl.jclab.refio.cli.tui.components.CommandPopup.updateTemplates(cachedSlashPrompts)
        }
        return cachedSlashPrompts
    }

    /**
     * Expand slash prompts inline and substitute all 10 standard template variables
     * using the shared [PromptInputProcessor] in `:core`.
     */
    fun processSlashPrompts(text: String): String {
        val expanded = PromptInputProcessor.expandSlashPrompts(text, getSlashPrompts())
        return PromptInputProcessor.applyTemplateVariables(
            expanded,
            PromptTemplateContext(
                modelRaw = model.value ?: "auto",
                mode = mode.value,
                executionMode = executionMode.value,
                projectName = projectPath.fileName?.toString() ?: "project",
                sessionId = getTaskId() ?: "no_session",
            ),
        )
    }

    // --- Approve / Reject ---

    fun approve(approvalId: String) {
        val sid = getTaskId() ?: ""
        scope.launch {
            agentEventBus.emit(
                AgentEvent.ApprovalDecision(
                    id = UUID.randomUUID().toString(),
                    sessionId = sid,
                    sourceAgentId = "user",
                    timestamp = System.currentTimeMillis(),
                    correlationId = approvalId,
                    approvalId = approvalId,
                    approved = true,
                    reason = null
                )
            )
        }
    }

    fun reject(approvalId: String) {
        val sid = getTaskId() ?: ""
        scope.launch {
            agentEventBus.emit(
                AgentEvent.ApprovalDecision(
                    id = UUID.randomUUID().toString(),
                    sessionId = sid,
                    sourceAgentId = "user",
                    timestamp = System.currentTimeMillis(),
                    correlationId = approvalId,
                    approvalId = approvalId,
                    approved = false,
                    reason = "Rejected by user"
                )
            )
        }
    }

    // --- Agent trust (auto-approve) ---

    fun trustAgent(agentId: String) {
        trustedAgents.add(agentId)
        val agentName = _agents.value.find { it.id == agentId }?.name ?: agentId
        addSystemMessage("Trusted agent: $agentName (future approvals auto-approved)")
    }

    fun isAgentTrusted(agentId: String): Boolean = agentId in trustedAgents

    // --- Agent filter ---

    fun cycleAgentFilter() {
        val agents = _agents.value
        if (agents.isEmpty()) {
            _agentFilter.value = null
            return
        }
        val currentFilter = _agentFilter.value
        val agentNames = agents.map { it.name }
        val currentIdx = if (currentFilter == null) -1 else agentNames.indexOf(currentFilter)
        _agentFilter.value = if (currentIdx >= agentNames.size - 1) null
            else agentNames.getOrNull(currentIdx + 1)
        val label = _agentFilter.value ?: "All"
        addSystemMessage("Agent filter: $label")
    }

    // --- Panel focus toggle ---

    fun togglePanelFocus() {
        if (true) { // activeTab check deferred to caller
            _panelFocused.update { !it }
        }
    }

    // --- Copy to clipboard ---

    private fun copyToClipboard(text: String) {
        try {
            val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
            addSystemMessage("Copied to clipboard.")
        } catch (_: Exception) {
            try {
                val encoded = java.util.Base64.getEncoder().encodeToString(text.toByteArray())
                print("\u001b]52;c;$encoded\u0007")
                addSystemMessage("Copied to clipboard (OSC 52).")
            } catch (e: Exception) {
                addSystemMessage("Clipboard not available: ${e.message}")
            }
        }
    }

    fun copyLastMessageToClipboard() {
        val units = transcriptUnits()
        val idx = _selectedMessageIndex.value
        val text = when (val unit = units.getOrNull(idx)) {
            is TranscriptUnit.Message -> unit.message.content
            is TranscriptUnit.Tool -> unit.row.result
            null -> {
                val msgs = _messages.value
                (msgs.lastOrNull { it.role == "assistant" } ?: msgs.lastOrNull())?.content
            }
        } ?: return
        copyToClipboard(text)
        if (idx in units.indices) {
            addSystemMessage("Copied item ${idx + 1}/${units.size} to clipboard.")
        }
    }

    fun copyAllConversation() {
        val messages = _messages.value
        if (messages.isEmpty()) {
            addSystemMessage("No messages to copy")
            return
        }
        val text = messages.joinToString("\n\n") { msg ->
            "[${msg.role.uppercase()}] ${msg.content}"
        }
        copyToClipboard(text)
        addSystemMessage("Copied ${messages.size} messages to clipboard")
    }

    // --- Show current prompt ---

    fun showCurrentPrompt() {
        scope.launch {
            val r = getRouter() ?: return@launch
            try {
                val prompts = r.promptsRouter.getSystemPrompts()
                val text = buildString {
                    appendLine("=== System Prompts (${prompts.count} total) ===")
                    for (p in prompts.prompts.take(5)) {
                        appendLine()
                        appendLine("--- ${p.type} ${if (p.isEnabled) "✓" else "✗"} ---")
                        val content = p.content
                        appendLine(content.take(500))
                        if (content.length > 500) appendLine("... (${content.length} chars)")
                    }
                }
                addSystemMessage(text)
            } catch (e: Exception) {
                addSystemMessage("Cannot load prompts: ${e.message}")
            }
        }
    }

    // --- Resend, edit ---

    private suspend fun truncatePersistedHistoryFrom(messageId: String) {
        val tid = getTaskId() ?: return
        val coreSession = getCoreSession()
        if (coreSession != null) {
            runCatching { coreSession.rewindHistory(tid, messageId) }
                .onFailure { logger.warn(it) { "Failed to rewind history via CoreSessionService for task=$tid" } }
            return
        }
        val r = getRouter() ?: return
        runCatching {
            r.snapshotRouter.deleteTurnDataFrom(tid, messageId)
            val truncated = r.chatRouter.truncateHistoryFromMessage(tid, messageId)
            truncated.fromCreatedAt?.let { from -> r.apiLogsRouter.deleteApiLogsFrom(tid, from) }
        }.onFailure { logger.warn(it) { "Failed to rewind history in DB for task=$tid" } }
    }

    fun resendLastMessage() {
        val lastUserMsg = _messages.value.lastOrNull { it.role == "user" }
        if (lastUserMsg != null) {
            sendMessage(lastUserMsg.content)
        }
    }

    fun editMessage(messageIndex: Int?) {
        val messages = _messages.value
        if (messages.isEmpty()) {
            addSystemMessage("No messages to edit.")
            return
        }
        // Find the target user message
        val idx = if (messageIndex != null) {
            (messageIndex - 1).coerceIn(0, messages.lastIndex) // 1-based to 0-based
        } else {
            // Find last user message
            messages.indexOfLast { it.role == "user" }
        }
        if (idx < 0) {
            addSystemMessage("No user message found to edit.")
            return
        }
        val targetMsg = messages[idx]
        if (targetMsg.role != "user") {
            addSystemMessage("Can only edit user messages. Message $messageIndex is a ${targetMsg.role} message.")
            return
        }
        // Truncate conversation in memory + SQLite to before this message and pre-fill input
        _messages.value = messages.take(idx)
        _inputBuffer.value = targetMsg.content
        _cursorPosition.value = targetMsg.content.length
        scope.launch {
            truncatePersistedHistoryFrom(targetMsg.id)
            val r = getRouter()
            val tid = getTaskId()
            if (r != null && tid != null) {
                onLoadSubtasksFromDb(r, tid)
            }
        }
        addSystemMessage("Editing message ${idx + 1}. Modify and press Enter to resend.")
    }

    // --- Continue / Summarize ---

    fun continueConversation() {
        val r = getRouter()
        val tid = getTaskId()
        val resumable = !_isStreaming.value && r != null && tid != null && mode.value == CoreTaskMode.AGENT.name &&
            runCatching { r.longTaskRouter.canResume(tid) }.getOrDefault(false)
        if (resumable) {
            addSystemMessage("⟳ Resuming the long task with its next round")
            launchTurn("", resume = true)
            return
        }
        sendMessage("Continue from where you left off")
    }

    fun summarizeConversation() {
        if (_messages.value.isEmpty()) return
        addSystemMessage("Summarizing conversation...")
        // Trigger summarization via chat router if available
        scope.launch {
            try {
                val r = getRouter() ?: return@launch
                val tid = getTaskId() ?: return@launch
                r.chatRouter.summarizeConversation(tid)
                addSystemMessage("Conversation summarized.")
            } catch (e: Exception) {
                logger.warn(e) { "Failed to summarize conversation" }
                addSystemMessage("Failed to summarize: ${e.message}")
            }
        }
    }

    // --- Shell command typed as !command ---

    /**
     * Runs `!command` in the project directory without the model. Its output shows in the chat and
     * stays in the conversation for the next turn. `!name` of a subagent points to `@name`.
     */
    /** Whether the hint after a plain `!command` was shown in this run. */
    private var shellHintShown = false

    /** `!command`: run it and keep the output in the conversation; [askModel] (`!!command`) then asks the model about it. */
    fun runShellCommand(command: String, askModel: Boolean = false) {
        val r = getRouter() ?: run { addSystemMessage("Core not initialized"); return }
        _inputBuffer.value = ""
        _cursorPosition.value = 0
        r.subagentRouter?.legacyBangSubagentName("!$command")?.let { name ->
            addSystemMessage("Subagents are now called with @$name. ! runs a shell command.")
            return
        }
        if (_isStreaming.value) {
            addSystemMessage("A turn is running. Run the shell command when it ends.")
            return
        }
        currentJob = scope.launch {
            _isStreaming.value = true
            onUpdateExecutionStatus("$ $command")
            var ran = false
            try {
                val tid = getTaskId() ?: onCreateNewTaskInDb(r).also { onSetTaskId(it) }
                val result = r.userShellCommand.run(tid, command)
                ran = result.ran
                if (result.ran) {
                    onLoadMessagesFromDb(r, tid)
                    if (!askModel && !shellHintShown) {
                        shellHintShown = true
                        addSystemMessage(pl.jclab.refio.core.session.UserShellCommand.NEXT_MESSAGE_HINT)
                    }
                } else {
                    addSystemMessage("$ $command\n${result.output}")
                }
            } catch (e: Exception) {
                logger.warn(e) { "Shell command failed: $command" }
                addSystemMessage("Shell command failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _isStreaming.value = false
                onUpdateExecutionStatus("Idle")
            }
            if (askModel && ran) sendMessage(pl.jclab.refio.core.session.UserShellCommand.followUpPrompt(command))
        }
    }

    // --- Export conversation ---

    fun exportConversation(path: String): Boolean {
        val messages = _messages.value
        if (messages.isEmpty()) return false

        return try {
            val sb = StringBuilder()
            sb.appendLine("# Refio Conversation Export")
            sb.appendLine("# Mode: ${mode.value}, Model: ${model.value ?: "default"}")
            sb.appendLine("# Messages: ${messages.size}")
            sb.appendLine()

            for (msg in messages) {
                val role = msg.agentName ?: msg.role.replaceFirstChar { it.uppercase() }
                val time = apiLogTimeFormatter.format(Instant.ofEpochMilli(msg.timestamp))
                sb.appendLine("## [$role] $time")
                sb.appendLine()
                sb.appendLine(msg.content)
                sb.appendLine()
            }

            java.io.File(path).writeText(sb.toString())
            true
        } catch (e: Exception) {
            logger.warn(e) { "Failed to export conversation to: $path" }
            false
        }
    }

    // --- Cancel current operation ---

    fun cancelCurrentOperation() {
        // Set global cancellation flag FIRST -- checked by LLM adapters, executors, tools
        GlobalMetrics.requestCancellation()
        currentJob?.cancel()
        currentJob = null
        _isStreaming.value = false
        _longTaskLine.value = null
        onUpdateExecutionStatus("Cancelled")
        workflowListener.reset()
        addSystemMessage("Operation cancelled.")
        scope.launch {
            delay(2000)
            // Only reset if still "Cancelled" (no new operation started)
            onUpdateExecutionStatus("Idle") // TuiViewModel checks current value
        }
    }

    // --- Validate context references ---

    /**
     * Validate @file: and @folder: references in user input.
     * Returns warning message if invalid, null if OK. Pasted code (code blocks, inline code) is skipped:
     * an annotation such as `@file:JvmName("X")` there is not a reference.
     */
    private fun validateContextReferences(text: String): String? {
        val input = ContextMentions.outsideCode(text)
        val allRefRegex = Regex("""(?<!\w)@\w+[:\S]*""")
        val allRefs = allRefRegex.findAll(input).toList()

        // P12: Context ref count limit
        if (allRefs.size > 50) {
            return "Too many context references (${allRefs.size}/50). Remove some to continue."
        }

        val fileRefRegex = Regex("""@(file|folder|image):(\S+)""")
        val root = projectPath.toAbsolutePath().toString()
        for (match in fileRefRegex.findAll(input)) {
            val fullRef = match.value
            val result = TuiContextValidator.validate(fullRef, root)
            if (!result.isValid) return result.warning
            if (result.warning != null) {
                addSystemMessage("\u26A0 ${result.warning}")
            }
        }
        return null
    }

    // --- Send message (main method) ---

    fun sendMessage(input: String) {
        if (input.isBlank()) return

        if (_isStreaming.value) {
            // Agent is running — queue message for next iteration
            val router = getRouter()
            val taskId = getTaskId()
            if (router != null && taskId != null) {
                router.pendingUserMessageQueue.enqueue(taskId, input)
                _inputBuffer.value = ""
                _cursorPosition.value = 0
                addSystemMessage("Message queued for next iteration")
            }
            return
        }

        _scrollOffset.value = 0 // auto-scroll to bottom on new message

        // If orchestrator is waiting for a question response, route as answer
        if (_pendingQuestionId.value != null) {
            _inputBuffer.value = ""
            _cursorPosition.value = 0
            answerQuestion(input)
            return
        }

        // Expand slash prompts inline and substitute template variables
        val processedInput = processSlashPrompts(input)

        // Validate context references before sending
        val contextWarning = validateContextReferences(processedInput)
        if (contextWarning != null) {
            addSystemMessage("\u26A0 $contextWarning")
            return
        }

        val extractedRefs = PromptInputProcessor.extractInlineContextRefs(processedInput)

        val userMsg = TuiChatMessage(
            id = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            role = "user",
            content = processedInput
        )
        _messages.update { it + userMsg }
        _inputBuffer.value = ""
        _cursorPosition.value = 0
        launchTurn(processedInput, resume = false, contextRefs = extractedRefs)
    }

    /**
     * Runs the turn for [processedInput], or continues a stopped long task with its next round when
     * [resume] is set. A task with `/until` or `/long on` runs in rounds, and each round's messages
     * show up as soon as the round ends.
     */
    private fun launchTurn(
        processedInput: String,
        resume: Boolean,
        contextRefs: List<ContextReference> = emptyList(),
    ) {
        currentJob = scope.launch {
            val r = getRouter() ?: run {
                addSystemMessage("Core not initialized")
                return@launch
            }

            try {
                workflowListener.reset()
                GlobalMetrics.resetCancellation()
                _isStreaming.value = true

                // Ensure we have a valid DB-persisted task
                val tid = getTaskId() ?: onCreateNewTaskInDb(r).also { onSetTaskId(it) }
                GlobalMetrics.resetCancellation(tid)
                var loopSummary: String? = null

                val taskMode = try {
                    CoreTaskMode.valueOf(mode.value)
                } catch (_: Exception) {
                    CoreTaskMode.CHAT
                }

                val execMode = try {
                    CoreExecutionMode.valueOf(executionMode.value)
                } catch (_: Exception) {
                    CoreExecutionMode.AUTO
                }

                // Split "provider/model" string into separate provider and model
                // e.g. "ollama/qwen2.5-coder:7b" -> provider="ollama", model="qwen2.5-coder:7b"
                val (selectedProvider, selectedModel) = splitProviderModel(model.value)

                // Route through proper router API based on mode
                when (taskMode) {
                    CoreTaskMode.CHAT -> {
                        onUpdateExecutionStatus("Chatting...")
                        val chatRequest = ChatRequest(
                            taskId = tid,
                            mode = taskMode,
                            input = processedInput,
                            contextRefs = contextRefs,
                            params = LLMParams(
                                model = selectedModel,
                                provider = selectedProvider
                            )
                        )
                        val response = r.chatRouter.chat(chatRequest, stream = true) { chunk ->
                            workflowListener.onStreamChunk(chunk.delta)
                        }
                        // Finalize stream with the full response
                        workflowListener.onStreamComplete(response.output)
                        response.notice?.let { addSystemMessage(it) }
                        // Update metrics
                        response.costs.let { costs ->
                            onUpdateTotalTokens((costs.tokensIn + costs.tokensOut).toLong())
                            onUpdateTotalCost(costs.usdEst)
                            onUpdateCachedTokens(costs.cachedTokens)
                        }
                    }

                    CoreTaskMode.PLAN, CoreTaskMode.AGENT -> {
                        onUpdateExecutionStatus(if (taskMode == CoreTaskMode.PLAN) "Planning..." else "Agent executing...")

                        val turnListener = TuiToolCallListener(
                            scope = scope,
                            messagesState = _messages,
                            onToolStarted = { toolName -> workflowListener.onToolStarted(toolName) },
                            onReloadSubtasks = {
                                try { onLoadSubtasksFromDb(r, tid) } catch (_: Exception) {}
                            },
                            toolDurations = toolDurations,
                            showHookNotice = { notice -> onUpdateExecutionStatus("⚑ hook: $notice") },
                            showNotice = { notice -> addSystemMessage(notice) },
                        )

                        val baseRequest = TurnRequest(
                            taskId = tid,
                            userInput = processedInput,
                            mode = taskMode,
                            executionMode = execMode,
                            model = selectedModel,
                            provider = selectedProvider,
                            userContextRefs = contextRefs,
                        )
                        // `@name prompt` runs that subagent on its own prompt, tools and model.
                        val turnRequest = (if (resume) null else r.subagentRouter?.toSubagentTurnRequest(baseRequest)) ?: baseRequest
                        val rounds = RoundListener(r, tid)
                        val streamCallback: (pl.jclab.refio.core.api.StreamChunk) -> Unit = { chunk -> workflowListener.onStreamChunk(chunk.delta) }
                        // A single turn, or rounds until the task's /until or /goal condition holds.
                        val result: TurnResult? = if (resume) {
                            r.longTaskRouter.resume(turnRequest, streamCallback, turnListener, rounds)
                        } else {
                            r.longTaskRouter.runTurnOrLoop(turnRequest, streamCallback, turnListener, rounds)
                        }
                        if (result != null) {
                            // Finalize stream
                            workflowListener.onStreamComplete(result.response)
                            // Update metrics
                            onUpdateTotalTokens((result.tokensIn + result.tokensOut).toLong())
                            onUpdateTotalCost(result.cost)
                            onUpdateCachedTokens(result.cachedTokens)
                        } else {
                            addSystemMessage("There is no stopped long task to resume.")
                        }
                        // Reload subtasks from DB -- plan/agent may have created new ones
                        onLoadSubtasksFromDb(r, tid)
                        loopSummary = rounds.summary()
                    }
                }

                _isStreaming.value = false
                onUpdateExecutionStatus("Idle")

                // Reload messages from DB (authoritative source)
                onLoadMessagesFromDb(r, tid)
                _longTaskLine.value = null
                loopSummary?.let { addSystemMessage(it) }

                onUpdateDebugInfo(_messages.value.size)

                // Auto-name session via shared CoreSessionService if still using default name
                if (processedInput.isNotBlank()) {
                    val coreSession = getCoreSession()
                    if (coreSession != null) {
                        coreSession.scheduleAutoNameIfDefault(tid, processedInput)
                    } else {
                        autoNameSessionIfNeeded(r, tid, processedInput)
                    }
                }

                // Refresh API logs from database
                onRefreshApiLogs(r)
            } catch (e: CancellationException) {
                // Ctrl+C: cancelCurrentOperation already told the user. Not an error; the task
                // (and a long task's loop, saved by the runner) ends as cancelled.
                _longTaskLine.value = null
                runCatching { getTaskId()?.let { r.taskRepository.update(it, status = pl.jclab.refio.core.db.TaskStatus.CANCELED) } }
                throw e
            } catch (e: pl.jclab.refio.core.errors.RefioError.MalformedResponse) {
                logger.error(e) {
                    "Malformed response from provider=${e.provider}/${e.model}: reason=${e.reason}, " +
                            "bodyPreview=${e.bodyPreview.take(500)}"
                }
                _isStreaming.value = false
                onUpdateExecutionStatus("Error")
                _messages.update { messages ->
                    messages + TuiChatMessage(
                        id = UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        role = "system",
                        content = "Provider ${e.provider} returned an invalid response — check CLI logs for details.",
                        messageType = TuiMessageType.AGENT_FAILED
                    )
                }
            } catch (e: Throwable) {
                // Throwable, not Exception: an Error (e.g. the program's files replaced under the running process)
                // would otherwise end the turn silently and leave the prompt busy for good.
                logger.error(e) { "Workflow error" }
                _isStreaming.value = false
                _longTaskLine.value = null
                onUpdateExecutionStatus("Error")
                _messages.update { messages ->
                    messages + TuiChatMessage(
                        id = UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        role = "system",
                        content = if (e is Exception) "Error: ${e.message}"
                            else "Error: ${e::class.simpleName}: ${e.message}. Restart Refio; details in ~/.refio/refio-cli.log",
                        messageType = TuiMessageType.AGENT_FAILED
                    )
                }
            }
        }
    }

    /** Shows a long task's round under the prompt and the round's messages as soon as it ends. */
    private inner class RoundListener(private val r: CoreApiRouter, private val tid: String) : LongTaskListener {
        @Volatile
        private var looped = false

        override fun onRoundStarted(round: Int, state: LongTaskState) {
            looped = true
            _longTaskLine.value = LongTaskStatusLine.of(state, round)
            onUpdateExecutionStatus("Round $round of ${state.spec.maxRounds}...")
        }

        override fun onRoundFinished(record: RoundRecord, state: LongTaskState) {
            _longTaskLine.value = LongTaskStatusLine.of(state)
            runCatching { onLoadMessagesFromDb(r, tid) }
            runCatching { onLoadSubtasksFromDb(r, tid) }
            // The next round streams into a fresh bubble; the loop itself is still running.
            workflowListener.reset()
            _isStreaming.value = true
        }

        override fun onAttemptsProgress(line: String) {
            _longTaskLine.value = line
            onUpdateExecutionStatus(line.replaceFirstChar { it.uppercase() })
        }

        /** One line on how the loop ended, or null when the message ran as a single turn. */
        fun summary(): String? {
            if (!looped) {
                return null
            }
            val state = runCatching { r.longTaskRouter.state(tid) }.getOrNull() ?: return null
            return "⟳ Long task ${state.status.name.lowercase()} after ${state.roundsDone} rounds" + (state.stopReason?.let { ": $it" } ?: "")
        }
    }

    /**
     * Split a combined "provider/model" string into (provider, model).
     * e.g. "ollama/qwen2.5-coder:7b" -> ("ollama", "qwen2.5-coder:7b")
     * If no "/" is present, infers provider via LLMClient.
     */
    private fun splitProviderModel(combined: String?): Pair<String?, String?> {
        if (combined.isNullOrBlank()) return Pair(null, null)
        val slashIdx = combined.indexOf('/')
        return if (slashIdx > 0) {
            val provider = combined.substring(0, slashIdx)
            val model = combined.substring(slashIdx + 1)
            Pair(provider, model)
        } else {
            // No provider prefix -- try to infer
            Pair(null, combined)
        }
    }

    // --- Auto-naming ---

    private fun autoNameSessionIfNeeded(router: CoreApiRouter, taskId: String, userInput: String) {
        scope.launch {
            try {
                val task = router.taskRouter.getTask(taskId) ?: return@launch
                if (task.name != "New Session") return@launch

                val rawTitle = router.chatRouter.generateSessionTitle(taskId, userInput)
                val name = rawTitle.trim()
                    .trim('"', '\'', '\u201C', '\u201D')
                    .replace(Regex("[\\r\\n]+"), " ")
                    .replace(Regex("\\s+"), " ")
                    .replace(Regex("[.!?:;]+$"), "")
                    .take(60)
                    .ifBlank { userInput.trim().replace(Regex("\\s+"), " ").take(50) }
                    .ifBlank { "Chat" }
                router.taskRouter.updateTask(taskId, pl.jclab.refio.core.api.UpdateTaskRequest(name = name))
                logger.info { "Auto-named session: '$name'" }
            } catch (e: Exception) {
                logger.warn(e) { "Auto-naming failed, using fallback" }
                try {
                    val fallback = userInput.trim().replace(Regex("\\s+"), " ").take(50).ifBlank { "Chat" }
                    router.taskRouter.updateTask(taskId, pl.jclab.refio.core.api.UpdateTaskRequest(name = fallback))
                } catch (_: Exception) { }
            }
        }
    }

    // --- Autocomplete (@context and @subagent, /command) ---

    // CLI-supported context prefixes only (IDE-only providers like @selection/@current/@open_files/@recent/@problems/@terminal are excluded)
    private val allContextPrefixes = listOf(
        "@file:", "@folder:", "@image:", "@diff", "@commit:",
        "@grep:", "@codebase:", "@docs:", "@url:"
    )

    /** Which trigger char started the autocomplete: '@' or '/' */
    private var autocompleteTrigger: Char = '@'

    /** Cache for subagent names (refreshed on trigger) */
    private var cachedSubagentNames: List<String> = emptyList()
    private var subagentCacheTime: Long = 0

    /** Slash commands for autocomplete; read again each time so a new skill or prompt shows up. */
    private val builtinCommandNames: List<String> get() {
        return try {
            // Actions first (unless a template takes the name), then task controls, then the prompt templates and skills.
            val templates = getSlashPrompts().map { it.name }
            val actions = pl.jclab.refio.cli.tui.input.SlashActions.ALL.map { it.name }.filter { name -> templates.none { it.equals(name, ignoreCase = true) } }
            val commands = pl.jclab.refio.cli.tui.input.SlashActions.COMMANDS.map { it.name }.filter { name -> templates.none { it.equals(name, ignoreCase = true) } }
            actions.map { "/$it" } + commands.map { "/$it" } +
                listOf("/goal", "/until", "/long", "/attempts", "/memory", "/undo", "/rewind") + templates.map { "/$it" }
        } catch (_: Exception) {
            listOf("/explain", "/fix", "/test", "/refactor", "/optimize", "/simplify",
                "/document", "/security-review", "/translate", "/implement")
        }
    }

    /** `@`: context references, the agents of a multi-agent session, then the subagents (`@name prompt`). */
    private fun atCandidates(): List<String> {
        refreshSubagentCache()
        val agentNames = _agents.value.map { "@${it.name}" }
        return allContextPrefixes + agentNames + cachedSubagentNames.filter { it !in agentNames }
    }

    fun triggerAutocomplete() {
        autocompleteTrigger = '@'
        _autocompleteCandidates.value = atCandidates()
        _autocompleteSelectedIndex.value = 0
        _autocompleteVisible.value = true
    }

    fun triggerCommandAutocomplete() {
        autocompleteTrigger = '/'
        _autocompleteCandidates.value = builtinCommandNames
        _autocompleteSelectedIndex.value = 0
        _autocompleteVisible.value = true
    }

    private fun refreshSubagentCache() {
        val now = System.currentTimeMillis()
        if (now - subagentCacheTime < 5000 && cachedSubagentNames.isNotEmpty()) return
        try {
            val r = getRouter() ?: return
            val subagents = r.subagentRouter?.listSubagents() ?: emptyList()
            cachedSubagentNames = subagents.map { "@${it.name}" }
            subagentCacheTime = now
        } catch (e: Exception) {
            logger.debug(e) { "Failed to list subagents" }
        }
    }

    /**
     * Provide file/folder listing for @file: or @folder: autocomplete.
     */
    private fun listFilesForAutocomplete(
        prefix: String,
        isFolder: Boolean,
        tag: String = if (isFolder) "@folder:" else "@file:",
    ): List<String> {
        return try {
            val root = projectPath.toFile()
            val partial = prefix.substringAfter(tag)
            val searchDir = if (partial.contains('/') || partial.contains('\\')) {
                val parentPath = partial.substringBeforeLast('/')
                java.io.File(root, parentPath)
            } else {
                root
            }
            if (!searchDir.isDirectory) return emptyList()

            val parentPrefix = if (partial.contains('/')) partial.substringBeforeLast('/') + "/" else ""
            val nameFilter = if (partial.contains('/')) partial.substringAfterLast('/') else partial

            searchDir.listFiles()
                ?.filter { file ->
                    if (isFolder) file.isDirectory else true
                }
                ?.filter { it.name.startsWith(nameFilter, ignoreCase = true) }
                ?.filter { !it.name.startsWith(".") } // hide hidden files
                ?.sortedWith(compareBy<java.io.File> { !it.isDirectory }.thenBy { it.name })
                ?.take(15)
                ?.map { file ->
                    val suffix = if (file.isDirectory) "/" else ""
                    "$tag$parentPrefix${file.name}$suffix"
                } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun updateAutocompleteFilter() {
        val input = _inputBuffer.value
        when (autocompleteTrigger) {
            '@' -> {
                val atIdx = input.lastIndexOf('@')
                if (atIdx < 0) { autocompleteDismiss(); return }
                val filter = input.substring(atIdx).lowercase()

                // If user is typing @file:path or @folder:path, show file listing
                if (filter.startsWith("@file:") && filter.length > 6) {
                    val files = listFilesForAutocomplete(filter, isFolder = false)
                    if (files.isNotEmpty()) {
                        _autocompleteCandidates.value = files
                        _autocompleteSelectedIndex.value = 0
                        return
                    }
                }
                if (filter.startsWith("@image:") && filter.length > 7) {
                    val images = listFilesForAutocomplete(filter, isFolder = false, tag = "@image:")
                        .filter { it.endsWith("/") || pl.jclab.refio.core.services.context.ConversationImages.mediaTypeOf(it) != null }
                    if (images.isNotEmpty()) {
                        _autocompleteCandidates.value = images
                        _autocompleteSelectedIndex.value = 0
                        return
                    }
                }
                if (filter.startsWith("@folder:") && filter.length > 8) {
                    val folders = listFilesForAutocomplete(filter, isFolder = true)
                    if (folders.isNotEmpty()) {
                        _autocompleteCandidates.value = folders
                        _autocompleteSelectedIndex.value = 0
                        return
                    }
                }

                val filtered = atCandidates().filter { it.lowercase().startsWith(filter) }
                if (filtered.isEmpty()) { autocompleteDismiss() }
                else {
                    _autocompleteCandidates.value = filtered
                    _autocompleteSelectedIndex.value = _autocompleteSelectedIndex.value.coerceIn(0, filtered.size - 1)
                }
            }
            '/' -> {
                val slashIdx = input.lastIndexOf('/')
                if (slashIdx < 0) { autocompleteDismiss(); return }
                val filter = input.substring(slashIdx).lowercase()
                val filtered = pl.jclab.refio.cli.tui.input.SlashActions.filter(builtinCommandNames, filter)
                if (filtered.isEmpty()) { autocompleteDismiss() }
                else {
                    _autocompleteCandidates.value = filtered
                    _autocompleteSelectedIndex.value = _autocompleteSelectedIndex.value.coerceIn(0, filtered.size - 1)
                }
            }
        }
    }

    fun autocompleteNext() {
        val max = _autocompleteCandidates.value.size
        if (max > 0) _autocompleteSelectedIndex.value = (_autocompleteSelectedIndex.value + 1) % max
    }

    fun autocompletePrev() {
        val max = _autocompleteCandidates.value.size
        if (max > 0) _autocompleteSelectedIndex.value = (_autocompleteSelectedIndex.value - 1 + max) % max
    }

    fun autocompleteAccept() {
        val candidates = _autocompleteCandidates.value
        val idx = _autocompleteSelectedIndex.value
        if (idx in candidates.indices) {
            val selected = candidates[idx]
            val input = _inputBuffer.value
            val triggerIdx = when (autocompleteTrigger) {
                '@' -> input.lastIndexOf('@')
                '/' -> input.lastIndexOf('/')
                else -> -1
            }
            if (triggerIdx >= 0) {
                val updated = input.substring(0, triggerIdx) + selected + " "
                _inputBuffer.value = updated
                _cursorPosition.value = updated.length
            }
        }
        autocompleteDismiss()
    }

    fun autocompleteDismiss() {
        _autocompleteVisible.value = false
        _autocompleteCandidates.value = emptyList()
        _autocompleteSelectedIndex.value = 0
    }
}
