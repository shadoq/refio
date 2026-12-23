package pl.jclab.refio.ui.execution

import pl.jclab.refio.core.services.turn.TurnPause
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.ui.popup.IconButton
import com.intellij.openapi.util.Disposer
import com.intellij.ui.InplaceButton
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.panels.HorizontalLayout
import com.intellij.util.Alarm
import com.intellij.util.ui.AsyncProcessIcon
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import pl.jclab.refio.core.api.routers.LongTaskProgress
import pl.jclab.refio.core.services.turn.TurnStateSnapshot
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import javax.swing.JPanel
import javax.swing.JProgressBar

/**
 * Sticky bar shown above the chat transcript while a turn is running.
 *
 * Answers the three questions a waiting user has - which tool, which step, how long - and offers
 * the stop action without scrolling. Hidden whenever the engine is idle.
 */
class NowRunningBar(
    parent: Disposable,
    private val task: () -> String?,
    private val onStop: () -> Unit
) : JPanel(BorderLayout()), Disposable {

    private val spinner = AsyncProcessIcon("refio-now")
    private val stepLabel = JBLabel().apply { font = JBUI.Fonts.smallFont() }
    private val detailLabel = JBLabel().apply {
        font = JBUI.Fonts.create(Font.MONOSPACED, 11)
        foreground = JBColor.namedColor("Plugins.tagForeground", JBColor.GRAY)
    }
    private val roundLabel = JBLabel().apply {
        font = JBUI.Fonts.smallFont()
        foreground = UIUtil.getInactiveTextColor()
        border = JBUI.Borders.empty(0, 8, 4, 8)
        isVisible = false
    }
    private val elapsedLabel = JBLabel().apply {
        font = JBUI.Fonts.smallFont()
        foreground = UIUtil.getInactiveTextColor()
    }
    private val activityText = javax.swing.JTextArea(9, 36).apply { isEditable = false }
    private val activityPane = javax.swing.JScrollPane(activityText).apply { isVisible = false }
    private val activityButton = javax.swing.JToggleButton("Activity").apply {
        addActionListener { activityPane.isVisible = isSelected }
    }
    private var displayedPause: TurnPause? = null
    private val pauseButton = javax.swing.JButton("Pause").apply {
        addActionListener {
            displayedPause?.takeIf { it === TurnPause.current(task()) }?.toggle()
        }
    }
    private val stopButton = InplaceButton(
        IconButton("Stop", AllIcons.Actions.Suspend)
    ) { onStop() }
    private val progress = JProgressBar().apply {
        isIndeterminate = true
        preferredSize = Dimension(0, JBUI.scale(2))
        putClientProperty("JProgressBar.flatEnds", true)
    }

    private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)
    private var startedAt = 0L
    private var state: NowRunningState = NowRunningState.HIDDEN
    private var suppressed = false

    init {
        val row = JPanel(HorizontalLayout(JBUI.scale(6))).apply {
            isOpaque = false
            border = JBUI.Borders.empty(4, 8)
            add(spinner)
            add(stepLabel)
            add(detailLabel)
        }
        val trailing = JPanel(HorizontalLayout(JBUI.scale(6))).apply {
            isOpaque = false
            border = JBUI.Borders.empty(4, 8)
            add(elapsedLabel)
            add(activityButton)
            add(pauseButton)
            add(stopButton)
        }

        background = UIUtil.getPanelBackground()
        border = JBUI.Borders.customLineBottom(JBColor.border())
        add(row, BorderLayout.WEST)
        add(trailing, BorderLayout.EAST)
        add(JPanel(BorderLayout()).apply {
            isOpaque = false
            add(roundLabel, BorderLayout.NORTH)
            add(activityPane, BorderLayout.CENTER)
            add(progress, BorderLayout.SOUTH)
        }, BorderLayout.SOUTH)
        isVisible = false

        Disposer.register(parent, this)
    }

    /**
     * Hides the bar even while a turn runs, for the wide layout where the timeline column shows the
     * same thing. Two live progress indicators for one turn read as two turns.
     */
    fun setSuppressed(suppressed: Boolean) {
        if (this.suppressed == suppressed) return
        this.suppressed = suppressed
        isVisible = state.visible && !suppressed
        if (suppressed) spinner.suspend() else if (state.busy) spinner.resume()
    }

    /**
     * Applies a turn snapshot and the session's long task, if any. Safe to call on every emission;
     * only real changes touch the UI.
     */
    fun update(snapshot: TurnStateSnapshot, longTask: LongTaskProgress? = null) {
        val next = NowRunningState.from(snapshot, longTask)

        if (next.visible && !state.visible) {
            startedAt = System.currentTimeMillis()
            scheduleTick()
        }

        state = next

        if (!next.visible) {
            isVisible = false
            spinner.suspend()
            activityText.text = ""
            displayedPause = null
            alarm.cancelAllRequests()
            return
        }

        stepLabel.text = next.stepText
        detailLabel.text = next.detailText
        roundLabel.text = next.roundText
        roundLabel.toolTipText = next.roundText.ifEmpty { null }
        roundLabel.isVisible = next.roundText.isNotEmpty()
        progress.isIndeterminate = next.busy
        if (next.busy && !suppressed) spinner.resume() else spinner.suspend()
        spinner.isVisible = next.busy
        isVisible = !suppressed
    }

    /** Elapsed time is local wall clock, so it ticks even between engine emissions. */
    private fun scheduleTick() {
        if (alarm.isDisposed) return
        displayedPause = TurnPause.current(task())
        activityButton.isVisible = displayedPause != null
        if (activityButton.isSelected) {
            val text = displayedPause?.activity?.snapshot()?.joinToString("\n") {
                "#${it.id}  ${it.tool}  ${it.result}"
            }.orEmpty()
            if (activityText.text != text) activityText.text = text
        }
        pauseButton.isVisible = displayedPause != null
        pauseButton.text = when (displayedPause?.status) {
            TurnPause.State.PAUSED -> "Resume"
            TurnPause.State.REQUESTED -> "Cancel pause"
            else -> "Pause"
        }
        elapsedLabel.text = NowRunningState.formatElapsed(System.currentTimeMillis() - startedAt)
        alarm.addRequest({ if (state.visible) scheduleTick() }, TICK_MS)
    }

    override fun dispose() {
        alarm.cancelAllRequests()
        spinner.suspend()
    }

    private companion object {
        const val TICK_MS = 250
    }
}
