package pl.jclab.refio.ui.settings

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.ui.JBColor
import com.intellij.ui.ToolbarDecorator
import com.intellij.ui.components.JBPanel
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import pl.jclab.refio.core.api.CoreApiRouter
import pl.jclab.refio.core.api.ToolDefinitionInfo
import com.intellij.openapi.ui.DialogBuilder
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import pl.jclab.refio.core.services.CommandRuleSuggester
import pl.jclab.refio.core.tools.security.CommandPrefixPolicy
import pl.jclab.refio.core.tools.security.CommandRuleDefaults
import pl.jclab.refio.core.tools.security.CommandRule
import pl.jclab.refio.core.tools.security.RuleAction
import pl.jclab.refio.core.tools.security.UserCommandBlockRules
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.ui.theme.LCATheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.awt.*
import javax.swing.*
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.table.DefaultTableModel
import javax.swing.event.TableModelEvent

private val logger = dualLogger("ToolsSettingsPanel")

/**
 * Tools Settings Panel
 * Zarządza uprawnieniami narzędzi z automatycznym zapisywaniem do DB
 */
class ToolsSettingsPanel(
    private val onSettingChanged: (section: String, key: String, value: Any) -> Unit,
    private val coreApiClient: CoreApiRouter?
) : JBPanel<ToolsSettingsPanel>(BorderLayout()) {

    private lateinit var toolsTable: JBTable
    private val prefixListModel = DefaultListModel<String>()
    private var approvedPrefixes: List<List<String>> = emptyList()
    private lateinit var prefixList: JBList<String>
    private lateinit var blockRulesTable: JBTable
    private val blockRulesError = JBLabel().apply { foreground = JBColor.RED; isVisible = false }
    /** True while the block rule table is filled from the store, so filling it does not save it again. */
    private var isLoadingBlockRules = false
    private val allowRules = EditableRuleList(
        action = RuleAction.ALLOW,
        placeholder = "^make\\s+lint$" to "Read-only project check",
        settingKey = "command_allow_rules",
        save = { coreApiClient?.toolRouter?.setCommandAllowRules(it) },
    )
    private val askRules = EditableRuleList(
        action = RuleAction.ASK,
        placeholder = "^npm\\s+publish" to "Publishes a package",
        settingKey = "command_ask_rules",
        save = { coreApiClient?.toolRouter?.setCommandAskRules(it) },
    )
    private val coroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // Flaga blokująca auto-save podczas ładowania
    private var isLoadingPermissions = false

    init {
        val toolsTableComponent = createToolsTable()
        val prefixesComponent = createCommandPrefixesPanel()
        val blockRulesComponent = createBlockRulesPanel()
        val allowRulesComponent = allowRules.createPanel()
        val askRulesComponent = askRules.createPanel()

        val form = settingsForm {
            group("Tool permissions") {
                row {
                    cell(toolsTableComponent).align(Align.FILL).resizableColumn()
                }.resizableRow()
                    .rowComment("Per-mode access: On runs without asking, Ask requires approval, Off hides the tool")
            }
            group("Commands that run without asking in this project") {
                row {
                    cell(prefixesComponent).align(Align.FILL).resizableColumn()
                }.resizableRow()
                    .rowComment("A terminal command starting with one of these words runs without a prompt, unless it writes to a file with > or is blocked. In a chained line (&&, |, ;) every command must be approved; on Windows such a line always asks. Added with \"Always allow\" in the approval prompt.")
            }
            group("Your blocked commands") {
                row {
                    cell(blockRulesComponent).align(Align.FILL).resizableColumn()
                }.resizableRow()
                    .rowComment("A command matching one of these regular expressions is refused in every project, on top of the ${CommandRuleDefaults.BLOCK_RULES.size} built-in rules (rm -r, git reset --hard ...).")
                row { cell(blockRulesError) }
            }
            group("Commands that run without asking") {
                row {
                    cell(allowRulesComponent).align(Align.FILL).resizableColumn()
                }.resizableRow()
                    .rowComment("When a terminal tool is set to Ask, a command matching one of these regular expressions runs without a prompt, in every project, if every command of the line matches (on Windows a chained line always asks) and there is no redirection to a file, no \$ expansion, no option that runs a program (--pre, -exec ...) or writes a file (--output), no path outside the project.")
                row {
                    cell(allowRules.error)
                    button("Restore built-in list") { allowRules.restoreBuiltIn() }
                }
            }
            group("Commands that always ask") {
                row {
                    cell(askRulesComponent).align(Align.FILL).resizableColumn()
                }.resizableRow()
                    .rowComment("A command matching one of these regular expressions asks before it runs even when the terminal tool is set to On (sudo, ssh, docker, curl, git push ...).")
                row {
                    cell(askRules.error)
                    button("Restore built-in list") { askRules.restoreBuiltIn() }
                }
            }
        }

        add(settingsScrollPane(form), BorderLayout.CENTER)

        loadToolDefinitions()
        loadCommandRules()
    }

    private fun createToolsTable(): JComponent {
        val columnNames = arrayOf("Tool Name", "Description", "Plan Mode", "Agent Mode")

        toolsTable = JBTable(object : DefaultTableModel(columnNames, 0) {
            override fun isCellEditable(row: Int, column: Int): Boolean {
                return column == 2 || column == 3
            }

            override fun getColumnClass(column: Int): Class<*> {
                return String::class.java
            }
        }).apply {
            model.addTableModelListener { event ->
                if (event.type == TableModelEvent.UPDATE) {
                    val row = event.firstRow
                    val column = event.column

                    if (column == 2 || column == 3) {
                        onPermissionChanged(row)
                    }
                }
            }
        }

        val planModeColumn = toolsTable.columnModel.getColumn(2)
        val planModeCombo = JComboBox(arrayOf("On", "Ask", "Off"))
        planModeColumn.cellEditor = DefaultCellEditor(planModeCombo)

        val agentModeColumn = toolsTable.columnModel.getColumn(3)
        val agentModeCombo = JComboBox(arrayOf("On", "Ask", "Off"))
        agentModeColumn.cellEditor = DefaultCellEditor(agentModeCombo)

        // Minimums stay small enough that all four columns survive dock width; Description takes
        // whatever is left over when there is more room.
        toolsTable.autoResizeMode = JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS
        toolsTable.fitColumns(
            ColumnWidth(min = 70, preferred = 150),
            ColumnWidth(min = 70, preferred = 260),
            ColumnWidth(min = 46, preferred = 66, max = 110),
            ColumnWidth(min = 46, preferred = 66, max = 110)
        )
        toolsTable.showFullValueOnHover()

        val modeRenderer = object : DefaultTableCellRenderer() {
            override fun getTableCellRendererComponent(
                table: JTable?,
                value: Any?,
                isSelected: Boolean,
                hasFocus: Boolean,
                row: Int,
                column: Int
            ): Component {
                val component = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column)

                val displayValue = value?.toString()?.trim()?.lowercase()
                when (displayValue) {
                    "off" -> foreground = JBColor.RED
                    "ask" -> foreground = JBColor.ORANGE
                    "on" -> foreground = Color(0, 150, 0)
                }

                return component
            }
        }
        planModeColumn.cellRenderer = modeRenderer
        agentModeColumn.cellRenderer = modeRenderer

        toolsTable.setShowGrid(true)
        toolsTable.gridColor = JBColor.LIGHT_GRAY
        toolsTable.rowHeight = 28

        return JScrollPane(toolsTable).apply {
            border = LCATheme.customLineBorder(LCATheme.grayColor, 1)
            preferredSize = Dimension(0, JBUI.scale(250))
            minimumSize = Dimension(0, JBUI.scale(150))
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        }
    }

    private fun createCommandPrefixesPanel(): JComponent {
        prefixList = JBList(prefixListModel).apply {
            emptyText.text = "No command approved for this project"
        }
        return ToolbarDecorator.createDecorator(prefixList)
            .disableAddAction()
            .setRemoveAction { _ ->
                val chosen = prefixList.selectedIndices.toList().mapNotNull { index -> approvedPrefixes.getOrNull(index) }
                coroutineScope.launch {
                    try {
                        chosen.forEach { prefix -> coreApiClient?.toolRouter?.removeApprovedCommandPrefix(prefix) }
                    } catch (e: Exception) {
                        logger.error(e) { "Failed to remove an approved command prefix" }
                    }
                    loadCommandRules()
                }
            }
            .disableUpDownActions()
            .addExtraAction(object : DumbAwareAction("Suggest from History", null, AllIcons.Actions.Lightning) {
                override fun actionPerformed(e: AnActionEvent) = suggestFromHistory()
                override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
            })
            .createPanel()
            .apply { preferredSize = Dimension(0, JBUI.scale(140)) }
    }

    /** Lists the prefixes proposed from past approvals; only the ones the user ticks are saved. */
    private fun suggestFromHistory() {
        val router = coreApiClient ?: return
        coroutineScope.launch {
            val suggestions = try {
                router.toolRouter.suggestCommandPrefixes()
            } catch (e: Exception) {
                logger.error(e) { "Failed to propose command prefixes" }
                emptyList()
            }
            SwingUtilities.invokeLater { showSuggestions(router, suggestions) }
        }
    }

    private fun showSuggestions(router: CoreApiRouter, suggestions: List<CommandRuleSuggester.Suggestion>) {
        if (suggestions.isEmpty()) {
            JOptionPane.showMessageDialog(
                this,
                "Nothing to propose: no command was approved by you three times in the last 90 days that is not already allowed.",
                "Suggest from History",
                JOptionPane.INFORMATION_MESSAGE
            )
            return
        }
        val boxes = suggestions.map { s ->
            JCheckBox("${CommandPrefixPolicy.display(s.prefix)}   (approved ${s.count} times)").apply {
                toolTipText = s.examples.joinToString("<br>", prefix = "<html>", postfix = "</html>") { StringUtil.escapeXmlEntities(it) }
            }
        }
        val content = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(JBLabel("Tick the commands that may run without asking in this project:"))
            boxes.forEach { add(it) }
        }
        val exitCode = DialogBuilder(this).apply {
            setTitle("Suggest from History")
            setCenterPanel(JBScrollPane(content))
            addOkAction()
            addCancelAction()
        }.show()
        if (exitCode != DialogWrapper.OK_EXIT_CODE) return
        val picked = suggestions.filterIndexed { i, _ -> boxes[i].isSelected }
        coroutineScope.launch {
            try {
                picked.forEach { router.toolRouter.addApprovedCommandPrefix(it.prefix) }
            } catch (e: Exception) {
                logger.error(e) { "Failed to approve the picked command prefixes" }
            }
            loadCommandRules()
        }
    }

    private fun createBlockRulesPanel(): JComponent {
        val columns = arrayOf("Pattern (regex)", "Description")
        blockRulesTable = JBTable(object : DefaultTableModel(columns, 0) {
            override fun isCellEditable(row: Int, column: Int): Boolean = true
        }).apply {
            rowHeight = 26
            setShowGrid(true)
            gridColor = JBColor.LIGHT_GRAY
            model.addTableModelListener { if (!isLoadingBlockRules) saveBlockRules() }
        }
        blockRulesTable.autoResizeMode = JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS
        blockRulesTable.fitColumns(
            ColumnWidth(min = 80, preferred = 240),
            ColumnWidth(min = 70, preferred = 200)
        )
        blockRulesTable.showFullValueOnHover()

        return ToolbarDecorator.createDecorator(blockRulesTable)
            .setAddAction {
                val model = blockRulesTable.model as DefaultTableModel
                model.addRow(arrayOf("^command_to_block\\b", "Why it is blocked"))
                blockRulesTable.changeSelection(model.rowCount - 1, 0, false, false)
            }
            .setRemoveAction {
                val model = blockRulesTable.model as DefaultTableModel
                blockRulesTable.selectedRows.sortedDescending().forEach { row ->
                    if (row in 0 until model.rowCount) model.removeRow(row)
                }
            }
            .disableUpDownActions()
            .createPanel()
            .apply { preferredSize = Dimension(0, JBUI.scale(160)) }
    }

    /**
     * Saves the table as the user's BLOCK rules. A row whose pattern is not a valid, safe regular
     * expression stops the save and is named; nothing is saved until every row is valid.
     */
    private fun saveBlockRules() {
        val model = blockRulesTable.model as DefaultTableModel
        val rows = (0 until model.rowCount).map { row ->
            (model.getValueAt(row, 0)?.toString().orEmpty()) to (model.getValueAt(row, 1)?.toString().orEmpty())
        }
        val problem = rows.withIndex().firstNotNullOfOrNull { (i, row) ->
            UserCommandBlockRules.problemWith(row.first)?.let { "Row ${i + 1}: $it Not saved." }
        }
        blockRulesError.text = problem.orEmpty()
        blockRulesError.isVisible = problem != null
        if (problem != null) return
        val rules = rows.map { (pattern, description) -> UserCommandBlockRules.rule(pattern, description) }
        coroutineScope.launch {
            try {
                coreApiClient?.toolRouter?.setUserCommandBlockRules(rules)
                SwingUtilities.invokeLater { onSettingChanged("tools", "command_block_rules", rules.size) }
            } catch (e: Exception) {
                logger.error(e) { "Failed to save the user's command block rules" }
                SwingUtilities.invokeLater {
                    blockRulesError.text = "Could not save: ${e.message}"
                    blockRulesError.isVisible = true
                }
            }
        }
    }

    /** Reads the approved prefixes of this project and the user's BLOCK rules into the two lists. */
    private fun loadCommandRules() {
        val router = coreApiClient ?: return
        coroutineScope.launch {
            try {
                val prefixes = router.toolRouter.approvedCommandPrefixes()
                val blockRules = router.toolRouter.userCommandBlockRules()
                val allow = router.toolRouter.commandAllowRules()
                val ask = router.toolRouter.commandAskRules()
                SwingUtilities.invokeLater {
                    approvedPrefixes = prefixes
                    prefixListModel.clear()
                    prefixes.forEach { prefixListModel.addElement(CommandPrefixPolicy.display(it)) }
                    isLoadingBlockRules = true
                    try {
                        val model = blockRulesTable.model as DefaultTableModel
                        model.rowCount = 0
                        blockRules.forEach { model.addRow(arrayOf(it.pattern, it.description)) }
                    } finally {
                        isLoadingBlockRules = false
                    }
                    allowRules.show(allow)
                    askRules.show(ask)
                }
            } catch (e: Exception) {
                logger.error(e) { "Failed to load the command rules" }
            }
        }
    }

    /**
     * A table of the ALLOW or ASK command rules. It shows the rules in force (the built-in list
     * until the first edit); every edit saves the whole table as the user's list, and "Restore
     * built-in list" forgets it.
     */
    private inner class EditableRuleList(
        private val action: RuleAction,
        private val placeholder: Pair<String, String>,
        private val settingKey: String,
        private val save: (List<CommandRule>?) -> Unit,
    ) {
        val error = JBLabel().apply { foreground = JBColor.RED; isVisible = false }
        private var loading = false
        private val table = JBTable(object : DefaultTableModel(arrayOf("Pattern (regex)", "Description"), 0) {
            override fun isCellEditable(row: Int, column: Int): Boolean = true
        }).apply {
            rowHeight = 26
            setShowGrid(true)
            gridColor = JBColor.LIGHT_GRAY
            model.addTableModelListener { if (!loading) saveTable() }
        }

        fun createPanel(): JComponent {
            table.autoResizeMode = JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS
            table.fitColumns(ColumnWidth(min = 80, preferred = 240), ColumnWidth(min = 70, preferred = 200))
            table.showFullValueOnHover()
            return ToolbarDecorator.createDecorator(table)
                .setAddAction {
                    val model = table.model as DefaultTableModel
                    model.addRow(arrayOf(placeholder.first, placeholder.second))
                    table.changeSelection(model.rowCount - 1, 0, false, false)
                }
                .setRemoveAction {
                    val model = table.model as DefaultTableModel
                    table.selectedRows.sortedDescending().forEach { row -> if (row in 0 until model.rowCount) model.removeRow(row) }
                }
                .disableUpDownActions()
                .createPanel()
                .apply { preferredSize = Dimension(0, JBUI.scale(160)) }
        }

        fun show(rules: List<CommandRule>) {
            loading = true
            try {
                val model = table.model as DefaultTableModel
                model.rowCount = 0
                rules.forEach { model.addRow(arrayOf(it.pattern, it.description)) }
            } finally {
                loading = false
            }
        }

        fun restoreBuiltIn() = store(null)

        private fun saveTable() {
            val model = table.model as DefaultTableModel
            val rows = (0 until model.rowCount).map { row ->
                (model.getValueAt(row, 0)?.toString().orEmpty()) to (model.getValueAt(row, 1)?.toString().orEmpty())
            }
            val problem = rows.withIndex().firstNotNullOfOrNull { (i, row) ->
                UserCommandBlockRules.problemWith(row.first)?.let { "Row ${i + 1}: $it Not saved." }
            }
            error.text = problem.orEmpty()
            error.isVisible = problem != null
            if (problem != null) return
            store(rows.map { (pattern, description) -> UserCommandBlockRules.rule(pattern, description, action) })
        }

        private fun store(rules: List<CommandRule>?) {
            coroutineScope.launch {
                try {
                    save(rules)
                    val inForce = if (action == RuleAction.ALLOW) coreApiClient?.toolRouter?.commandAllowRules()
                    else coreApiClient?.toolRouter?.commandAskRules()
                    SwingUtilities.invokeLater {
                        if (rules == null && inForce != null) show(inForce)
                        onSettingChanged("tools", settingKey, inForce?.size ?: 0)
                    }
                } catch (e: Exception) {
                    logger.error(e) { "Failed to save the command $action rules" }
                    SwingUtilities.invokeLater {
                        error.text = "Could not save: ${e.message}"
                        error.isVisible = true
                    }
                }
            }
        }
    }

    private fun loadToolDefinitions() {
        if (coreApiClient == null) {
            logger.warn { "CoreApiClient not available – tools table will be empty" }
            return
        }

        coroutineScope.launch {
            try {
                val definitions = coreApiClient.toolRouter.getAvailableToolDefinitions()
                SwingUtilities.invokeLater {
                    populateTableFromBackend(definitions)
                    loadToolPermissions()
                }
            } catch (e: Exception) {
                logger.warn(e) { "Failed to load tool definitions from backend" }
            }
        }
    }

    private fun populateTableFromBackend(definitions: List<ToolDefinitionInfo>) {
        val tableModel = toolsTable.model as DefaultTableModel
        tableModel.rowCount = 0

        definitions.forEach { tool ->
            tableModel.addRow(arrayOf(
                toDisplayToolName(tool.name),
                tool.description,
                normalizePermissionValue(tool.defaultPlanMode),
                normalizePermissionValue(tool.defaultAgentMode)
            ))
        }
    }

    private fun loadToolPermissions() {
        if (coreApiClient == null) {
            logger.warn { "CoreApiClient not available, using defaults" }
            return
        }

        coroutineScope.launch {
            try {
                logger.info { "Loading tool permissions from backend" }

                val response = coreApiClient.toolRouter.getToolPermissions(null)
                val permissions = response.tools.associate { tool ->
                    tool.toolName to (tool.planMode to tool.agentMode)
                }

                applyPermissions(permissions)
            } catch (e: Exception) {
                logger.error(e) { "Failed to load tool permissions" }
            }
        }
    }

    private fun applyPermissions(permissions: Map<String, Pair<String, String>>) {
        SwingUtilities.invokeLater {
            isLoadingPermissions = true
            try {
                val tableModel = toolsTable.model as DefaultTableModel

                for (row in 0 until tableModel.rowCount) {
                    val displayToolName = tableModel.getValueAt(row, 0) as String
                    val toolName = toInternalToolName(displayToolName)
                    val (planMode, agentMode) = permissions[toolName] ?: continue

                    val normalizedPlanMode = normalizePermissionValue(planMode)
                    val normalizedAgentMode = normalizePermissionValue(agentMode)

                    tableModel.setValueAt(normalizedPlanMode, row, 2)
                    tableModel.setValueAt(normalizedAgentMode, row, 3)
                }
            } finally {
                isLoadingPermissions = false
            }
        }
    }

    private fun onPermissionChanged(row: Int) {
        if (isLoadingPermissions) {
            logger.debug { "Ignoring permission change during loading (row=$row)" }
            return
        }

        val tableModel = toolsTable.model as DefaultTableModel
        val displayToolName = tableModel.getValueAt(row, 0) as String
        val toolName = toInternalToolName(displayToolName)
        val planMode = tableModel.getValueAt(row, 2) as String
        val agentMode = tableModel.getValueAt(row, 3) as String

        logger.debug { "Permission changed: $toolName -> plan=$planMode, agent=$agentMode" }

        coroutineScope.launch {
            try {
                coreApiClient?.toolRouter?.setToolPermission(
                    toolName = toolName,
                    request = pl.jclab.refio.core.models.api.SetToolPermissionRequest(
                        planMode = planMode.uppercase(),
                        agentMode = agentMode.uppercase()
                    )
                )

                logger.info { "Saved permission for $toolName" }

                SwingUtilities.invokeLater {
                    onSettingChanged("tools", "permission_$toolName", "$planMode,$agentMode")
                }
            } catch (e: Exception) {
                logger.error(e) { "Failed to save permission for $toolName" }

                SwingUtilities.invokeLater {
                    JOptionPane.showMessageDialog(
                        this@ToolsSettingsPanel,
                        "Nie udało się zapisać ustawienia: ${e.message}",
                        "Błąd",
                        JOptionPane.ERROR_MESSAGE
                    )

                    loadToolPermissions()
                }
            }
        }
    }

    /**
     * Reload ustawień (wywoływane przy "Reset to Defaults")
     */
    fun reload() {
        logger.info { "Reloading tool permissions" }
        loadToolDefinitions()
        loadCommandRules()
    }

    private fun toDisplayToolName(internalToolName: String): String {
        return if (internalToolName == "invoke_subagent") "subagent" else internalToolName
    }

    private fun toInternalToolName(displayToolName: String): String {
        return if (displayToolName == "subagent") "invoke_subagent" else displayToolName
    }

    private fun normalizePermissionValue(value: String?): String {
        val normalized = value?.trim()?.uppercase() ?: return "Off"
        return when (normalized) {
            "ON" -> "On"
            "ASK" -> "Ask"
            "OFF" -> "Off"
            else -> {
                logger.warn { "Unknown permission value: $value, defaulting to Off" }
                "Off"
            }
        }
    }

    fun dispose() {
        coroutineScope.cancel()
    }
}
