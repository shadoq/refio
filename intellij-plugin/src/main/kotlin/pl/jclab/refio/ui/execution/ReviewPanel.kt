package pl.jclab.refio.ui.execution

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.ScrollType
import com.intellij.openapi.editor.markup.*
import com.intellij.openapi.fileEditor.*
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.JBUI
import com.intellij.xml.util.XmlStringUtil
import pl.jclab.refio.actions.TargetVerification
import pl.jclab.refio.core.services.turn.ApprovalText
import pl.jclab.refio.core.services.turn.ReviewSession
import pl.jclab.refio.core.services.turn.TurnPause
import pl.jclab.refio.core.tools.PathSandbox
import pl.jclab.refio.ui.theme.LCATheme
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import com.intellij.openapi.editor.impl.TrailingSpacesStripper
import java.nio.file.*
import javax.swing.*
import javax.swing.text.DefaultStyledDocument
import javax.swing.text.SimpleAttributeSet
import javax.swing.text.StyleConstants

/**
 * The agent's saved edits, one at a time, shown in the transcript under its last answer.
 *
 * Accept keeps an edit and takes it off the list, Reject puts the previous text back. While
 * [setReviewing] is off nothing subscribes to the edits, so no file text is kept for them either.
 */
class ReviewPanel(
    private val project: Project,
    private val active: () -> String?,
    private val verify: (String) -> Unit,
    private val ask: (String) -> Unit,
    /** Called when the height changes; `true` when the panel has just appeared. */
    private val onResized: (Boolean) -> Unit
) : JPanel(BorderLayout(0, JBUI.scale(6))) {
    private val title = JBLabel().apply { font = LCATheme.smallBoldFont }
    private val previous = ActionLink("Previous") { move(-1) }
    private val next = ActionLink("Next") { move(1) }
    private val fileLink = ActionLink("") { visit(null) }
    private val counts = SimpleColoredComponent().apply { isOpaque = false }
    private val notice = JBLabel().apply {
        font = LCATheme.smallFont
        foreground = LCATheme.warningColor
        isVisible = false
    }
    // Long code lines scroll sideways: wrapped, they would no longer line up with their sign.
    private val diff = object : JTextPane() {
        override fun getScrollableTracksViewportWidth() = (parent?.width ?: 0) >= ui.getPreferredSize(this).width
    }.apply {
        isEditable = false
        font = LCATheme.monoFont
        background = LCATheme.editorBackground
        border = JBUI.Borders.empty(4, 6)
    }
    private val diffScroll = JBScrollPane(diff).apply { border = LCATheme.customLineBorder(LCATheme.subtleSeparatorColor, 1) }
    private val accept = JButton("Accept").apply { toolTipText = "Keep this edit and take it off the list" }
    private val reject = JButton("Reject").apply { toolTipText = "Put the previous text back in the file" }
    private val askLink = ActionLink("Ask Refio") { askAboutEdit() }
    private val rerun = ActionLink("Verify test") {
        project.getUserData(TargetVerification.TARGET)?.run(project)
    }
    private val editRow = JPanel(BorderLayout(JBUI.scale(8), 0))
    private val decisionRow = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0))
    private var reviewing = false
    private var task: String? = null
    private var index = 0
    private var dirty = false
    private var entries = emptyList<Pair<ReviewSession.File, Int>>()
    private var marker: RangeHighlighter? = null
    private val timer = Timer(400) { refresh() }

    init {
        isVisible = false
        background = LCATheme.toolBubbleBackground
        border = JBUI.Borders.compound(
            JBUI.Borders.customLine(LCATheme.subtleSeparatorColor, 1, 0, 1, 0),
            JBUI.Borders.empty(6, 8)
        )

        // Every row is a fixed line of its own: a row that wrapped would lose the buttons that
        // did not fit, because its height is set before its width is known.
        next.border = JBUI.Borders.emptyLeft(10)
        rerun.border = JBUI.Borders.emptyLeft(10)
        val steps = JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)).apply {
            isOpaque = false
            add(previous)
            add(next)
        }
        val titleRow = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(title, BorderLayout.CENTER)
            add(steps, BorderLayout.EAST)
        }
        editRow.isOpaque = false
        editRow.add(fileLink, BorderLayout.CENTER)
        editRow.add(counts, BorderLayout.EAST)
        add(JPanel(BorderLayout(0, JBUI.scale(2))).apply {
            isOpaque = false
            add(titleRow, BorderLayout.NORTH)
            add(editRow, BorderLayout.CENTER)
            add(notice, BorderLayout.SOUTH)
        }, BorderLayout.NORTH)
        add(diffScroll, BorderLayout.CENTER)
        decisionRow.isOpaque = false
        decisionRow.add(accept)
        decisionRow.add(reject)
        add(JPanel(BorderLayout(0, JBUI.scale(4))).apply {
            isOpaque = false
            add(decisionRow, BorderLayout.NORTH)
            add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                isOpaque = false
                add(askLink)
                add(rerun)
            }, BorderLayout.CENTER)
        }, BorderLayout.SOUTH)

        accept.addActionListener { visit(false) }
        reject.addActionListener { visit(true) }
        refresh()
        timer.start()
    }

    /** Never asks for width: a child wider than the viewport would push the whole transcript out of view. */
    override fun getPreferredSize() = Dimension(0, super.getPreferredSize().height)

    fun setReviewing(on: Boolean) {
        if (reviewing == on) return
        reviewing = on
        refresh()
    }

    private fun askAboutEdit() {
        val (file, n) = entries.getOrNull(index) ?: return
        if (task != active()) return
        ask("Review this change in ${file.path}\n" + ReviewDiff.lines(file.ranges[n]).joinToString("\n"))
    }

    private fun move(delta: Int) {
        if (entries.isEmpty()) return
        index = Math.floorMod(index + delta, entries.size)
        render()
        visit(null)
    }

    private fun busy(id: String?) = TurnPause.current(id) != null ||
        pl.jclab.refio.services.session.SessionManager.getInstance(project).isGenerating.value

    private fun refresh() {
        val id = active()
        val watched = id?.takeIf { reviewing }
        if (task != watched) {
            task?.let { ReviewSession.release(it) }
            task = watched
            dirty = false
            index = 0
            entries = emptyList()
            render()
        }
        val files = watched?.let { ReviewSession.observe(it).pending() }.orEmpty()
        val latest = files.flatMap { file -> file.ranges.indices.map { file to it } }
        if (latest != entries) {
            entries = latest
            index = index.coerceIn(0, (entries.size - 1).coerceAtLeast(0))
            render()
        }
        val canVerify = project.getUserData(TargetVerification.TARGET)?.belongsTo(id) == true
        if (rerun.isVisible != canVerify) {
            rerun.isVisible = canVerify
            render()
        }
        // The edits follow the finished answer; during a turn they would sit under half of it.
        val show = (entries.isNotEmpty() || canVerify) && !busy(id)
        if (isVisible != show) {
            isVisible = show
            onResized(show)
        }
    }

    private fun render() {
        marker?.dispose()
        marker = null
        notice.isVisible = false
        val entry = entries.getOrNull(index)
        for (part in listOf(editRow, diffScroll, decisionRow, askLink)) part.isVisible = entry != null
        previous.isVisible = entries.size > 1
        next.isVisible = entries.size > 1
        title.text = if (entry == null) "Verify the fix" else "Review edits: ${index + 1} of ${entries.size}"
        if (entry != null) {
            val (file, n) = entry
            val hunk = file.ranges[n]
            showFileName(fileLink, file.path)
            counts.clear()
            counts.append("+${ReviewDiff.count(hunk.inserted)}", colored(LCATheme.successColor))
            counts.append(" -${ReviewDiff.count(hunk.removed)}", colored(LCATheme.errorColor))
            showDiff(ReviewDiff.lines(hunk))
        }
        if (isVisible) onResized(false)
    }

    private fun colored(color: Color) = SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, color)

    private fun showDiff(lines: List<ReviewDiff.Line>) {
        val document = DefaultStyledDocument()
        lines.forEachIndexed { i, line ->
            val style = SimpleAttributeSet()
            StyleConstants.setForeground(style, when (line.kind) {
                ReviewDiff.Kind.REMOVED -> LCATheme.errorColor
                ReviewDiff.Kind.ADDED -> LCATheme.successColor
                ReviewDiff.Kind.NOTE -> LCATheme.descriptionForeground
            })
            document.insertString(document.length, (if (i == 0) "" else "\n") + line, style)
        }
        diff.document = document
        diff.caretPosition = 0
        val rows = lines.size.coerceIn(1, MAX_ROWS)
        val scrollBar = diffScroll.horizontalScrollBar.preferredSize.height
        diffScroll.preferredSize =
            Dimension(0, rows * diff.getFontMetrics(diff.font).height + JBUI.scale(10) + scrollBar)
    }

    private fun showNotice(text: String) {
        notice.text = text
        notice.toolTipText = text
        notice.isVisible = true
        onResized(false)
    }

    private fun visit(revert: Boolean?) {
        val id = task ?: return
        if (id != active() || (revert != null && busy(id))) return
        val (file, n) = entries.getOrNull(index) ?: return
        val hunk = file.ranges[n]
        val root = project.basePath ?: return
        val applied = runCatching {
            val path = PathSandbox(Path.of(root)).resolve(file.path)
            val vf = LocalFileSystem.getInstance().findFileByNioFile(path) ?: return@runCatching false
            val docs = FileDocumentManager.getInstance()
            val doc = docs.getDocument(vf) ?: return@runCatching false
            val expected = file.expected.replace("\r\n", "\n")
            val start = file.expected.substring(0, hunk.start).replace("\r\n", "\n").length
            val end = start + hunk.inserted.replace("\r\n", "\n").length
            fun matches() = !docs.isDocumentUnsaved(doc) && doc.text == expected &&
                Files.size(path) <= 1024000 && Files.readString(path) == file.expected
            if (!matches()) return@runCatching false
            val editor = FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, vf, start), true)
                ?: return@runCatching false
            editor.scrollingModel.scrollToCaret(ScrollType.CENTER)
            if (revert == null) {
                marker?.dispose()
                marker = editor.markupModel.addRangeHighlighter(start, end, HighlighterLayer.SELECTION - 1,
                    TextAttributes(null, JBColor(Color(214, 242, 219), Color(49, 79, 63)), null, null, Font.PLAIN),
                    HighlighterTargetArea.LINES_IN_RANGE)
                return@runCatching true
            }
            ReviewSession.observe(id).decide(file, n, revert) { target ->
                if (!matches() || id != active() || busy(id)) return@decide false
                if (!revert) return@decide true
                WriteCommandAction.runWriteCommandAction(project, "Reject Refio Change", null, Runnable {
                    if (matches() && doc.isWritable) doc.replaceString(start, end, hunk.removed.replace("\r\n", "\n"))
                })
                if (doc.text != target.replace("\r\n", "\n")) return@decide false
                val strip = TrailingSpacesStripper.isEnabled(vf)
                try {
                    TrailingSpacesStripper.setEnabled(vf, false)
                    docs.saveDocument(doc)
                } finally {
                    TrailingSpacesStripper.setEnabled(vf, strip)
                }
                !docs.isDocumentUnsaved(doc) && Files.readString(path) == target
            }
        }.getOrDefault(false)
        if (!applied) {
            showNotice("The file has changed since this edit, or is not saved.")
        } else if (revert != null) {
            dirty = dirty || revert
            refresh()
            if (dirty && entries.isEmpty()) {
                dirty = false
                verify(id)
            } else if (dirty) {
                com.intellij.openapi.wm.WindowManager.getInstance().getStatusBar(project)
                    ?.info = "Refio review changed the project. Checks are out of date."
            }
        }
    }

    fun dispose() {
        timer.stop()
        marker?.dispose()
        task?.let { ReviewSession.release(it) }
    }

    private companion object {
        /** Rows shown without scrolling. */
        const val MAX_ROWS = 14
    }
}

/** Shows the name of the file at [path] on [link] as plain text, whatever markup or hidden characters it holds. */
internal fun showFileName(link: AbstractButton, path: String) {
    link.putClientProperty("html.disable", true)
    link.text = ApprovalText.visible(path.replace('\\', '/').substringAfterLast('/'))
    // A tooltip may be drawn as HTML by the IDE, so its text is escaped rather than left plain.
    link.toolTipText = XmlStringUtil.wrapInHtml(XmlStringUtil.escapeString("Open ${ApprovalText.visible(path)}"))
}
