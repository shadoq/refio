package pl.jclab.refio.ui.components.chat

import com.intellij.codeInsight.AutoPopupController
import com.intellij.icons.AllIcons
import com.intellij.codeInsight.lookup.LookupManager
import com.intellij.notification.Notification
import com.intellij.notification.NotificationType
import com.intellij.notification.Notifications
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Caret
import com.intellij.openapi.editor.EditorModificationUtil
import com.intellij.openapi.editor.actionSystem.EditorActionHandler
import com.intellij.openapi.editor.actionSystem.EditorActionManager
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key
import com.intellij.ui.EditorTextField
import com.intellij.ui.components.JBPanel
import com.intellij.util.ui.JBUI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.jclab.refio.api.models.CodeSnippet
import pl.jclab.refio.api.models.ContextReference
import pl.jclab.refio.api.models.ExecutionMode
import pl.jclab.refio.api.models.SlashPrompt
import pl.jclab.refio.api.models.TaskMode
import pl.jclab.refio.core.context.ContextProviderRegistry
import pl.jclab.refio.core.context.ProviderType
import pl.jclab.refio.core.prompts.PromptInputProcessor
import pl.jclab.refio.core.prompts.PromptTemplateContext
import pl.jclab.refio.core.services.longtask.LongTaskCommand
import pl.jclab.refio.core.services.attempts.AttemptsCommand
import pl.jclab.refio.core.services.monitoring.GlobalMetrics
import pl.jclab.refio.core.services.monitoring.OperationInfo
import pl.jclab.refio.services.execution.StepExecutionService
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.services.session.SessionManager
import pl.jclab.refio.ui.completion.RefioCompletionContributor
import pl.jclab.refio.ui.components.autocomplete.ContextValidator
import pl.jclab.refio.ui.components.input.InputPanelContainer
import pl.jclab.refio.ui.components.input.SnippetsContainer
import pl.jclab.refio.ui.theme.LCATheme
import pl.jclab.refio.core.api.CoreApiRouter
import java.awt.*
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.KeyEvent
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.*

/**
 * Prompt input panel - separate component for user input
 * Located between ChatView and StatusBar
 *
 * Layout:
 * Row 0: [TextArea - full width, expandable]
 * Row 1: Mode [DropDown] | Model [DropDown] | ... | [Send Button]
 */
