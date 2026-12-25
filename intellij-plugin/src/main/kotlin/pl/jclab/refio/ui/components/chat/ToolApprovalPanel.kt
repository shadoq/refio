package pl.jclab.refio.ui.components.chat

import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogBuilder
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import pl.jclab.refio.core.services.turn.ApprovalText
import pl.jclab.refio.core.services.turn.ProposedChange
import pl.jclab.refio.core.services.turn.ToolApprovalService
import pl.jclab.refio.core.services.turn.ToolApprovalService.ApprovalDecision
import pl.jclab.refio.core.services.turn.ToolApprovalService.ApprovalRequest
import pl.jclab.refio.core.tools.security.CommandPrefixPolicy
import pl.jclab.refio.ui.theme.LCATheme
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.Font
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * Inline panel displayed in ChatView when a tool requires user approval (ASK permission).
 * Shows tool name, arguments, and the action buttons: Approve, Trust, Reject, and for a terminal
 * command "Always allow" for the words it starts with in this project.
 */
class ToolApprovalPanel(
    private val approvalService: ToolApprovalService,
    private val project: Project? = null
) : JPanel(BorderLayout()) {

    private val contentPanel = JPanel(BorderLayout())
    private val toolNameLabel = JBLabel()
    /** The whole call, not a summary: what is cut off here would be approved unseen. */
    private val argumentsArea = JBTextArea().apply {
        isEditable = false
        lineWrap = true
        wrapStyleWord = false
        font = Font(Font.MONOSPACED, Font.PLAIN, font.size)
    }
    private val argumentsScroll = JBScrollPane(argumentsArea)
    private val buttonsPanel = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0))
    private val showDiffButton = JButton("Show diff")
    private val trustButton = JButton("Trust")
    private val prefixButton = JButton("Always allow here")

    private var currentRequest: ApprovalRequest? = null

    init {
        isVisible = false
        isOpaque = true
        background = JBColor(0xFFF8E1, 0x3E3522) // warm yellow tint
        border = BorderFactory.createCompoundBorder(
            LCATheme.customLineBorder(JBColor.ORANGE, 1),
            JBUI.Borders.empty(8, 12)
        )

        val headerLabel = JBLabel("Tool requires approval").apply {
            font = font.deriveFont(Font.BOLD)
            foreground = JBColor.ORANGE
        }

        toolNameLabel.font = toolNameLabel.font.deriveFont(Font.BOLD)

        val infoPanel = JPanel(BorderLayout(0, 4)).apply {
            isOpaque = false
            add(toolNameLabel, BorderLayout.NORTH)
            add(argumentsScroll, BorderLayout.CENTER)
        }

        val approveButton = JButton("Approve").apply {
            toolTipText = "Execute this tool once (will ask again next time)"
            addActionListener { resolve(ApprovalDecision.Approved) }
        }

        trustButton.apply {
            toolTipText = "Execute and remember for this session"
            addActionListener {
                val req = currentRequest ?: return@addActionListener
                // A terminal command is trusted by the words it starts with, a file call in its
                // folder only, the same as in the TUI and over ACP.
                resolve(pl.jclab.refio.core.services.turn.FolderTrustRule.sessionTrust(req.toolName, req.arguments, req.commandPrefix))
            }
        }

        prefixButton.apply {
            addActionListener {
                val prefix = currentRequest?.commandPrefix ?: return@addActionListener
                resolve(ApprovalDecision.ApprovedPrefix(prefix))
            }
        }

        val rejectButton = JButton("Reject").apply {
            toolTipText = "Do not execute — stops agent loop"
            foreground = JBColor.RED
            addActionListener { resolve(ApprovalDecision.Rejected()) }
        }

        showDiffButton.toolTipText = "Preview the proposed file change before deciding"
        showDiffButton.isVisible = false
        showDiffButton.addActionListener {
            currentRequest?.proposedChange?.let { showProposedChange(it) }
        }

        buttonsPanel.isOpaque = false
        buttonsPanel.add(approveButton)
        buttonsPanel.add(trustButton)
        buttonsPanel.add(prefixButton)
        buttonsPanel.add(rejectButton)
        buttonsPanel.add(showDiffButton)

        contentPanel.isOpaque = false
        contentPanel.add(headerLabel, BorderLayout.NORTH)
        contentPanel.add(infoPanel, BorderLayout.CENTER)
        contentPanel.add(buttonsPanel, BorderLayout.SOUTH)

        add(contentPanel, BorderLayout.CENTER)
    }

    fun showRequest(request: ApprovalRequest) {
        currentRequest = request
        toolNameLabel.text = "Tool: ${request.toolName}"
        argumentsArea.text = ApprovalText.arguments(request.arguments)
        argumentsArea.rows = argumentsArea.text.lines().sumOf { 1 + it.length / WRAP_ESTIMATE }.coerceIn(1, MAX_ARGUMENT_ROWS)
        argumentsArea.caretPosition = 0
        argumentsScroll.isVisible = request.arguments.isNotEmpty()
        showDiffButton.isVisible = request.proposedChange != null
        val command = request.toolName in CommandPrefixPolicy.COMMAND_TOOLS
        val prefix = request.commandPrefix?.let { CommandPrefixPolicy.display(it) }
        trustButton.isVisible = !command || prefix != null
        val path = request.arguments["path"] as? String
        trustButton.toolTipText = when {
            prefix != null -> "Execute and allow commands starting with \"$prefix\" for this session"
            path != null -> pl.jclab.refio.core.services.turn.FolderTrustRule.folderOf(path)
                ?.let { "Execute and allow ${request.toolName} in $it for this session" }
                ?: "Execute once: $path cannot become a folder rule"
            else -> "Execute and allow ${request.toolName} for this session"
        }
        prefixButton.isVisible = command && prefix != null
        prefixButton.text = "Always allow \"${prefix.orEmpty()}\" here"
        prefixButton.toolTipText = "Execute and never ask again about commands starting with \"${prefix.orEmpty()}\" in this project (Settings > Tools lists them)"
        isVisible = true
        revalidate()
        repaint()
    }

    /**
     * Open the proposed change BEFORE the user decides: native IntelliJ diff when both
     * contents are available, otherwise (large file, diff-only payload) a scrollable
     * text dialog with the unified diff.
     */
    private fun showProposedChange(change: ProposedChange) {
        val oldContent = change.oldContent
        val newContent = change.newContent
        if (project != null && oldContent != null && newContent != null) {
            val fileType = FileTypeManager.getInstance().getFileTypeByFileName(change.filePath)
            val contentFactory = DiffContentFactory.getInstance()
            val request = SimpleDiffRequest(
                "Proposed Change: ${change.filePath}",
                contentFactory.create(oldContent, fileType),
                contentFactory.create(newContent, fileType),
                "Current",
                "Proposed"
            )
            DiffManager.getInstance().showDiff(project, request)
        } else {
            showDiffTextDialog(change)
        }
    }

    private fun showDiffTextDialog(change: ProposedChange) {
        val textArea = javax.swing.JTextArea(ApprovalText.visible(change.unifiedDiff)).apply {
            isEditable = false
            font = Font(Font.MONOSPACED, Font.PLAIN, font.size)
        }
        val scrollPane = JBScrollPane(textArea).apply {
            preferredSize = JBUI.size(800, 500)
        }
        DialogBuilder().apply {
            setTitle("Proposed Change: ${change.filePath}")
            setCenterPanel(scrollPane)
            addOkAction()
        }.show()
    }

    fun hidePanel() {
        currentRequest = null
        isVisible = false
        revalidate()
        repaint()
    }

    private fun resolve(decision: ApprovalDecision) {
        val req = currentRequest ?: return
        hidePanel()
        approvalService.resolveApproval(req.requestId, decision)
    }

    private companion object {
        /** Rows shown without scrolling; a longer call scrolls inside the panel. */
        const val MAX_ARGUMENT_ROWS = 12

        /** Characters per row assumed when sizing the area; the text itself wraps to the real width. */
        const val WRAP_ESTIMATE = 80
    }
}
