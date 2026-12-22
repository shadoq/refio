package pl.jclab.refio.services.trust

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.security.ProjectTrust
import pl.jclab.refio.core.security.ProjectTrustDecision
import pl.jclab.refio.core.security.ProjectTrustState
import pl.jclab.refio.services.core.CoreConnectionManager
import pl.jclab.refio.services.notification.NotificationService
import pl.jclab.refio.ui.dialogs.ProjectTrustDialog
import java.nio.file.Path
import java.nio.file.Paths

private val logger = dualLogger("ProjectTrustPrompt")

/**
 * Asks the user about the project's own commands in the IDE: the dialog when the project has no
 * answer yet (or its commands changed), a balloon when they stay off because the answer was no.
 */
object ProjectTrustPrompt {

    private const val NOTIFICATION_GROUP_ID = "Refio.Notifications"
    private const val TITLE = "Refio: project commands"

    fun projectRoot(project: Project): Path? = project.basePath?.let { Paths.get(it) }

    /** When the Refio tool window opens in [project]. Reads files, so call it off the EDT. */
    fun checkOnOpen(project: Project) {
        val root = projectRoot(project) ?: return
        val service = CoreConnectionManager.getInstance().projectTrustService
        val trust = service.resolve(root)
        service.storeProblem?.let { NotificationService.showError(project, TITLE, it) }
        when {
            trust.needsDecision -> ApplicationManager.getApplication().invokeLater({
                if (!project.isDisposed) review(project, root, trust)
            }, ModalityState.nonModal())
            trust.state == ProjectTrustState.UNTRUSTED && trust.skipped.isNotEmpty() -> notifySkipped(project, root, trust)
        }
    }

    /** Shows the dialog for [root] on the EDT and applies the answer. */
    fun review(project: Project?, root: Path, trust: ProjectTrust = CoreConnectionManager.getInstance().projectTrustService.resolve(root)) {
        if (trust.state == ProjectTrustState.NOT_NEEDED) {
            NotificationService.showInfo(project, TITLE, "This project brings no commands, so there is nothing to trust.")
            return
        }
        val dialog = ProjectTrustDialog(project, trust)
        dialog.show()
        val decision = dialog.decision
        if (decision == null) {
            if (trust.skipped.isNotEmpty()) notifySkipped(project, root, trust)
            return
        }
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val result = CoreConnectionManager.getInstance().decideProjectTrust(root, decision)
                NotificationService.showInfo(project, TITLE, describe(decision, result))
            } catch (e: IllegalStateException) {
                logger.warn { "Project trust answer not saved: ${e.message}" }
                NotificationService.showError(project, TITLE, e.message ?: "The answer could not be saved.")
            }
        }
    }

    private fun describe(decision: ProjectTrustDecision, trust: ProjectTrust): String = when (decision) {
        ProjectTrustDecision.TRUST -> "Project trusted: its commands run from the next turn."
        ProjectTrustDecision.TRUST_FOR_SESSION -> "Project trusted until the IDE closes: its commands run from the next turn."
        ProjectTrustDecision.DISTRUST -> "Project not trusted: ${trust.skipped.size} of its command(s) stay off."
    }

    /** A balloon saying what stays off, with a link back to the dialog. */
    private fun notifySkipped(project: Project?, root: Path, trust: ProjectTrust) {
        val content = "${trust.skipped.size} of this project's command(s) did not run because the project is not trusted " +
            "(hooks, verify.command, MCP servers or the build check)."
        NotificationGroupManager.getInstance()
            .getNotificationGroup(NOTIFICATION_GROUP_ID)
            .createNotification(TITLE, content, NotificationType.WARNING)
            .addAction(NotificationAction.createSimpleExpiring("Review…") { review(project, root) })
            .notify(project)
    }
}