class PromptInputPanel(
    private val project: Project,
    private val chatView: ChatView? = null,
    private val coreApiClient: CoreApiRouter? = null
) : JBPanel<PromptInputPanel>(GridBagLayout()) {

    companion object {
        private val KEY_LISTENERS_INSTALLED = Key.create<Boolean>("refio.promptEditor.listenersInstalled")
        private const val MEMORY_NOTIFICATION_CHARS = 3000

        /** `/` commands of the IDE chat, with what they do; the same names as in the terminal UI. */
        val IDE_COMMANDS: Map<String, String> = linkedMapOf(
            "new" to "Start a new session",
            "clear" to "Start a new session",
            "resume" to "Open the session history",
            "continue" to "Continue the conversation, or a stopped long task",
            "compact" to "Summarize the conversation; later turns start from the summary",
            "summarize" to "Summarize the conversation; later turns start from the summary",
            "mode" to "Switch the mode: /mode chat, /mode plan, /mode agent",
            "plan" to "Switch to Plan mode",
            "model" to "Choose the model",
            "status" to "Model, mode, tokens and cost of this session",
            "cost" to "Model, mode, tokens and cost of this session",
            "config" to "Open the settings",
            "settings" to "Open the settings",
            "mcp" to "Open the settings (MCP servers)",
            "agents" to "List the subagents; call one with @name",
            "skills" to "List the skills; call one with /name",
            "export" to "Export the conversation to a file",
            "undo" to "Undo the last turn that changed files",
            "rewind" to "Pick a turn and rewind files, conversation, or both",
            "help" to "Prefixes and commands",
        )

        /** Commands that would clash with a running turn. */
        private val BLOCKED_WHILE_RUNNING = setOf("continue", "compact", "summarize", "undo", "rewind", "export")
        private val ENTER_HANDLER_INSTALLED = AtomicBoolean(false)
        private val SEND_ON_ENTER_KEY = Key.create<() -> Unit>("refio.promptEditor.sendOnEnter")
        private val IS_AUTOCOMPLETE_VISIBLE_KEY = Key.create<() -> Boolean>("refio.promptEditor.isAutocompleteVisible")
        private val PASTE_HANDLER_INSTALLED = AtomicBoolean(false)
        /** Pastes a clipboard image into the prompt as an image reference; false when the clipboard holds none. */
        private val PASTE_IMAGE_KEY = Key.create<() -> Boolean>("refio.promptEditor.pasteImage")

        // The Enter override is process-wide (EditorActionManager), so it is restored when
        // the last live panel is disposed instead of leaking for the rest of the IDE session.
        private val LIVE_PANEL_COUNT = java.util.concurrent.atomic.AtomicInteger(0)
        @Volatile
        private var originalEnterHandler: EditorActionHandler? = null
        @Volatile
        private var originalPasteHandler: EditorActionHandler? = null
    }

    init {
        LIVE_PANEL_COUNT.incrementAndGet()
    }

    private val cs = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessionManager = SessionManager.getInstance(project)
    private val globalMetrics = GlobalMetrics
    private val stepExecutionService = StepExecutionService.getInstance(project)
    private val logger = dualLogger("PromptInputPanel")

    private val addContextButton: JButton
    private val modeSelector: JComboBox<String>
    private val modelSelector: JComboBox<ModelItem>


    private val inputContainer: InputPanelContainer
    private val promptEditor: EditorTextField
    private val sendButton: JButton
    private val stopButton: JButton
    private var isOperationRunning = false
    private var lastPreferredEditorHeight: Int = -1
    private val editorShortcutsDisposable = Disposer.newDisposable(project, "refio.promptInputPanel.editorShortcuts")

    // Autocomplete debouncing using Swing Timer (lazy initialization to avoid memory leaks)
    private val autocompleteTimer: Timer by lazy {
        Timer(AUTOCOMPLETE_DEBOUNCE_MS) {
            performAutocomplete()
        }.apply {
            isRepeats = false
        }
    }
    private val AUTOCOMPLETE_DEBOUNCE_MS = 150
    private val CONTEXT_LIMIT = 50
    private val continuePromptText = "Continue from where you left off."

    // Cached slash prompts (loaded asynchronously on Dispatchers.IO, read on EDT)
    @Volatile
    private var cachedSlashPrompts: List<SlashPrompt> = SlashPrompt.BUILTINS

    // Context references
    private val pins = mutableMapOf<String, LinkedHashMap<String, String>>()
    private val contextReferences = mutableListOf<ContextReference>()
    private val contextTagsPanel = JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.LEFT))

    // Code snippets (Ctrl+J / Ctrl+Shift+J)
    private var snippetsContainer: SnippetsContainer
    private val inputBorderPanel = GradientBorderPanel().apply {
        layout = BorderLayout()
        isOpaque = false
        border = LCATheme.emptyBorder()
    }

    // Flag to prevent triggering API calls during initialization
    private var isInitializing = true
    private var isUpdatingModeSelectorProgrammatically = false
    private var isUpdatingModelSelectorProgrammatically = false

    init {
        border = LCATheme.paddedBorder(5)

        val gbc = GridBagConstraints()

        promptEditor = createPromptEditor()
        promptEditor.border = LCATheme.emptyBorder()

        promptEditor.document.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                triggerNativeCompletionIfNeeded(event)
                updatePromptEditorHeight()
                onPromptInputChanged()
            }
        }, editorShortcutsDisposable)

        cs.launch {
            try {
                loadSlashPrompts()
            } catch (e: Exception) {
                logger.warn(e) { "Failed to preload slash prompts" }
            }
        }

        // Subagents ("@name") autocomplete is handled by native IntelliJ completion (RefioCompletionContributor)

        // === INPUT CONTAINER: Snippets + Context Tags + Editor ===
        snippetsContainer = SnippetsContainer { id ->
            removeCodeSnippet(id)
        }

        contextTagsPanel.apply {
            border = LCATheme.paddedBorder(5, 0, 0, 0)
            isOpaque = false
            isVisible = false
        }

        inputContainer = InputPanelContainer(
            snippetsContainer = snippetsContainer,
            contextTagsPanel = contextTagsPanel,
            editorComponent = promptEditor,
        ).apply {
            minimumSize = Dimension(200, 90)
        }

        inputBorderPanel.removeAll()
        inputBorderPanel.add(inputContainer, BorderLayout.CENTER)

        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) {
                updatePromptEditorHeight()
            }
        })

        gbc.gridx = 0
        gbc.gridy = 0
        gbc.gridwidth = 8
        gbc.weightx = 1.0
        gbc.weighty = 1.0
        gbc.fill = GridBagConstraints.BOTH
        gbc.insets = LCATheme.insetsBottom(5)
        add(inputBorderPanel, gbc)

        // === LAYOUT: Row 1 - Buttons row ===
        gbc.gridy = 1
        gbc.gridwidth = 1
        gbc.weighty = 0.0
        gbc.weightx = 0.0
        gbc.fill = GridBagConstraints.NONE
        gbc.anchor = GridBagConstraints.WEST
        gbc.insets = LCATheme.insetsRight(5)

        // Add Context button (+)
        addContextButton = JButton("+").apply {
            toolTipText = "Add Context to prompt"
            minimumSize = Dimension(JBUI.scale(32), JBUI.scale(28))
            preferredSize = Dimension(JBUI.scale(32), JBUI.scale(28))
            maximumSize = Dimension(JBUI.scale(32), JBUI.scale(28))

            addActionListener {
                showContextMenu()
            }
        }
        gbc.gridx = 0
        add(addContextButton, gbc)

        // Mode dropdown
        modeSelector = JComboBox(arrayOf("Chat", "Plan", "Agent")).apply {
            selectedIndex = 0
            toolTipText = "Switch mode (Alt+M)"
            minimumSize = Dimension(JBUI.scale(100), JBUI.scale(28))
            preferredSize = Dimension(JBUI.scale(100), JBUI.scale(28))
            maximumSize = Dimension(JBUI.scale(110), JBUI.scale(28))

            addActionListener {
                // Skip if UI is being updated programmatically
                if (isUpdatingModeSelectorProgrammatically) {
                    logger.info { "Mode selector update skipped - programmatic update in progress" }
                    return@addActionListener
                }

                val newMode = getSelectedMode()
                logger.info { "Mode selector changed to: $newMode" }

                cs.launch {
                    val currentSession = sessionManager.activeSession.value

                    if (currentSession == null) {
                        logger.info { "No active session - creating new session with mode $newMode" }
                        val executionMode = getCurrentExecutionMode()
                        sessionManager.createSession("Session (${newMode.name})", newMode, executionMode)
                    } else if (currentSession.mode != newMode) {
                        logger.info { "Switching mode from ${currentSession.mode} to $newMode" }
                        try {
                            sessionManager.switchMode(newMode)
                        } catch (e: Exception) {
                            logger.error(e) { "Failed to switch mode" }
                        }
                    }
                }
            }
        }
        gbc.gridx = 1
        add(modeSelector, gbc)

        // Model dropdown
        modelSelector = JComboBox<ModelItem>().apply {
            minimumSize = Dimension(JBUI.scale(200), JBUI.scale(28))
            preferredSize = Dimension(JBUI.scale(300), JBUI.scale(28))
            maximumSize = Dimension(JBUI.scale(400), JBUI.scale(28))

            renderer = object : DefaultListCellRenderer() {
                override fun getListCellRendererComponent(
                    list: JList<*>?, value: Any?, index: Int, isSelected: Boolean, cellHasFocus: Boolean
                ): Component {
                    val component = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus)
                    if (value is ModelItem) {
                        text = value.fullDisplayName
                    }
                    return component
                }
            }

            addActionListener {
                if (isInitializing || isUpdatingModelSelectorProgrammatically) {
                    logger.info { "Model selector update skipped - programmatic update in progress" }
                    return@addActionListener
                }

                val selectedItem = selectedItem as? ModelItem ?: return@addActionListener

                logger.info { "Model MANUALLY changed to: ${selectedItem.modelId} (provider=${selectedItem.provider})" }

                // Handle "Auto" mode - use operation-specific defaults
                if (selectedItem.modelId == "auto") {
                    logger.info { "Auto mode selected - will use operation-specific models from Settings" }

                    // Update SessionManager state (includes persistence to current task + app defaults)
                    sessionManager.setSelectedModel("auto")

                    logger.info { "Auto mode saved" }
                    return@addActionListener
                }

                // Update SessionManager state (includes persistence to current task + app defaults)
                val selectedModel = "${selectedItem.provider.replaceFirstChar { it.uppercase() }}/${selectedItem.modelId}"
                sessionManager.setSelectedModel(selectedModel)
                logger.info { "Selected model saved: $selectedModel" }
            }
        }
        gbc.gridx = 2
        add(modelSelector, gbc)

        // Invisible glue component to push send/stop buttons right
        gbc.gridx = 3
        gbc.weightx = 1.0
        gbc.fill = GridBagConstraints.HORIZONTAL
        add(Box.createHorizontalGlue(), gbc)

        // Send/Stop button (right side of row 1)
        // Transforms: Send → Stop during operation, Stop → Send when idle
        stopButton = JButton("Stop", AllIcons.Actions.Suspend).apply {
            toolTipText = "Stop current operation"
            minimumSize = Dimension(JBUI.scale(80), JBUI.scale(28))
            preferredSize = Dimension(JBUI.scale(80), JBUI.scale(28))
            maximumSize = Dimension(JBUI.scale(80), JBUI.scale(28))
            isVisible = false
            addActionListener { handleStopOperation() }
        }
        gbc.gridx = 5
        gbc.weightx = 0.0
        gbc.insets = LCATheme.insetsNone
        add(stopButton, gbc)

        sendButton = JButton("Send", AllIcons.Actions.Execute).apply {
            toolTipText = "Send prompt (Enter)"
            minimumSize = Dimension(JBUI.scale(90), JBUI.scale(28))
            preferredSize = Dimension(JBUI.scale(90), JBUI.scale(28))
            maximumSize = Dimension(JBUI.scale(90), JBUI.scale(28))
            addActionListener { handleSendMessage() }
        }
        gbc.gridx = 6
        gbc.weightx = 0.0
        gbc.insets = LCATheme.insetsNone
        add(sendButton, gbc)

        // Load models from backend
        loadAvailableModels()

        // A fresh IDE start has no active session, so nothing would drive the mode
        // dropdown off its Chat default. Seed it from the persisted mode instead.
        cs.launch {
            sessionManager.awaitInitialization()
            if (sessionManager.activeSession.value == null) {
                val persistedMode = sessionManager.getSelectedMode()
                SwingUtilities.invokeLater { applyModeToSelector(persistedMode) }
            }
        }

        // Listen to session changes
        cs.launch {
            var lastSessionId: String? = sessionManager.activeSession.value?.id
            sessionManager.activeSession.collect { session ->
                val newSessionId = session?.id
                val didSessionChange = newSessionId != lastSessionId
                if (didSessionChange) {
                    SwingUtilities.invokeLater {
                        clearPrompt()
                        clearContext()
                        clearSnippets()
                        updatePromptEditorHeight()
                    }
                }

                lastSessionId = newSessionId

                if (session != null) {
                    logger.info { "Session changed: mode=${session.mode}, executionMode=${session.executionMode}" }
                    SwingUtilities.invokeLater { updateSession(session) }
                }
            }
        }

        // Listen to BOTH global operation state AND step execution state AND user interaction state
        // Button should be "Stop" if:
        // - Operation is running (CHAT streaming, planning) OR
        // - Step execution is active (executing steps after planning) OR
        // - BUT NOT if waiting for user response (then show "Send")
        cs.launch {
            combine(
                globalMetrics.currentOperation,
                stepExecutionService.isExecuting,
                sessionManager.userInteraction.isWaitingForResponse,
                sessionManager.isGenerating
            ) { operation, isStepExecuting, isWaitingForInput, isGenerating ->
                if (isWaitingForInput) {
                    false
                } else {
                    val isOperationActive = operation !is OperationInfo.Idle
                    isOperationActive || isStepExecuting || isGenerating
                }
            }.collect { isRunning ->
                SwingUtilities.invokeLater {
                    updateOperationState(isRunning)
                }
            }
        }

        cs.launch {
            SwingUtilities.invokeLater {
                setPromptEditorEnabled(true, LCATheme.editorBackground)
            }
        }
    }

    private fun handleSendMessage(resumeLongTask: Boolean = false) {
        val text = promptEditor.text.trim()
        if (text.isEmpty()) return

        // /goal control command — mutates per-task completion condition consumed by
        // NextSpeakerJudgeGuardian. Intercepted here (before isOperationRunning check)
        // so the user can set/clear/inspect a goal mid-execution without the input
        // being queued or sent as a chat message.
        if (text.startsWith("/goal") && (text.length == 5 || text[5].isWhitespace())) {
            handleGoalCommand(text.removePrefix("/goal").trim())
            promptEditor.text = ""
            return
        }

        // /until and /long set a long task's end command and limits; like /goal they work mid-run.
        val longTaskCommand = LongTaskCommand.parse(text)
        if (longTaskCommand != null) {
            handleLongTaskCommand(longTaskCommand)
            promptEditor.text = ""
            return
        }

        // /memory shows both memory files with their paths.
        if (text == "/memory") {
            showMemory()
            promptEditor.text = ""
            return
        }

        // /attempts sets how many independent attempts the next message runs and where.
        val attemptsCommand = AttemptsCommand.parse(text)
        if (attemptsCommand != null) {
            handleAttemptsCommand(attemptsCommand)
            promptEditor.text = ""
            return
        }

        // !command runs in the project directory without the model; the output joins the conversation.
        // !!command then asks the model about the output at once.
        pl.jclab.refio.core.session.UserShellCommand.parseInput(text)?.let { shell ->
            if (isOperationRunning) {
                notifyCommand("A turn is running. Run the shell command when it ends.", NotificationType.WARNING)
                return
            }
            promptEditor.text = ""
            runShellCommand(shell.command, shell.askModel)
            return
        }

        // /new, /mode, /status, /compact and the other commands the terminal UI has too.
        if (handleIdeCommand(text)) return

        // A /word nothing knows would reach the model as plain text; say so and keep it in the editor.
        unknownCommand(text)?.let { name ->
            notifyCommand("Unknown command /$name. Type / to see the commands, templates and skills, or /help.", NotificationType.WARNING)
            return
        }

        if (isOperationRunning) {
            // Agent is running — queue message for next iteration
            val activeSession = sessionManager.activeSession.value
            if (activeSession != null) {
                val snippetRefs = snippetsContainer.getSnippets().map { it.toContextReference() }
                val allRefs = contextReferences + snippetRefs
                val messageText = buildMidExecutionMessage(text, allRefs)
                sessionManager.pendingUserMessageQueue.enqueue(activeSession.id, messageText)
                promptEditor.text = ""
                clearContext()
                sessionManager.notifyMidExecutionMessage(activeSession.id, messageText)
                logger.info { "Queued mid-execution message for taskId=${activeSession.id} (${allRefs.size} context refs)" }
            } else {
                logger.warn { "Operation running but no active session, ignoring send" }
            }
            return
        }

        // VALIDATE SLASH PROMPT FIRST (before clearing editor)
        // Expand slash prompt: prepend its template to the user text
        val slashProcessedText = processSlashPrompt(text)
        if (slashProcessedText == null) {
            // Validation failed (slash prompt not at start) - don't send, keep text in editor
            logger.warn { "Slash prompt validation failed, message not sent" }
            return
        }
        val processedText = applyPromptTemplateVariables(slashProcessedText)

        logger.info { "[CONTEXT_DEBUG] handleSendMessage: contextReferences.size=${contextReferences.size}, items=${contextReferences.map { "${it.type}:${it.path}" }}" }
        logger.info { "[CONTEXT_DEBUG] handleSendMessage: codeSnippets.size=${snippetsContainer.getSnippets().size}" }

        // Operation state is now managed entirely by the combine flow watching GlobalMetrics.
        // Setting it directly here caused flickering due to race with the flow.

        promptEditor.text = ""
        sessionManager.clearPendingUserInput()

        // Convert code snippets to context references
        val snippetRefs = snippetsContainer.getSnippets().map { it.toContextReference() }
        val inlineProviderRefs = extractInlineProviderContextRefs(processedText, promptForMissingQuery = true)
        val contextToSend = mergeContextRefs(contextReferences + snippetRefs, inlineProviderRefs)
        if (contextToSend.size > CONTEXT_LIMIT) {
            showContextLimitError(contextToSend.size)
            return
        }
        // NOTE: Don't clear context here! Clear it AFTER successful message processing
        // clearContext() was moved to after sendMessage() to fix context reference issue

        logger.info { "[CONTEXT_DEBUG] Sending ${contextToSend.size} context references" }

        // Snapshot Swing combo-box state on EDT before launching background coroutine.
        val selectedMode = getSelectedMode()
        val selectedExecutionMode = getCurrentExecutionMode()
        val selectedItem = modelSelector.selectedItem as? ModelItem
        val selectedModelId = selectedItem?.modelId
        val selectedProvider = selectedItem?.provider
        val isAutoMode = selectedModelId == "auto"

        val turnJob = cs.launch {
            try {
                // Check if orchestrator is waiting for response
                val questionId = sessionManager.userInteraction.currentQuestionId.value

                if (questionId != null) {
                    // User is responding to orchestrator question
                    logger.info { "User responding to question: $questionId" }
                    sessionManager.answerQuestion(questionId, processedText)
                    // Clear context and snippets on EDT after sending
                    SwingUtilities.invokeLater {
                        clearContext()
                        clearSnippets()
                    }
                } else {
                    // Normal message flow
                    // Ensure we have an active session before sending message
                    val currentSession = sessionManager.activeSession.value

                    if (currentSession == null) {
                        logger.info { "No active session - creating new session before sending message" }
                        sessionManager.createSession("Session (${selectedMode.name})", selectedMode, selectedExecutionMode)
                    }

                    sessionManager.sendMessage(
                        input = processedText,
                        contextRefs = contextToSend,
                        model = if (!isAutoMode && selectedModelId != null && selectedProvider != null) {
                            selectedModelId
                        } else {
                            null  // Use default from Settings
                        },
                        provider = if (!isAutoMode) selectedProvider?.lowercase() else null,
                        resumeLongTask = resumeLongTask
                    )

                    // Clear context and snippets on EDT after sending
                    SwingUtilities.invokeLater {
                        clearContext()
                        clearSnippets()
                    }
                }
            } catch (e: Exception) {
                logger.error(e) { "Failed to send message or answer question" }
                // Don't clear context on error - user might want to retry with same context
                // Error handled by SessionManager
            }
        }
        // Expose the running turn Job to the Stop button so cancellation aborts the in-flight
        // LLM call, not just the UI state (see StepExecutionService.registerExecutionJob).
        stepExecutionService.registerExecutionJob(turnJob)
    }

    /**
     * Handle `/goal …` control commands. Three shapes:
     *   - `/goal`                 → show current condition (or "none")
     *   - `/goal clear|stop|off`  → clear condition
     *   - `/goal <text>`          → set condition (capped at 4000 chars upstream)
     *
     * Results surface as IntelliJ balloon notifications (group "Refio") — same channel
     * the rest of the plugin uses for non-modal status messages.
     */
    private fun handleGoalCommand(args: String) {
        val api = coreApiClient
        if (api == null) {
            notifyGoal("Refio core not connected — start a conversation first.", NotificationType.WARNING)
            return
        }
        val activeTaskId = sessionManager.activeSession.value?.id
        val isClear = args.equals("clear", ignoreCase = true) ||
            args.equals("stop", ignoreCase = true) ||
            args.equals("off", ignoreCase = true) ||
            args.equals("reset", ignoreCase = true) ||
            args.equals("none", ignoreCase = true) ||
            args.equals("cancel", ignoreCase = true)
        if (activeTaskId == null && (args.isEmpty() || isClear)) {
            notifyGoal("(no goal set - use /goal <condition> to set one)", NotificationType.INFORMATION)
            return
        }
        val mode = getSelectedMode()
        val executionMode = getCurrentExecutionMode()
        cs.launch(Dispatchers.IO) {
            try {
                // A goal set before the first message creates the session, so that message is judged against it.
                val taskId = activeTaskId ?: sessionManager.createSession("Session (${mode.name})", mode, executionMode).id
                when {
                    args.isEmpty() -> {
                        val current = api.taskRouter.getGoal(taskId)
                        notifyGoal(
                            if (current != null) "◎ goal: $current" else "(no goal set — use /goal <condition> to set one)",
                            NotificationType.INFORMATION
                        )
                    }
                    isClear -> {
                        val had = api.taskRouter.getGoal(taskId) != null
                        api.taskRouter.clearGoal(taskId)
                        notifyGoal(if (had) "goal cleared" else "no goal was set", NotificationType.INFORMATION)
                    }
                    else -> {
                        api.taskRouter.setGoal(taskId, args)
                        notifyGoal(
                            "◎ goal set: ${args.take(120)}${if (args.length > 120) "…" else ""}",
                            NotificationType.INFORMATION
                        )
                    }
                }
            } catch (e: IllegalArgumentException) {
                notifyGoal("Failed to set goal: ${e.message}", NotificationType.WARNING)
            } catch (e: Exception) {
                logger.error(e) { "Failed to handle /goal command" }
                notifyGoal("Failed to handle /goal: ${e.message}", NotificationType.ERROR)
            }
        }
    }

    private fun notifyGoal(content: String, type: NotificationType) {
        Notifications.Bus.notify(Notification("Refio.Notifications", "Goal", content, type), project)
    }

    /**
     * Handles `/until <command>`, `/until off`, `/long on|off`, `/long rounds N` and `/long hours H`.
     * Setting a condition or a limit before the first message creates the session, so that message
     * already runs in rounds. The reply comes from the core, shared with the terminal UI.
     */
    private fun handleLongTaskCommand(command: LongTaskCommand) {
        val api = coreApiClient ?: sessionManager.apiRouter
        val activeTaskId = sessionManager.activeSession.value?.id
        val creates = command is LongTaskCommand.Until || command is LongTaskCommand.On ||
            command is LongTaskCommand.Rounds || command is LongTaskCommand.Hours
        if (activeTaskId == null && !creates) {
            notifyLongTask(if (command is LongTaskCommand.Invalid) command.message else "Long task mode is off.", NotificationType.INFORMATION)
            return
        }
        val mode = getSelectedMode()
        val executionMode = getCurrentExecutionMode()
        cs.launch(Dispatchers.IO) {
            try {
                val taskId = activeTaskId ?: sessionManager.createSession("Session (${mode.name})", mode, executionMode).id
                val reply = api.longTaskRouter.handle(taskId, command)
                val type = if (command is LongTaskCommand.Invalid) NotificationType.WARNING else NotificationType.INFORMATION
                notifyLongTask("⟳ $reply", type)
            } catch (e: Exception) {
                logger.error(e) { "Failed to handle a long task command" }
                notifyLongTask("Failed to change the long task settings: ${e.message}", NotificationType.ERROR)
            }
        }
    }

    /**
     * Handles `/attempts N | off | worktree | sequential | parallel N`. A change before the first
     * message creates the session, so that message already runs as attempts. The reply comes from
     * the core, shared with the terminal UI.
     */
    private fun handleAttemptsCommand(command: AttemptsCommand) {
        if (command is AttemptsCommand.Invalid) {
            notifyAttempts(command.message, NotificationType.WARNING)
            return
        }
        val api = coreApiClient ?: sessionManager.apiRouter
        val activeTaskId = sessionManager.activeSession.value?.id
        if (activeTaskId == null && command !is AttemptsCommand.Set) {
            notifyAttempts("No session yet: the defaults from Settings > Advanced > Attempts apply.", NotificationType.INFORMATION)
            return
        }
        val mode = getSelectedMode()
        val executionMode = getCurrentExecutionMode()
        cs.launch(Dispatchers.IO) {
            try {
                val taskId = activeTaskId ?: sessionManager.createSession("Session (${mode.name})", mode, executionMode).id
                notifyAttempts("⟳ " + api.longTaskRouter.handleAttempts(taskId, command), NotificationType.INFORMATION)
            } catch (e: Exception) {
                logger.error(e) { "Failed to handle an attempts command" }
                notifyAttempts("Failed to change the attempts settings: ${e.message}", NotificationType.ERROR)
            }
        }
    }

    /** `/memory`: the project and user memory files with their paths, in a notification. */
    private fun showMemory() {
        val api = coreApiClient ?: sessionManager.apiRouter
        cs.launch(Dispatchers.IO) {
            val text = api.projectMemoryStore.describe()
            val shown = if (text.length > MEMORY_NOTIFICATION_CHARS) text.take(MEMORY_NOTIFICATION_CHARS) + "\n..." else text
            val html = com.intellij.openapi.util.text.StringUtil.escapeXmlEntities(shown).replace("\n", "<br>")
            Notifications.Bus.notify(Notification("Refio.Notifications", "Memory", html, NotificationType.INFORMATION), project)
        }
    }

    private fun notifyCommand(content: String, type: NotificationType) {
        val html = com.intellij.openapi.util.text.StringUtil.escapeXmlEntities(content).replace("\n", "<br>")
        Notifications.Bus.notify(Notification("Refio.Notifications", "Refio", html, type), project)
    }

    /** Whether the hint after a plain `!command` was shown since the panel opened. */
    private var shellHintShown = false

    private fun runShellCommand(command: String, askModel: Boolean) {
        val mode = getSelectedMode()
        val executionMode = getCurrentExecutionMode()
        cs.launch(Dispatchers.IO) {
            try {
                sessionManager.apiRouter.subagentRouter?.legacyBangSubagentName("!$command")?.let { name ->
                    notifyCommand("Subagents are now called with @$name. ! runs a shell command.", NotificationType.INFORMATION)
                    return@launch
                }
                val result = sessionManager.runShellCommand(command, mode, executionMode)
                when {
                    !result.ran -> notifyCommand("$ $command\n${result.output}", NotificationType.WARNING)
                    askModel -> SwingUtilities.invokeLater {
                        sendPrompt(pl.jclab.refio.core.session.UserShellCommand.followUpPrompt(command))
                    }
                    !shellHintShown -> {
                        shellHintShown = true
                        notifyCommand(pl.jclab.refio.core.session.UserShellCommand.NEXT_MESSAGE_HINT, NotificationType.INFORMATION)
                    }
                }
            } catch (e: Exception) {
                logger.warn(e) { "Shell command failed: $command" }
                notifyCommand("Shell command failed: ${e.message ?: e.javaClass.simpleName}", NotificationType.ERROR)
            }
        }
    }

    /** The name of a `/word` at the start of [text] that no template, skill or command knows, else null. */
    private fun unknownCommand(text: String): String? {
        val first = text.trim().substringBefore(' ').substringBefore('\n')
        val name = Regex("^/([A-Za-z][A-Za-z0-9_-]*)$").find(first)?.groupValues?.get(1) ?: return null
        val known = PromptInputProcessor.withSkills(
            prompts = cachedSlashPrompts,
            skills = runCatching { (coreApiClient ?: sessionManager.apiRouter).skillRegistry.list() }.getOrDefault(emptyList()),
            reservedNames = PromptInputProcessor.CONTROL_COMMANDS + pl.jclab.refio.ui.components.chat.PromptInputPanel.IDE_COMMANDS.keys,
        ).map { it.name } + PromptInputProcessor.CONTROL_COMMANDS + IDE_COMMANDS.keys
        return name.takeIf { n -> known.none { it.equals(n, ignoreCase = true) } }
    }

    /** Tool-window actions a `/` command needs: a new session, the settings, the session history. */
    enum class PanelCommand { NEW_SESSION, SETTINGS, HISTORY }

    /** Set by the tool window, which owns the session, settings and history views. */
    var onPanelCommand: ((PanelCommand) -> Unit)? = null

    private val undoActions by lazy {
        SessionUndoActions(project, sessionManager, cs, ::restoreRewoundPrompt) { _, content, error ->
            notifyCommand(content, if (error) NotificationType.ERROR else NotificationType.INFORMATION)
        }
    }

    /**
     * The `/` commands of [IDE_COMMANDS]; true when [text] was one. A prompt template or skill with
     * the same name wins, as in the terminal UI.
     */
    private fun handleIdeCommand(text: String): Boolean {
        if (!text.startsWith("/")) return false
        val name = text.removePrefix("/").substringBefore(' ').lowercase()
        if (name !in IDE_COMMANDS) return false
        if (cachedSlashPrompts.any { it.name.equals(name, ignoreCase = true) }) return false
        val arg = text.substringAfter(' ', "").trim()
        if (isOperationRunning && name in BLOCKED_WHILE_RUNNING) {
            notifyCommand("A turn is running. Use /$name when it ends.", NotificationType.WARNING)
            return true
        }
        promptEditor.text = ""
        when (name) {
            "new", "clear" -> onPanelCommand?.invoke(PanelCommand.NEW_SESSION)
            "config", "settings", "mcp" -> onPanelCommand?.invoke(PanelCommand.SETTINGS)
            "resume" -> onPanelCommand?.invoke(PanelCommand.HISTORY)
            "mode" -> when (arg.lowercase()) {
                "chat" -> modeSelector.selectedIndex = 0
                "plan" -> modeSelector.selectedIndex = 1
                "agent" -> modeSelector.selectedIndex = 2
                else -> notifyCommand("Usage: /mode chat|plan|agent", NotificationType.WARNING)
            }
            "plan" -> modeSelector.selectedIndex = 1
            "model" -> SwingUtilities.invokeLater { modelSelector.showPopup() }
            "continue" -> sendContinuePrompt()
            "compact", "summarize" -> cs.launch {
                try {
                    sessionManager.generateSummary()
                } catch (e: Exception) {
                    notifyCommand("Summary failed: ${e.message ?: e.javaClass.simpleName}", NotificationType.ERROR)
                }
            }
            "status", "cost" -> notifyCommand(statusText(), NotificationType.INFORMATION)
            "agents" -> cs.launch(Dispatchers.IO) {
                val agents = runCatching { sessionManager.apiRouter.subagentRouter?.listSubagents().orEmpty() }.getOrDefault(emptyList())
                notifyCommand(
                    if (agents.isEmpty()) "No subagents. Add one under .refio/agents/ or ~/.refio/agents/."
                    else "Subagents (call with @name, in Plan or Agent mode):\n" +
                        agents.sortedBy { it.name }.joinToString("\n") { "@${it.name} - ${it.description.lineSequence().first()}" },
                    NotificationType.INFORMATION
                )
            }
            "skills" -> {
                val skills = runCatching { (coreApiClient ?: sessionManager.apiRouter).skillRegistry.list() }.getOrDefault(emptyList())
                notifyCommand(
                    if (skills.isEmpty()) "No skills. Add <name>/SKILL.md under .refio/skills/, .claude/skills/ or ~/.refio/skills/."
                    else "Skills (call with /name):\n" + skills.sortedBy { it.name }.joinToString("\n") { "/${it.name} - ${it.description.lineSequence().first()}" },
                    NotificationType.INFORMATION
                )
            }
            "export" -> exportConversation()
            "undo" -> undoActions.undoLastTurn()
            "rewind" -> undoActions.openTimeline()
            "help" -> notifyCommand(
                "!<command> - run a shell command; the model reads the output with your next message\n!!<command> - run it and ask the model about the output\n@<subagent> <task> - run a subagent\n" +
                    IDE_COMMANDS.entries.joinToString("\n") { "/${it.key} - ${it.value}" } +
                    "\n/goal, /until, /long, /attempts, /memory - long tasks and memory",
                NotificationType.INFORMATION
            )
        }
        return true
    }

    private fun statusText(): String {
        val session = sessionManager.activeSession.value
        val model = (modelSelector.selectedItem as? ModelItem)?.fullDisplayName ?: "default"
        return buildString {
            append("Model: ").append(model).append('\n')
            append("Mode: ").append(getSelectedMode().name.lowercase())
            append(" · exec ").append(getCurrentExecutionMode().name.lowercase()).append('\n')
            if (session == null) {
                append("No active session.")
            } else {
                append("Tokens: ").append(session.tokensIn).append(" in, ").append(session.tokensOut).append(" out\n")
                append("Cost: $").append(String.format(java.util.Locale.US, "%.4f", session.costUsd))
            }
        }
    }

    private fun exportConversation() {
        val session = sessionManager.activeSession.value
        val messages = sessionManager.messages.value
        if (session == null || messages.isEmpty()) {
            notifyCommand("No messages to export.", NotificationType.INFORMATION)
            return
        }
        ChatConversationExportUtil.exportConversation(
            parent = this,
            session = session,
            messages = messages,
            onSuccess = { fileName -> notifyCommand("Conversation exported to $fileName", NotificationType.INFORMATION) },
            onError = { error -> notifyCommand(error, NotificationType.ERROR) }
        )
    }

    private fun notifyAttempts(content: String, type: NotificationType) {
        Notifications.Bus.notify(Notification("Refio.Notifications", "Attempts", content, type), project)
    }

    private fun notifyLongTask(content: String, type: NotificationType) {
        Notifications.Bus.notify(Notification("Refio.Notifications", "Long task", content, type), project)
    }

    /**
     * Process all slash prompts in text.
     * Replaces each "/name" with its template, supporting multiple slash prompts.
     * Format: "text /cmd1 more text /cmd2 end" -> "text TEMPLATE1 more text TEMPLATE2 end"
     *
     * @return Processed text with all slash prompts replaced
     */
    /**
     * Build message text with inlined context refs for mid-execution messages.
     * Since context refs can't be passed through TurnRequest (already running),
     * we inline file contents directly into the message text.
     */
    private fun buildMidExecutionMessage(text: String, refs: List<ContextReference>): String {
        if (refs.isEmpty()) return text
        val sb = StringBuilder(text)
        for (ref in refs) {
            val content = ref.content ?: try {
                java.io.File(ref.path).takeIf { it.isFile && it.length() < 512_000 }?.readText()
            } catch (_: Exception) { null }
            if (content != null) {
                sb.append("\n\n--- ${ref.displayName} ---\n")
                sb.append(content)
            } else {
                sb.append("\n\n[Referenced: ${ref.displayName} (${ref.path})]")
            }
        }
        return sb.toString()
    }

    private fun processSlashPrompt(text: String): String {
        return PromptInputProcessor.expandSlashPrompts(
            text = text,
            // Skills are read at send time, so one added during the session expands without a restart.
            slashPrompts = PromptInputProcessor.withSkills(
                prompts = cachedSlashPrompts,
                skills = runCatching { (coreApiClient ?: sessionManager.apiRouter).skillRegistry.list() }.getOrDefault(emptyList()),
                reservedNames = PromptInputProcessor.CONTROL_COMMANDS + pl.jclab.refio.ui.components.chat.PromptInputPanel.IDE_COMMANDS.keys,
            ),
            selectionResolver = {
                com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project)
                    .selectedTextEditor?.selectionModel?.selectedText ?: ""
            }
        )
    }

    private fun showContextLimitError(count: Int) {
        SwingUtilities.invokeLater {
            Messages.showErrorDialog(
                project,
                "Context limit exceeded: $count (max $CONTEXT_LIMIT)",
                "Context Limit"
            )
        }
    }

    /**
     * Load available models from embedded core via SessionManager.
     *
     * @param fetchIfMissing false = use whatever the model cache holds instead of calling
     *        providers. Only the very first load needs a fetch; later redraws must not,
     *        because a provider call can block for seconds behind a running turn.
     */
    private fun loadAvailableModels(fetchIfMissing: Boolean = true) {
        // Treat model list refresh as initialization to prevent accidental persistence during dropdown rebuild.
        isInitializing = true

        // Save currently selected model BEFORE any async operations
        val previouslySelectedModel = (modelSelector.selectedItem as? ModelItem)?.modelId
        logger.info { "Previously selected model: $previouslySelectedModel" }

        cs.launch {
            try {
                logger.info { "Loading available models from embedded core..." }

                // Get models from SessionManager (uses embedded core, in-process)
                val modelStrings = sessionManager.getAvailableModels(fetchIfMissing = fetchIfMissing)

                // Build "provider/id" -> backend-provided display name map so dynamic
                // providers (OpenRouter, LM Studio) show friendly names like
                // "Google: Gemini 2.5 Flash (via OpenRouter)" instead of raw ids.
                val backendNames: Map<String, String> = try {
                    coreApiClient?.configRouter
                        ?.getModelsWithVisibility(fetchIfMissing = false)
                        ?.associate { "${it.provider.lowercase()}/${it.id}" to it.name }
                        ?: emptyMap()
                } catch (e: Exception) {
                    logger.warn(e) { "Failed to fetch ModelInfo names; falling back to ids" }
                    emptyMap()
                }

                SwingUtilities.invokeLater {
                    isUpdatingModelSelectorProgrammatically = true
                    try {

                        modelSelector.removeAllItems()

                        // Add "Auto" option at the beginning
                        modelSelector.addItem(ModelItem("auto", "Auto (from Settings)", "Auto (from Settings)", "auto"))
                        modelSelector.selectedIndex = 0

                        if (modelStrings.isEmpty()) {
                            logger.warn { "No models available from core, using fallback" }
                            modelSelector.selectedIndex = 0
                        } else {
                            // Parse and sort models: first by provider (alphabetically), then by model name
                            val modelItems = modelStrings.mapNotNull { modelString ->
                                // Model string format: "Ollama/qwen2.5:7b"
                                val parts = modelString.split("/", limit = 2)
                                if (parts.size == 2) {
                                    val provider = parts[0].lowercase()
                                    val modelId = parts[1]
                                    val displayName = modelString.replace("/", " / ")
                                    val backendName = backendNames["$provider/$modelId"]
                                    val fullDisplayName = if (backendName != null) {
                                        "${provider.replaceFirstChar { it.uppercase() }} - $backendName"
                                    } else {
                                        getModelDisplayName(modelId, provider)
                                    }
                                    ModelItem(modelId, displayName, fullDisplayName, provider)
                                } else null
                            }.sortedWith(compareBy<ModelItem> { it.provider }.thenBy { it.modelId })

                            // Add sorted models to dropdown
                            modelItems.forEach { modelSelector.addItem(it) }
                            logger.info { "Loaded ${modelStrings.size} models from core (sorted by provider, then model name)" }

                            // Try to restore previously selected model (if it still exists in list)
                            if (previouslySelectedModel != null) {
                                val restoredIndex = (0 until modelSelector.itemCount).firstOrNull { i ->
                                    modelSelector.getItemAt(i).modelId == previouslySelectedModel
                                }

                                if (restoredIndex != null) {
                                    modelSelector.selectedIndex = restoredIndex
                                    logger.info { "Restored previously selected model: $previouslySelectedModel" }
                                } else {
                                    logger.warn { "Previously selected model '$previouslySelectedModel' not found in new list, loading default" }
                                    loadDefaultModelFromCore()
                                }
                            } else {
                                // No previous selection - load default model from Settings
                                loadDefaultModelFromCore()
                            }
                        }
                    } finally {
                        isUpdatingModelSelectorProgrammatically = false
                    }

                    Timer(1000) {
                        isInitializing = false
                        logger.info { "Initialization complete - model changes will now sync to core" }
                    }.apply {
                        isRepeats = false
                        start()
                    }
                }
            } catch (e: Exception) {
                logger.error(e) { "Failed to load models from core" }

                SwingUtilities.invokeLater {
                    isUpdatingModelSelectorProgrammatically = true
                    try {
                        // Even on error, try to preserve previously selected model if possible
                        if (previouslySelectedModel != null && previouslySelectedModel != "auto") {
                            logger.info { "Failed to load models, but preserving previously selected: $previouslySelectedModel" }
                            // Don't clear dropdown - keep current selection
                        } else {
                            // Only clear and reset if there was no previous selection
                            modelSelector.removeAllItems()

                            // Add "Auto" option at the beginning
                            modelSelector.addItem(ModelItem("auto", "Auto (from Settings)", "Auto (from Settings)", "auto"))

                            modelSelector.selectedIndex = 0
                        }
                    } finally {
                        isUpdatingModelSelectorProgrammatically = false
                    }

                    Timer(1000) {
                        isInitializing = false
                        logger.info { "Initialization complete (fallback) - model changes will now sync to core" }
                    }.apply {
                        isRepeats = false
                        start()
                    }
                }
            }
        }
    }

    /**
     * Load selected model from embedded core config and select it in dropdown
     */
    private fun loadDefaultModelFromCore() {
        cs.launch {
            try {
                logger.info { "Loading selected model from embedded core config..." }

                val selectedModelString = sessionManager.selectedModel.value
                val resolvedModelString = if (selectedModelString.isNullOrBlank() || selectedModelString == "auto") {
                    sessionManager.getDefaultModelForMode()
                } else {
                    selectedModelString
                }

                logger.info { "Core selected model: $resolvedModelString" }

                // Parse model string: "Ollama/qwen2.5:7b"
                val parts = resolvedModelString.split("/", limit = 2)
                val defaultModelId = if (parts.size == 2) parts[1] else resolvedModelString

                SwingUtilities.invokeLater {
                    isUpdatingModelSelectorProgrammatically = true
                    try {
                        var foundIndex = -1
                        for (i in 0 until modelSelector.itemCount) {
                            val item = modelSelector.getItemAt(i)
                            if (item.modelId == defaultModelId) {
                                foundIndex = i
                                break
                            }
                        }

                        if (foundIndex >= 0) {
                            modelSelector.selectedIndex = foundIndex
                            logger.info { "Selected model from core: $defaultModelId" }
                        } else {
                            logger.warn { "Model $defaultModelId from core not found in dropdown, adding manually" }
                            val displayName = resolvedModelString.replace("/", " / ")
                            val provider = if (parts.size == 2) parts[0].lowercase() else "ollama"
                            val fullDisplayName = getModelDisplayName(defaultModelId, provider)
                            modelSelector.addItem(
                                ModelItem(
                                    defaultModelId, displayName, fullDisplayName, provider
                                )
                            )
                            modelSelector.selectedIndex = modelSelector.itemCount - 1
                        }
                    } finally {
                        isUpdatingModelSelectorProgrammatically = false
                    }
                }
            } catch (e: Exception) {
                logger.warn { "Failed to load selected model from core, using first model" }
                SwingUtilities.invokeLater {
                    if (modelSelector.itemCount > 0) {
                        modelSelector.selectedIndex = 0
                    }
                }
            }
        }
    }

    /**
     * Update UI with session data
     */
    private fun updateSession(session: pl.jclab.refio.api.models.Session) {
        logger.info { "updateSession called: mode=${session.mode}, executionMode=${session.executionMode}" }

        applyModeToSelector(session.mode)
    }

    /**
     * Move the mode dropdown to [mode] without firing the listener that would
     * treat it as a user-driven mode switch.
     */
    private fun applyModeToSelector(mode: TaskMode) {
        val expectedModeIndex = when (mode) {
            TaskMode.CHAT -> 0
            TaskMode.PLAN -> 1
            TaskMode.AGENT -> 2
        }

        if (modeSelector.selectedIndex != expectedModeIndex) {
            isUpdatingModeSelectorProgrammatically = true
            modeSelector.selectedIndex = expectedModeIndex
            isUpdatingModeSelectorProgrammatically = false
        }
    }

    /**
     * Get current execution mode from active session (falls back to AUTO).
     * Managed via General Settings, not inline toggle.
     */
    fun getCurrentExecutionMode(): ExecutionMode {
        return sessionManager.activeSession.value?.executionMode ?: ExecutionMode.AUTO
    }

    /**
     * Get selected mode
     */
    fun getSelectedMode(): TaskMode {
        return when (modeSelector.selectedIndex) {
            0 -> TaskMode.CHAT
            1 -> TaskMode.PLAN
            2 -> TaskMode.AGENT
            else -> TaskMode.CHAT
        }
    }

    /**
     * Cycle to next mode: Chat -> Plan -> Agent -> Chat
     */
    fun cycleMode() {
        val currentIndex = modeSelector.selectedIndex
        val nextIndex = (currentIndex + 1) % modeSelector.itemCount
        modeSelector.selectedIndex = nextIndex
    }

    fun getPromptText(): String = promptEditor.text

    fun appendDiagnostic(draft: String) {
        val existing = promptEditor.text
        promptEditor.text = if (existing.isBlank()) draft else "$existing\n\n$draft"
        promptEditor.requestFocusInWindow()
    }

    /**
     * Puts the text of a rewound user message back in the prompt, so it can be edited and sent
     * again. Text the user is already typing is kept: the rewound message is not put in then.
     */
    fun restoreRewoundPrompt(text: String) {
        SwingUtilities.invokeLater {
            if (promptEditor.text.isNotBlank()) {
                return@invokeLater
            }
            promptEditor.text = text
            promptEditor.requestFocusInWindow()
        }
    }

    /** Continues a stopped long task with its next round, or asks the agent to continue. */
    fun sendContinuePrompt() {
        sendPrompt(continuePromptText, resumeLongTask = true)
    }

    fun sendPrompt(prompt: String, resumeLongTask: Boolean = false) {
        val normalizedPrompt = prompt.trim()
        if (normalizedPrompt.isEmpty()) return

        SwingUtilities.invokeLater {
            if (isOperationRunning) {
                logger.warn { "Cannot send prompt while operation is running" }
                return@invokeLater
            }

            promptEditor.text = normalizedPrompt
            handleSendMessage(resumeLongTask)
        }
    }

    /**
     * Replace TPL variables in prompt text.
     * Supported placeholders:
     * - {{MODEL_ID}} -> provider_model (safe for filesystem)
     * - {{MODEL_RAW}} -> provider/model
     * - {{PROVIDER}} -> provider id (safe)
     * - {{MODE}} -> CHAT | PLAN | AGENT
     * - {{EXECUTION_MODE}} -> AUTO | INTERACTIVE
     * - {{TIMESTAMP}} -> yyyyMMdd_HHmmss
     * - {{DATE}} -> yyyy-MM-dd
     * - {{TIME}} -> HHmmss
     * - {{PROJECT_NAME}} -> IntelliJ project name (safe)
     * - {{SESSION_ID}} -> current session id (safe)
     */
    private fun applyPromptTemplateVariables(text: String): String {
        if (!text.contains("{{")) return text

        val selectedItem = modelSelector.selectedItem as? ModelItem
        val modelRaw = when {
            selectedItem != null && !selectedItem.modelId.equals("auto", ignoreCase = true) ->
                "${selectedItem.provider}/${selectedItem.modelId}"
            else -> sessionManager.selectedModel.value.ifBlank { "auto" }
        }

        return PromptInputProcessor.applyTemplateVariables(
            text = text,
            context = PromptTemplateContext(
                modelRaw = modelRaw,
                mode = getSelectedMode().name,
                executionMode = getCurrentExecutionMode().name,
                projectName = project.name,
                sessionId = sessionManager.activeSession.value?.id ?: "no_session",
            ),
        )
    }

    fun clearPrompt() {
        promptEditor.text = ""
        sessionManager.clearPendingUserInput()
    }

    /**
     * Redraw the dropdown from the model cache after settings changes. The settings screens
     * fetch the provider they actually touched, so there is nothing to pull from providers here.
     */
    fun refreshModels() {
        logger.info { "Refreshing model list from Settings (cache only)" }
        loadAvailableModels(fetchIfMissing = false)
    }

    private fun createPromptEditor(): EditorTextField {
        ensureEnterActionHandlerInstalled()
        ensurePasteActionHandlerInstalled()
        return EditorTextField(project, PlainTextFileType.INSTANCE).apply {
            setOneLineMode(false)
            setPlaceholder("Type a message... (@context or @subagent, /prompt, !shell command)")
            font = LCATheme.editorFont
            preferredSize = Dimension(0, 90)
            minimumSize = Dimension(0, 70)

            addSettingsProvider { editor ->
                val editorEx = editor ?: return@addSettingsProvider

                editorEx.settings.isUseSoftWraps = true
                editorEx.settings.isLineNumbersShown = false
                editorEx.settings.isLineMarkerAreaShown = false
                editorEx.settings.isFoldingOutlineShown = false
                editorEx.settings.isCaretRowShown = false

                editorEx.scrollPane.verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
                editorEx.scrollPane.horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER

                editorEx.backgroundColor = LCATheme.editorBackground
                editorEx.setBorder(LCATheme.emptyBorder())

                editorEx.putUserData(RefioCompletionContributor.PROMPT_EDITOR_KEY, true)
                editorEx.putUserData(SEND_ON_ENTER_KEY) { handleSendMessage() }
                editorEx.putUserData(IS_AUTOCOMPLETE_VISIBLE_KEY) { isAnyAutocompleteVisible() }
                editorEx.putUserData(PASTE_IMAGE_KEY) { pasteClipboardImage() }
                editorEx.putUserData(RefioCompletionContributor.ADD_CONTEXT_REFERENCE_KEY) { ref ->
                    insertContextReference(
                        ref
                    )
                }
                editorEx.putUserData(RefioCompletionContributor.REPLACE_CONTEXT_PREFIX_KEY) { displayName ->
                    replaceContextPrefixInInput(displayName)
                }

                installEditorKeyBindings(editorEx)
                updatePromptEditorHeight()
            }
        }
    }

    private fun ensureEnterActionHandlerInstalled() {
        if (!ENTER_HANDLER_INSTALLED.compareAndSet(false, true)) return

        val actionManager = EditorActionManager.getInstance()
        val original = actionManager.getActionHandler(IdeActions.ACTION_EDITOR_ENTER)
        originalEnterHandler = original

        actionManager.setActionHandler(IdeActions.ACTION_EDITOR_ENTER, object : EditorActionHandler() {
            override fun doExecute(
                editor: com.intellij.openapi.editor.Editor,
                caret: Caret?,
                dataContext: DataContext
            ) {
                if (editor.getUserData(RefioCompletionContributor.PROMPT_EDITOR_KEY) != true) {
                    original.execute(editor, caret, dataContext)
                    return
                }

                val isAutocompleteVisible = editor.getUserData(IS_AUTOCOMPLETE_VISIBLE_KEY)?.invoke() ?: false
                if (isAutocompleteVisible) {
                    original.execute(editor, caret, dataContext)
                    return
                }

                val send = editor.getUserData(SEND_ON_ENTER_KEY)
                if (send == null) {
                    original.execute(editor, caret, dataContext)
                    return
                }

                val keyEvent = com.intellij.ide.IdeEventQueue.getInstance().trueCurrentEvent as? KeyEvent
                    ?: java.awt.EventQueue.getCurrentEvent() as? KeyEvent

                // Only send on a plain Enter key event without modifiers; otherwise fall back to normal editor behavior
                if (keyEvent == null) {
                    // If we cannot detect the key (unlikely for actual keyboard events), default to send to preserve Enter behavior
                    send.invoke()
                    return
                }

                val hasModifiers = (keyEvent.modifiersEx and (
                        KeyEvent.SHIFT_DOWN_MASK or KeyEvent.CTRL_DOWN_MASK or KeyEvent.META_DOWN_MASK or KeyEvent.ALT_DOWN_MASK
                        )) != 0
                if (hasModifiers || keyEvent.keyCode != KeyEvent.VK_ENTER) {
                    original.execute(editor, caret, dataContext)
                    return
                }

                send.invoke()
            }
        })
    }

    /**
     * Paste in the prompt editor first offers the clipboard to [pasteClipboardImage]: an image there
     * becomes an image reference instead of nothing. Every other editor pastes as before.
     */
    private fun ensurePasteActionHandlerInstalled() {
        if (!PASTE_HANDLER_INSTALLED.compareAndSet(false, true)) return

        val actionManager = EditorActionManager.getInstance()
        val original = actionManager.getActionHandler(IdeActions.ACTION_EDITOR_PASTE)
        originalPasteHandler = original

        actionManager.setActionHandler(IdeActions.ACTION_EDITOR_PASTE, object : EditorActionHandler() {
            override fun doExecute(
                editor: com.intellij.openapi.editor.Editor,
                caret: Caret?,
                dataContext: DataContext
            ) {
                val pasteImage = editor.getUserData(PASTE_IMAGE_KEY)
                if (pasteImage != null && pasteImage.invoke()) {
                    return
                }
                original.execute(editor, caret, dataContext)
            }

            override fun isEnabledForCaret(
                editor: com.intellij.openapi.editor.Editor,
                caret: Caret,
                dataContext: DataContext?
            ): Boolean = original.isEnabled(editor, caret, dataContext)
        })
    }

    /**
     * Saves a clipboard image to `<project>/.refio/images/<timestamp>.png` and attaches it as an
     * image reference. Returns false when the clipboard holds no image, so the paste goes on as text.
     */
    private fun pasteClipboardImage(): Boolean {
        val image = try {
            val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            if (!clipboard.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor)) return false
            clipboard.getData(java.awt.datatransfer.DataFlavor.imageFlavor) as? java.awt.Image ?: return false
        } catch (e: Exception) {
            logger.debug { "Clipboard image not readable: ${e.message}" }
            return false
        }
        val basePath = project.basePath ?: return false
        return try {
            val rendered = java.awt.image.BufferedImage(
                image.getWidth(null).coerceAtLeast(1),
                image.getHeight(null).coerceAtLeast(1),
                java.awt.image.BufferedImage.TYPE_INT_ARGB
            )
            rendered.createGraphics().apply {
                drawImage(image, 0, 0, null)
                dispose()
            }
            val bytes = java.io.ByteArrayOutputStream().use { out ->
                javax.imageio.ImageIO.write(rendered, "png", out)
                out.toByteArray()
            }
            val path = pl.jclab.refio.core.services.context.ConversationImages.save(
                java.nio.file.Paths.get(basePath),
                bytes,
                "image/png"
            )
            insertContextReference(ContextReference.image(path))
            true
        } catch (e: Exception) {
            logger.warn(e) { "Failed to paste the clipboard image" }
            SwingUtilities.invokeLater {
                JOptionPane.showMessageDialog(
                    this,
                    "The pasted image could not be attached: ${e.message}",
                    "Image",
                    JOptionPane.ERROR_MESSAGE
                )
            }
            true
        }
    }

    private fun installEditorKeyBindings(editorEx: EditorEx) {
        if (editorEx.getUserData(KEY_LISTENERS_INSTALLED) == true) return
        editorEx.putUserData(KEY_LISTENERS_INSTALLED, true)

        val component = editorEx.contentComponent

        val insertNewlineAction = object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) {
                if (isAnyAutocompleteVisible()) return
                ApplicationManager.getApplication().runWriteAction {
                    EditorModificationUtil.insertStringAtCaret(editorEx, "\n", false, true)
                }
            }
        }

        insertNewlineAction.registerCustomShortcutSet(
            CustomShortcutSet(
                KeyboardShortcut(
                    KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK),
                    null
                )
            ),
            component,
            editorShortcutsDisposable,
        )

        insertNewlineAction.registerCustomShortcutSet(
            CustomShortcutSet(
                KeyboardShortcut(
                    KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK),
                    null
                )
            ),
            component,
            editorShortcutsDisposable,
        )

        insertNewlineAction.registerCustomShortcutSet(
            CustomShortcutSet(
                KeyboardShortcut(
                    KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.META_DOWN_MASK),
                    null
                )
            ),
            component,
            editorShortcutsDisposable,
        )
    }

    private fun updatePromptEditorHeight() {
        SwingUtilities.invokeLater {
            val editor = promptEditor.editor as? EditorEx
            val minHeight = 70
            val maxHeight = ((parent?.height ?: height).takeIf { it > 0 } ?: 600) / 2

            val desiredHeight = when {
                editor != null -> {
                    val lineCount = editor.document.lineCount.coerceAtLeast(1)
                    val contentInsets = editor.contentComponent.insets
                    (lineCount * editor.lineHeight) + contentInsets.top + contentInsets.bottom + 12
                }

                else -> {
                    val lineCount = promptEditor.text.count { it == '\n' } + 1
                    val lineHeight = promptEditor.getFontMetrics(promptEditor.font).height
                    (lineCount * lineHeight) + 12
                }
            }

            val clamped = desiredHeight.coerceIn(minHeight, maxHeight.coerceAtLeast(minHeight))
            if (clamped == lastPreferredEditorHeight) return@invokeLater
            lastPreferredEditorHeight = clamped

            promptEditor.preferredSize = Dimension(0, clamped)
            promptEditor.minimumSize = Dimension(0, minHeight)
            inputContainer.revalidate()
            revalidate()
        }
    }

    private fun isAnyAutocompleteVisible(): Boolean {
        val editor = promptEditor.editor
        return editor != null && LookupManager.getActiveLookup(editor) != null
    }

    private fun getPromptCaretOffset(): Int {
        return promptEditor.editor?.let { editor ->
            com.intellij.openapi.application.runReadAction { editor.caretModel.offset }
        } ?: promptEditor.text.length
    }

    private fun setPromptEditorEnabled(isEnabled: Boolean, background: Color) {
        promptEditor.isEnabled = isEnabled
        promptEditor.editor?.let { editor ->
            editor.contentComponent.isEnabled = isEnabled
            (editor as? EditorEx)?.backgroundColor = background
        }
    }

    private fun triggerNativeCompletionIfNeeded(event: DocumentEvent) {
        val inserted = event.newFragment.toString()
        if (inserted != "/" && inserted != "@") return

        val editor = promptEditor.editor ?: return
        AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
    }

    private fun onPromptInputChanged() {
        sessionManager.updatePendingUserInput(promptEditor.text)
        sessionManager.updatePendingContextRefs(
            mergeContextRefs(
                contextReferences,
                extractInlineProviderContextRefs(promptEditor.text, promptForMissingQuery = false)
            )
        )
        checkAutocomplete()
    }

    /**
     * Check if autocomplete should be shown
     * DEBOUNCED: Waits 150ms before executing to avoid overwhelming EDT
     * Uses Swing Timer with lazy initialization to prevent memory leaks
     *
     * FIX: Bug #5 - Reuses single Timer instance instead of creating new ones
     */
    private fun checkAutocomplete() {
        // Stop and restart the timer to debounce (reuses same Timer instance)
        autocompleteTimer.apply {
            stop()
            restart()
        }
    }

    /**
     * Perform autocomplete check (called after debounce delay)
     */
    private fun performAutocomplete() {
        if (promptEditor.editor == null) {
            return
        }

        // Read text (already on EDT since Timer callback is on EDT)
        val text = promptEditor.text
        val caretPos = getPromptCaretOffset()

        // Find trigger character before caret
        val beforeCaret = text.substring(0, caretPos)

        when {
            // @ autocomplete
            beforeCaret.contains("@") -> {
                val lastAt = beforeCaret.lastIndexOf('@')
                val prefix = beforeCaret.substring(lastAt)

                // Space after @ - SUBMENU provider pattern like "@file query"
                if (' ' in prefix) {
                    val spaceIndex = prefix.indexOf(' ')
                    val providerNameWithSpace = prefix.substring(1, spaceIndex).lowercase()

                    val provider = ContextProviderRegistry.getProvider(providerNameWithSpace)
                    if (provider?.description?.type == ProviderType.SUBMENU) {
                        promptEditor.editor?.let { editor ->
                            if (LookupManager.getActiveLookup(editor) != null) {
                                LookupManager.getInstance(project).hideActiveLookup()
                            }

                            SwingUtilities.invokeLater {
                                AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
                            }
                        }
                    }
                    return
                }

                // Trigger native IntelliJ completion (RefioCompletionContributor)
                promptEditor.editor?.let { editor ->
                    if (LookupManager.getActiveLookup(editor) != null) {
                        LookupManager.getInstance(project).hideActiveLookup()
                    }

                    SwingUtilities.invokeLater {
                        AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
                    }
                }
            }
        }
    }

    /**
     * Load slash prompts from backend via shared [PromptInputProcessor] and cache them.
     */
    private suspend fun loadSlashPrompts(): List<SlashPrompt> = withContext(Dispatchers.IO) {
        val client = coreApiClient ?: sessionManager.apiRouter
        val resolved = PromptInputProcessor.loadSlashPrompts(client.promptsRouter)
        cachedSlashPrompts = resolved
        logger.info { "Loaded ${resolved.size} slash prompts" }
        resolved
    }

    // Subagent completion for "@name" is provided by IntelliJ completion (RefioCompletionContributor).

    /**
     * Insert context reference
     */
    private fun insertContextReference(ref: ContextReference) {
        logger.info { "[CONTEXT_DEBUG] insertContextReference called: type=${ref.type}, path=${ref.path}, displayName=${ref.displayName}" }

        // Validate context before adding
        val newList = contextReferences + ref
        val validationResult = ContextValidator.validateList(newList)

        if (!validationResult.isValid) {
            SwingUtilities.invokeLater {
                JOptionPane.showMessageDialog(
                    this,
                    validationResult.errorMessage,
                    "Context Validation Error",
                    JOptionPane.ERROR_MESSAGE
                )
            }
            logger.warn { "Context validation failed: ${validationResult.errorMessage}" }
            return
        }

        if (validationResult.warnings.isNotEmpty()) {
            SwingUtilities.invokeLater {
                val warningMessage = validationResult.warnings.joinToString("\n")
                JOptionPane.showMessageDialog(
                    this,
                    warningMessage,
                    "Context Warning",
                    JOptionPane.WARNING_MESSAGE
                )
            }
        }

        contextReferences.add(ref)
        updateContextTags()
        sessionManager.updatePendingContextRefs(contextReferences.toList())
        logger.info { "Added context reference: ${ref.type}:${ref.path}" }
    }

    /**
     * Replace @... prefix with short name in input after selecting context item
     * Finds the last "@" before caret and replaces it with @shortName
     * Extracts short name from displayName (text before parentheses)
     */
    private fun replaceContextPrefixInInput(displayName: String) {
        val text = promptEditor.text
        val caretPos = getPromptCaretOffset()
        val beforeCaret = text.substring(0, caretPos)

        val lastAt = beforeCaret.lastIndexOf('@')
        if (lastAt < 0) return

        // Replace everything typed from the last '@' up to caret.
        // This intentionally clears provider filters like "@file snake34.html" so we don't end up with
        // "@snake34.html  snake34.html" after selecting from submenu.
        val afterCaret = text.substring(caretPos)

        // Extract short name (before parentheses) for clean display in input
        // e.g. "snake03.html (snake03.html)" -> "snake03.html"
        val shortName = displayName.substringBefore(" (").trim()

        // Keep exactly one separator: add trailing space only if needed.
        val shouldAppendSpace = afterCaret.isEmpty() || !afterCaret.first().isWhitespace()
        val replacement = buildString {
            append("@")
            append(shortName)
            if (shouldAppendSpace) append(" ")
        }

        val newText = text.substring(0, lastAt) + replacement + afterCaret
        val newCaretPos = lastAt + replacement.length

        promptEditor.text = newText
        promptEditor.editor?.caretModel?.moveToOffset(newCaretPos)

        logger.info { "Replaced context prefix with: $replacement" }
    }

    /**
     * Update context tags display
     */
    private fun updateContextTags() {
        contextTagsPanel.removeAll()

        contextReferences.forEach { ref ->
            val tag = createContextTag(ref)
            contextTagsPanel.add(tag)
        }

        contextTagsPanel.isVisible = contextReferences.isNotEmpty()
        contextTagsPanel.revalidate()
        contextTagsPanel.repaint()
    }

    /**
     * Create visual tag for context reference
     *
     * Shows provider icon, display name, and remove button
     */
    private fun createContextTag(ref: ContextReference): JComponent {
        return JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(LCATheme.grayColor),
                LCATheme.paddedBorder(2, 6, 2, 6)
            )
            background = LCATheme.lightGrayColor

            // Get provider icon if this is a PROVIDER type
            val icon = if (ref.type == pl.jclab.refio.api.models.ContextType.PROVIDER) {
                val providerId = ref.metadata["providerId"] as? String
                providerId?.let {
                    ContextProviderRegistry.getProvider(it)?.description?.icon
                } ?: ""
            } else {
                // Default icons for legacy types
                when (ref.type) {
                    pl.jclab.refio.api.models.ContextType.FILE -> "📄"
                    pl.jclab.refio.api.models.ContextType.FOLDER -> "📁"
                    pl.jclab.refio.api.models.ContextType.SELECTION -> "✂️"
                    pl.jclab.refio.api.models.ContextType.OPEN -> "📂"
                    pl.jclab.refio.api.models.ContextType.DOCS -> "📚"
                    pl.jclab.refio.api.models.ContextType.RULES -> "📋"
                    pl.jclab.refio.api.models.ContextType.IMAGE -> "🖼️"
                    else -> ""
                }
            }

            // Add icon label if icon exists
            if (icon.isNotEmpty()) {
                add(JLabel("$icon ").apply {
                    font = font.deriveFont(Font.PLAIN, 11f)
                })
            }

            // Add display name
            add(JLabel(ref.displayName).apply {
                font = font.deriveFont(Font.PLAIN, 11f)
            })

            val sessionId = sessionManager.activeSession.value?.id
            if (sessionId != null && ref.type == pl.jclab.refio.api.models.ContextType.FILE) {
                val isPinned = pins[sessionId]?.containsKey(ref.path) == true
                add(JButton(if (isPinned) "Unpin" else "Pin").apply {
                    addActionListener {
                        if (sessionManager.activeSession.value?.id != sessionId) return@addActionListener
                        val files = pins.getOrPut(sessionId) { linkedMapOf() }
                        if (isPinned) files.remove(ref.path) else files[ref.path] = ref.displayName
                        updateContextTags()
                    }
                })
            }
            // Add remove button
            add(JButton("✕").apply {
                preferredSize = Dimension(16, 16)
                font = font.deriveFont(9f)
                border = LCATheme.emptyBorder()
                isContentAreaFilled = false

                addActionListener {
                    pins[sessionId]?.remove(ref.path)
                    contextReferences.remove(ref)
                    updateContextTags()
                    // Update SessionManager for live preview in ContextPanel
                    sessionManager.updatePendingContextRefs(contextReferences.toList())
                }
            })
        }
    }

    /**
     * Clear context references
     */
    fun clearContext() {
        contextReferences.clear()
        pins[sessionManager.activeSession.value?.id]?.forEach { (path, label) ->
            contextReferences.add(ContextReference.file(path, label))
        }
        updateContextTags()
        sessionManager.updatePendingContextRefs(contextReferences.toList())
    }

    /**
     * Get current context references
     */
    fun getContextReferences(): List<ContextReference> {
        return contextReferences.toList()
    }

    // ==================== CODE SNIPPETS METHODS ====================

    /**
     * Add a code snippet to the input panel.
     */
    fun addCodeSnippet(snippet: CodeSnippet) {
        logger.info { "Adding code snippet: ${snippet.displayName}" }
        snippetsContainer.addSnippet(snippet)
    }

    /**
     * Remove a code snippet by ID.
     */
    fun removeCodeSnippet(id: String) {
        logger.info { "Removing code snippet: $id" }
        snippetsContainer.removeSnippet(id)
    }

    /**
     * Clear all code snippets.
     */
    fun clearSnippets() {
        logger.info { "Clearing all code snippets" }
        snippetsContainer.clear()
    }

    /**
     * Get current code snippets.
     */
    fun getCodeSnippets(): List<CodeSnippet> {
        return snippetsContainer.getSnippets()
    }

    /**
     * Update UI based on operation state (running/idle)
     * Called when streaming starts/stops or any operation begins/ends
     */
    private fun updateOperationState(isRunning: Boolean) {
        if (isOperationRunning == isRunning) return

        isOperationRunning = isRunning
        inputBorderPanel.isLoading = isRunning

        if (isRunning) {
            // Operation started — prompt stays active for mid-execution input (Enter sends)
            sendButton.isVisible = false
            stopButton.isVisible = true

            // Keep prompt editor enabled for mid-execution messages
            setPromptEditorEnabled(true, LCATheme.editorBackground)

            // Disable mode/model selectors (can't change mid-execution)
            addContextButton.isEnabled = false
            modeSelector.isEnabled = false
            modelSelector.isEnabled = false

            logger.info { "Operation started - prompt stays active for mid-execution input" }
        } else {
            // Operation finished
            sendButton.text = "Send"
            sendButton.toolTipText = "Send prompt (Enter)"
            sendButton.isVisible = true
            stopButton.isVisible = false

            // Re-enable prompt input
            setPromptEditorEnabled(true, LCATheme.editorBackground)

            // Re-enable all controls
            addContextButton.isEnabled = true
            modeSelector.isEnabled = true
            modelSelector.isEnabled = true

            logger.info { "Operation finished - all controls enabled" }
        }

        revalidate()
        repaint()
    }

    /**
     * Handle Stop button click - cancel current operation
     * Works for all modes: CHAT (streaming), PLAN, AGENT
     */
    /**
     * Cancels the running operation, exactly as the composer's Stop button does. Exposed so the
     * "now running" bar shares one cancel path instead of duplicating it.
     */
    fun stopCurrentOperation() = handleStopOperation()

    /**
     * Narrow dock: the Send and Stop captions are dropped to their icons and the model dropdown
     * stops sizing itself to the longest model name, which is what pushed the composer wider than
     * the panel and produced a horizontal scrollbar.
     */
    fun setSendCompact(compact: Boolean) {
        val buttonWidth = if (compact) JBUI.scale(32) else JBUI.scale(90)
        val buttonHeight = JBUI.scale(28)

        sendButton.text = if (compact) "" else "Send"
        sendButton.minimumSize = Dimension(buttonWidth, buttonHeight)
        sendButton.preferredSize = Dimension(buttonWidth, buttonHeight)
        sendButton.maximumSize = Dimension(buttonWidth, buttonHeight)

        stopButton.text = if (compact) "" else "Stop"
        stopButton.minimumSize = Dimension(buttonWidth, buttonHeight)
        stopButton.preferredSize = Dimension(buttonWidth, buttonHeight)
        stopButton.maximumSize = Dimension(buttonWidth, buttonHeight)

        modelSelector.maximumSize = Dimension(
            if (compact) JBUI.scale(90) else JBUI.scale(220),
            buttonHeight
        )

        revalidate()
        repaint()
    }

    private fun handleStopOperation() {
        logger.info { "Stop button clicked - canceling operation" }

        // Set global cancellation flag FIRST (checked by adapters, executors, tools)
        globalMetrics.requestCancellation()

        cs.launch {
            try {
                val currentSession = sessionManager.activeSession.value

                if (currentSession != null) {
                    // Cancel streaming if in CHAT mode
                    sessionManager.cancelStreaming()

                    // Cancel orchestration/auto execution coroutine (if running)
                    sessionManager.cancelExecution()

                    // Stop step execution (cancels execution job and resets state)
                    stepExecutionService.stopExecution()
                    logger.info { "Step execution stopped" }

                    // Cancel task execution via embedded core (works for all modes)
                    try {
                        sessionManager.apiRouter.taskRouter.updateTask(
                            currentSession.id,
                            pl.jclab.refio.core.api.UpdateTaskRequest(
                                status = pl.jclab.refio.core.db.TaskStatus.CANCELED
                            )
                        )
                        logger.info { "Task execution canceled: ${currentSession.id}" }
                    } catch (e: Exception) {
                        logger.warn(e) { "Failed to cancel task via core (may already be complete)" }
                    }
                }

                logger.info { "Operation canceled successfully" }
                // UI will update automatically via globalMetrics.currentOperation listener
            } catch (e: Exception) {
                logger.error(e) { "Failed to cancel operation" }
                SwingUtilities.invokeLater {
                    JOptionPane.showMessageDialog(
                        this@PromptInputPanel,
                        "Failed to cancel operation: ${e.message}",
                        "Error",
                        JOptionPane.ERROR_MESSAGE
                    )
                }
            }
        }
    }

    /**
     * Show context menu with available providers and recently added files
     */
    private fun showContextMenu() {
        val popup = JPopupMenu()

        // 1. Add "Available Providers" section at the top
        popup.add(JLabel("Available Providers:")).apply {
            isEnabled = false
            font = font.deriveFont(font.style or Font.BOLD)
        }
        popup.addSeparator()

        // Add @selection if there's a selection
        try {
            ApplicationManager.getApplication().runReadAction {
                val editor = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).selectedTextEditor
                if (editor?.selectionModel?.hasSelection() == true) {
                    val selection = editor.selectionModel.selectedText ?: ""
                    val fileName = editor.virtualFile?.name ?: "unknown"
                    val menuItem = JMenuItem("✂️ @selection - Selected text from $fileName")
                    menuItem.addActionListener {
                        insertContextReference(ContextReference.selection(selection, fileName))
                    }
                    popup.add(menuItem)
                }
            }
        } catch (e: Exception) {
            logger.warn(e) { "Could not check for selection" }
        }

        // Add @rules
        val rulesItem = JMenuItem("📋 @rules - Project rules")
        rulesItem.addActionListener {
            insertContextReference(ContextReference.rules())
        }
        popup.add(rulesItem)

        // Add all registered context providers (excluding @recent since we show recently edited files separately)
        val allProviders = ContextProviderRegistry.getAllProviders()
        allProviders.sortedBy { it.description.title }
            .forEach { provider ->
                val desc = provider.description
                val icon = desc.icon?.ifEmpty { "" }
                val menuItem = JMenuItem("$icon @${desc.title} - ${desc.displayTitle}")

                menuItem.addActionListener {
                    when (desc.type) {
                        ProviderType.NORMAL -> {
                            // For NORMAL providers, add directly to context
                            val contextRef = ContextReference.provider(
                                providerId = desc.title,
                                query = "",
                                displayName = desc.displayTitle
                            )
                            insertContextReference(contextRef)
                        }

                        ProviderType.QUERY -> {
                            // For QUERY providers, show input dialog
                            val query = JOptionPane.showInputDialog(
                                this@PromptInputPanel,
                                "Enter query for ${desc.displayTitle}:",
                                desc.title,
                                JOptionPane.PLAIN_MESSAGE
                            )
                            if (query != null && query.isNotEmpty()) {
                                val contextRef = ContextReference.provider(
                                    providerId = desc.title,
                                    query = query,
                                    displayName = "${desc.displayTitle}: $query"
                                )
                                insertContextReference(contextRef)
                            }
                        }

                        ProviderType.SUBMENU -> {
                            // Insert provider into input and trigger native completion
                            // This provides consistent UX - all providers use native IntelliJ completion
                            SwingUtilities.invokeLater {
                                val currentText = promptEditor.text
                                val newText = if (currentText.isEmpty() || currentText.endsWith(" ")) {
                                    "${currentText}@${desc.title} "
                                } else {
                                    "${currentText} @${desc.title} "
                                }
                                promptEditor.text = newText
                                promptEditor.editor?.let { editor ->
                                    editor.caretModel.moveToOffset(newText.length)
                                    AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
                                }
                                promptEditor.requestFocus()
                            }
                        }
                    }
                }
                popup.add(menuItem)
            }

        popup.addSeparator()

        // 2. Get recently added files from context references
        val recentFiles = contextReferences.takeLast(5) // Show last 5 added files

        if (recentFiles.isNotEmpty()) {
            popup.add(JLabel("Recently added context:")).apply {
                isEnabled = false
            }
            popup.addSeparator()

            recentFiles.forEach { ref ->
                val menuItem = JMenuItem(ref.displayName)
                menuItem.addActionListener {
                    insertContextReference(ref)
                }
                popup.add(menuItem)
            }

            popup.addSeparator()
        }

        // Add recently opened files from IntelliJ history (last 10 edited files)
        try {
            val editorHistoryManager = com.intellij.openapi.fileEditor.impl.EditorHistoryManager.getInstance(project)
            // Reverse the list to get most recently opened files first, filter out invalid files
            val recentlyOpenedFiles = editorHistoryManager.fileList
                .asReversed()
                .filter { it.isValid && !it.isDirectory }
                .take(10)

            if (recentlyOpenedFiles.isNotEmpty()) {
                popup.add(JLabel("Recently edited files:")).apply {
                    isEnabled = false
                    font = font.deriveFont(font.style or Font.BOLD)
                }
                popup.addSeparator()

                recentlyOpenedFiles.forEach { vFile ->
                    val menuItem = JMenuItem(vFile.name)
                    menuItem.toolTipText = vFile.path
                    menuItem.addActionListener {
                        val ref = ContextReference.file(vFile.path, vFile.name)
                        insertContextReference(ref)
                    }
                    popup.add(menuItem)
                }

                popup.addSeparator()
            }
        } catch (e: Exception) {
            logger.warn(e) { "Could not get recently opened files" }
        }

        // Add "Add current file" option if there's an active editor
        try {
            val fileEditorManager = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project)
            val selectedFiles = fileEditorManager.selectedFiles
            if (selectedFiles.isNotEmpty()) {
                val currentFile = selectedFiles[0]
                val addCurrentItem = JMenuItem("Add current file: ${currentFile.name}")
                addCurrentItem.addActionListener {
                    val ref = ContextReference.file(currentFile.path, currentFile.name)
                    insertContextReference(ref)
                }
                popup.add(addCurrentItem)
            }
        } catch (e: Exception) {
            logger.warn(e) { "Could not get current file" }
        }

        // Show popup menu
        val addContextButton = this.components.find { it is JButton && (it).text == "+" } as? JButton
        addContextButton?.let { button ->
            // Calculate popup preferred size
            val popupSize = popup.preferredSize

            // Get button location on screen
            val buttonLocation = button.locationOnScreen
            val screenSize = Toolkit.getDefaultToolkit().screenSize

            // Calculate available space below and above the button
            val spaceBelow = screenSize.height - buttonLocation.y - button.height
            val spaceAbove = buttonLocation.y

            // Show popup above if there's not enough space below
            val yOffset = if (spaceBelow < popupSize.height && spaceAbove > popupSize.height) {
                -popupSize.height
            } else {
                button.height
            }

            popup.show(button, 0, yOffset)
        }
    }

    /**
     * Show more options menu with toggle buttons
     */
    fun dispose() {
        // Timer is lazy-initialized, so we can safely stop it (it will be created if not already)
        autocompleteTimer.stop()
        Disposer.dispose(editorShortcutsDisposable)
        cs.cancel()
        uninstallEnterActionHandlerIfLast()
    }

    private fun uninstallEnterActionHandlerIfLast() {
        if (LIVE_PANEL_COUNT.decrementAndGet() > 0) return
        if (ENTER_HANDLER_INSTALLED.compareAndSet(true, false)) {
            originalEnterHandler?.let {
                EditorActionManager.getInstance().setActionHandler(IdeActions.ACTION_EDITOR_ENTER, it)
            }
            originalEnterHandler = null
        }
        if (PASTE_HANDLER_INSTALLED.compareAndSet(true, false)) {
            originalPasteHandler?.let {
                EditorActionManager.getInstance().setActionHandler(IdeActions.ACTION_EDITOR_PASTE, it)
            }
            originalPasteHandler = null
        }
    }

    private fun extractInlineProviderContextRefs(
        text: String,
        promptForMissingQuery: Boolean
    ): List<ContextReference> {
        return PromptInputProcessor.extractInlineContextRefs(
            text = text,
            selectionResolver = ::extractSelectionContextRef,
            missingQueryPrompter = if (promptForMissingQuery) {
                { title, displayTitle ->
                    JOptionPane.showInputDialog(
                        this@PromptInputPanel,
                        "Enter query for $displayTitle:",
                        title,
                        JOptionPane.PLAIN_MESSAGE
                    )
                }
            } else null,
        )
    }

    private fun extractSelectionContextRef(): ContextReference? {
        return try {
            ApplicationManager.getApplication().runReadAction<ContextReference?> {
                val editor = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).selectedTextEditor
                val selection = editor?.selectionModel?.selectedText?.takeIf { it.isNotBlank() } ?: return@runReadAction null
                val fileName = editor.virtualFile?.name ?: "unknown"
                ContextReference.selection(selection, fileName)
            }
        } catch (e: Exception) {
            logger.warn(e) { "Failed to read editor selection for @selection" }
            null
        }
    }

    private fun mergeContextRefs(
        base: List<ContextReference>,
        extras: List<ContextReference>
    ): List<ContextReference> = PromptInputProcessor.mergeContextRefs(base, extras)
}

