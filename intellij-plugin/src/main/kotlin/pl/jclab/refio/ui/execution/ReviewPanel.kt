package pl.jclab.refio.ui.execution

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.ScrollType
import com.intellij.openapi.editor.markup.*
import com.intellij.openapi.fileEditor.*
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.JBColor
import pl.jclab.refio.core.services.turn.ReviewSession
import pl.jclab.refio.core.services.turn.TurnPause
import pl.jclab.refio.core.tools.PathSandbox
import java.awt.BorderLayout
import java.awt.Color
import java.awt.FlowLayout
import java.awt.Font
import com.intellij.openapi.editor.impl.TrailingSpacesStripper
import java.nio.file.*
import javax.swing.*

class ReviewPanel(
    private val project: Project,
    private val active: () -> String?,
    private val verify: (String) -> Unit,
    private val ask: (String) -> Unit
) : JPanel(BorderLayout()) {
    private val fileButton = JButton()
    private val rerun = JButton("Verify test").apply {
        addActionListener {
            project.getUserData(pl.jclab.refio.actions.TargetVerification.TARGET)?.run(project)
        }
    }
    private val reject = JButton("Reject")
    private val accept = JButton("Accept")
    private val preview = JTextArea(4, 36).apply { isEditable = false }
    private var task: String? = null
    private var index = 0
    private var dirty = false
    private var entries = emptyList<Pair<ReviewSession.File, Int>>()
    private var marker: RangeHighlighter? = null
    private val timer = Timer(400) { refresh() }

    init {
        isVisible = false
        add(JPanel(FlowLayout(FlowLayout.LEFT, 2, 0)).apply {
            add(JButton("<").apply { addActionListener { move(-1) } })
            add(fileButton)
            add(JButton(">").apply { addActionListener { move(1) } })
            add(accept)
            add(reject)
            add(rerun)
            add(JButton("Ask Refio").apply {
                addActionListener {
                    if (task == active()) ask("Review this change in ${fileButton.text}\n${preview.text}")
                }
            })
        }, BorderLayout.NORTH)
        add(JScrollPane(preview), BorderLayout.CENTER)
        fileButton.addActionListener { visit(null) }
        accept.addActionListener { visit(false) }
        reject.addActionListener { visit(true) }
        refresh()
        timer.start()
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
        if (task != id) {
            task?.let { ReviewSession.release(it) }
            task = id
            dirty = false
            index = 0
            entries = emptyList()
            render()
        }
        val files = id?.let { ReviewSession.observe(it).pending() }.orEmpty()
        val next = files.flatMap { file -> file.ranges.indices.map { file to it } }
        if (next != entries) {
            entries = next
            index = index.coerceAtMost((entries.size - 1).coerceAtLeast(0))
            render()
        }
        accept.isEnabled = !busy(id) && entries.isNotEmpty()
        reject.isEnabled = accept.isEnabled
        rerun.isVisible = project.getUserData(pl.jclab.refio.actions.TargetVerification.TARGET)?.belongsTo(id) == true
        rerun.isEnabled = !busy(id)
        isVisible = entries.isNotEmpty() || rerun.isVisible
        if (entries.isEmpty()) fileButton.text = "No pending edits"
    }

    private fun render() {
        marker?.dispose()
        marker = null
        isVisible = entries.isNotEmpty()
        preview.text = ""
        val (file, n) = entries.getOrNull(index) ?: return
        fileButton.text = "${index + 1}/${entries.size}  ${file.path.substringAfterLast('/')}"
        fileButton.toolTipText = file.path
        val hunk = file.ranges[n]
        preview.text = "- " + hunk.removed.take(4096) + "\n+ " + hunk.inserted.take(4096)
        preview.caretPosition = 0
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
            preview.text = "Review unavailable. Check for unsaved or conflicting edits."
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
}
