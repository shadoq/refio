package pl.jclab.refio.actions

import com.intellij.debugger.DebuggerManagerEx
import com.intellij.debugger.engine.SuspendContextImpl
import com.intellij.debugger.engine.events.DebuggerContextCommandImpl
import com.intellij.execution.process.OSProcessHandler
import com.intellij.openapi.actionSystem.*
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Key
import com.sun.jdi.*
import javax.swing.SwingUtilities

internal data class DebugObservation(val method: String, val line: Int, val values: Map<String, String>) {
    fun compare(previous: DebugObservation?): String = buildString {
        appendLine("$method  line $line")
        if (previous != null && previous.method != method) appendLine("Different frame. No comparison.")
        val before = previous?.takeIf { it.method == method }
        for ((key, value) in values) {
            val old = before?.values?.get(key)
            appendLine("$key = $value" + if (old != null && old != value) "  (was $old)" else "")
        }
        before?.values?.keys?.minus(values.keys)?.forEach { appendLine("$it unavailable") }
        if (values.isEmpty()) appendLine("No visible numeric or boolean locals")
    }

    companion object {
        private val secret = Regex("(?i)secret|token|key|password|passcode|pwd|pin|auth|credential|card|ssn")
        fun capture(frame: StackFrame): DebugObservation {
            val location = frame.location()
            val locals = frame.visibleVariables().filter {
                !secret.containsMatchIn(it.name()) && it.signature() in setOf("Z", "B", "S", "I", "J", "F", "D")
            }.take(12)
            val values = frame.getValues(locals).mapNotNull { (variable, value) ->
                val number = when (value) {
                    is BooleanValue -> value.value().toString()
                    is FloatValue -> value.value().toString()
                    is DoubleValue -> value.value().toString()
                    is PrimitiveValue -> value.longValue().toString()
                    else -> return@mapNotNull null
                }
                "${variable.name()}: ${variable.typeName()}" to number
            }.toMap()
            return DebugObservation(location.declaringType().name() + "." + location.method().name() +
                location.method().signature(), location.lineNumber(), values)
        }
    }
}

class DebugObservationAction : AnAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val ctx = e.project?.let { DebuggerManagerEx.getInstanceEx(it).context }
        e.presentation.isEnabledAndVisible = ctx?.debuggerSession?.isPaused == true &&
            ctx.debugProcess?.processHandler is OSProcessHandler
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val manager = DebuggerManagerEx.getInstanceEx(project)
        val ctx = manager.context
        val process = ctx.debugProcess ?: return
        if (process.processHandler !is OSProcessHandler || ctx.debuggerSession?.isPaused != true) return
        // Both arguments spelled out: leaving the thread to its default calls a constructor that
        // 2024.2 and 2024.3 do not have.
        process.managerThread.schedule(object : DebuggerContextCommandImpl(ctx, null) {
            override fun threadAction(suspendContext: SuspendContextImpl) {
                val observation = try {
                    DebugObservation.capture(ctx.frameProxy?.stackFrame ?: return)
                } catch (_: Exception) { null }
                SwingUtilities.invokeLater {
                    if (project.isDisposed || manager.context !== ctx || ctx.debuggerSession?.isPaused != true) return@invokeLater
                    if (observation == null) {
                        Messages.showInfoMessage(project, "Local variables are unavailable for this frame.", "Refio Debugger")
                        return@invokeLater
                    }
                    val previous = process.getUserData(BASELINE)
                    val choice = Messages.showDialog(project, observation.compare(previous),
                        "Refio Debugger", arrayOf("Save as A", "Clear A", "Close"), 2, null)
                    if (choice == 0) process.putUserData(BASELINE, observation)
                    if (choice == 1) process.putUserData(BASELINE, null)
                }
            }
        })
    }

    companion object {
        private val BASELINE = Key.create<DebugObservation>("refio.debug.baseline")
    }
}