/**
 * Get human-readable display name for a model.
 * First tries to get the name from ModelDefinitions (provider + model name),
 * then falls back to dynamically generated display name.
 */
private fun getModelDisplayName(modelId: String, provider: String): String {
    // First, try to get the name from ModelDefinitions
    val definition = pl.jclab.refio.core.llm.ModelDefinitions.getDefinition(provider, modelId)
    if (definition != null) {
        // Use the provider name from definition + model name for consistent formatting
        val providerName = definition.provider.replaceFirstChar { it.uppercase() }
        return "$providerName - ${definition.name}"
    }

    // Fallback: dynamically generate display name for unknown models
    return when {
        // OpenAI models
        modelId == "gpt-4o" -> "OpenAI - GPT-4o"
        modelId == "gpt-4o-mini" -> "OpenAI - GPT-4o Mini"
        modelId == "gpt-4-turbo" -> "OpenAI - GPT-4 Turbo"
        modelId == "gpt-3.5-turbo" -> "OpenAI - GPT-3.5 Turbo"
        modelId.startsWith("o1") -> "OpenAI - $modelId"

        // Anthropic models
        modelId == "claude-sonnet-4-5" -> "Anthropic - Claude Sonnet 4.5"
        modelId == "claude-opus-4-5" -> "Anthropic - Claude Opus 4.5"
        modelId == "claude-sonnet-4-20250514" -> "Anthropic - Claude Sonnet 4 (20250514)"
        modelId == "claude-3-5-sonnet-20241022" -> "Anthropic - Claude 3.5 Sonnet"
        modelId == "claude-3-5-haiku" -> "Anthropic - Claude 3.5 Haiku"
        modelId.startsWith("claude-") -> "Anthropic - ${modelId.replace("-", " ").replaceFirstChar { it.uppercase() }}"

        // Google models
        modelId.startsWith("gemini") -> "Google - ${modelId.replaceFirstChar { it.uppercase() }}"

        // For other models, use a cleaned-up version of the ID
        else -> {
            // Remove version tags and common suffixes, then capitalize
            val cleaned = modelId
                .replace(Regex("-v[0-9.]+"), "") // Remove -v1.0
                .replace("-", " ")
                .split(" ")
                .joinToString(" ") { word ->
                    word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                }

            // Add provider prefix for clarity
            val providerName = provider.replaceFirstChar { it.uppercase() }
            "$providerName - $cleaned"
        }
    }
}

/**
 * Model item for dropdown
 */
data class ModelItem(
    val modelId: String, val displayName: String, val fullDisplayName: String, val provider: String
) {
    override fun toString(): String = displayName
}
