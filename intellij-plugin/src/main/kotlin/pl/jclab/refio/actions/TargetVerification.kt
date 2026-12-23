package pl.jclab.refio.actions

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.process.ProcessAdapter
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.testframework.AbstractTestProxy
import com.intellij.execution.testframework.sm.runner.ui.SMTRunnerConsoleView
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Key
import com.intellij.openapi.wm.WindowManager
import com.intellij.psi.search.GlobalSearchScope
import pl.jclab.refio.services.session.SessionManager
import javax.swing.SwingUtilities

/** Matches only the test tree returned by this invocation's runner callback. */
internal class TargetVerification(
    private val session: String,
    private val name: String,
    private val url: String,
    private val module: String,
    private val source: String,
    private val settings: com.intellij.execution.RunnerAndConfigurationSettings
) {
    fun belongsTo(id: String?) = session == id

    fun run(project: Project) {
        if (!belongsTo(SessionManager.getInstance(project).activeSession.value?.id)) return
        if (project.getUserData(TARGET) !== this) return
        val message = "Run ${settings.name} in $module to check $name?"
        if (Messages.showYesNoDialog(project, message, "Verify Refio Fix", null) != Messages.YES) return
        if (!SessionManager.getInstance(project).apiRouter.agentRouter.checksTrusted()) {
            Messages.showInfoMessage(project, "Project commands are not trusted.", "Refio")
            return
        }
        val stamp = com.intellij.psi.util.PsiModificationTracker.getInstance(project).modificationCount
        val builder = ExecutionEnvironmentBuilder.create(DefaultRunExecutor.getRunExecutorInstance(), settings)
        val environment = builder.build { descriptor ->
            val process = descriptor?.processHandler
            fun report() {
                SwingUtilities.invokeLater {
                    if (project.isDisposed || project.getUserData(TARGET) !== this) return@invokeLater
                    // Gradle may install the test console inside a build view after startup.
                    val view = descriptor?.executionConsole
                    val console = (if (view is com.intellij.build.BuildView) view.consoleView else view)
                        as? SMTRunnerConsoleView
                    val leaf = console?.resultsViewer?.root?.allTests?.singleOrNull {
                        it.isLeaf && it.name == name && it.locationUrl == url
                    }
                    val result = when {
                        stamp != com.intellij.psi.util.PsiModificationTracker.getInstance(project).modificationCount ||
                            FileDocumentManager.getInstance().unsavedDocuments.isNotEmpty() -> "Out of date"
                        leaf == null || !matches(project, leaf) || leaf.isInterrupted || leaf.isInProgress -> "Unconfirmed"
                        leaf.isDefect -> "Failed"
                        leaf.isPassed -> "Passed"
                        else -> "Unconfirmed"
                    }
                    WindowManager.getInstance().getStatusBar(project)?.info = "Target $name - $result"
                }
            }
            if (process == null || process.isProcessTerminated) report()
            else process.addProcessListener(object : ProcessAdapter() {
                override fun processTerminated(event: ProcessEvent) = report()
            })
        }
        environment.runner.execute(environment)
    }

    private fun matches(project: Project, test: AbstractTestProxy): Boolean {
        val location = test.getLocation(project, GlobalSearchScope.projectScope(project)) ?: return false
        return location.module?.name == module && location.psiElement.containingFile?.virtualFile?.path == source
    }

    companion object {
        val TARGET = Key.create<TargetVerification>("refio.fix.target")
        fun capture(e: AnActionEvent, test: AbstractTestProxy): TargetVerification? {
            val project = e.project ?: return null
            if (!test.isLeaf) return null
            val url = test.locationUrl ?: return null
            val location = test.getLocation(project, GlobalSearchScope.projectScope(project)) ?: return null
            val module = location.module?.name ?: return null
            val source = location.psiElement.containingFile?.virtualFile?.path ?: return null
            val context = ConfigurationContext.getFromContext(e.dataContext)
            val candidate = context.configurationsFromContext.orEmpty().singleOrNull {
                it.sourceElement == location.psiElement
            } ?: return null
            val session = SessionManager.getInstance(project).activeSession.value?.id ?: return null
            return TargetVerification(session, test.name, url, module, source, candidate.configurationSettings)
        }
    }
}
