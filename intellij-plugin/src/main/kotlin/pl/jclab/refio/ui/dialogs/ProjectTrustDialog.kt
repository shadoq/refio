package pl.jclab.refio.ui.dialogs

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import pl.jclab.refio.core.security.ProjectTrust
import pl.jclab.refio.core.security.ProjectTrustDecision
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.event.ActionEvent
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Asks whether the project's own commands may run: its hooks, `verify.command` and MCP servers
 * from `.refio/config.yaml`, and the build check after AGENT turns. Lists every command in full.
 *
 * Closing the dialog without a button answers nothing: the commands stay off and the question
 * comes back the next time Refio opens in the project.
 */
class ProjectTrustDialog(
    project: Project?,
    private val trust: ProjectTrust,
) : DialogWrapper(project) {

    /** The user's answer; null when the dialog was closed without one. */
    var decision: ProjectTrustDecision? = null
        private set

    private val sessionAction = object : DialogWrapperAction("Only for This Session") {
        override fun doAction(e: ActionEvent?) {
            decision = ProjectTrustDecision.TRUST_FOR_SESSION
            close(OK_EXIT_CODE)
        }
    }

    private val distrustAction = object : DialogWrapperAction("Do Not Trust") {
        override fun doAction(e: ActionEvent?) {
            decision = ProjectTrustDecision.DISTRUST
            close(OK_EXIT_CODE)
        }
    }

    init {
        title = "Trust This Project?"
        setOKButtonText("Trust This Project")
        init()
    }

    override fun createActions(): Array<Action> = arrayOf(okAction, sessionAction, distrustAction)

    override fun doOKAction() {
        decision = ProjectTrustDecision.TRUST
        super.doOKAction()
    }

    override fun createCenterPanel(): JComponent {
        val head = if (trust.changed) {
            "<html>This project's commands changed since you trusted it. Until you trust it again they do not run.</html>"
        } else {
            "<html>This project brings commands that run with your rights, without asking, once you trust it. " +
                "Until then they do not run.</html>"
        }
        val list = JBTextArea(trust.items.joinToString("\n"), 8, 70).apply {
            isEditable = false
            lineWrap = true
            wrapStyleWord = true
        }
        val foot = "<html>AGENTS.md, rules and skills of the project load either way. " +
            "Settings &gt; Advanced shows the answer and can forget it.</html>"
        return JPanel(BorderLayout(0, JBUI.scale(8))).apply {
            add(JBLabel(head), BorderLayout.NORTH)
            add(JBScrollPane(list).apply { preferredSize = Dimension(JBUI.scale(560), JBUI.scale(180)) }, BorderLayout.CENTER)
            add(JBLabel(foot), BorderLayout.SOUTH)
        }
    }
}
