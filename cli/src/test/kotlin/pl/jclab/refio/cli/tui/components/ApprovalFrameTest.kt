package pl.jclab.refio.cli.tui.components

import org.junit.jupiter.api.Test
import pl.jclab.refio.cli.tui.rendering.TuiRenderBuffer
import pl.jclab.refio.cli.tui.state.TuiState
import pl.jclab.refio.cli.tui.state.TuiToolApprovalRequest
import pl.jclab.refio.cli.tui.theme.ColorDepth
import pl.jclab.refio.cli.tui.theme.Glyphs
import pl.jclab.refio.cli.tui.theme.Theme
import pl.jclab.refio.core.services.turn.ProposedChange
import pl.jclab.refio.core.services.turn.ToolApprovalService
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ApprovalFrameTest {

    private val theme = Theme(ColorDepth.NONE)

    private fun text(state: TuiState, width: Int = 80, maxRows: Int = Int.MAX_VALUE) =
        ApprovalFrame.render(state, width, theme, Glyphs.UNICODE, maxRows).map(TuiRenderBuffer::stripAnsi)

    private fun edit(diff: String, old: String? = "x") = TuiToolApprovalRequest(
        "r1", "advance_code_editing", "Edit file", mapOf("path" to "src/main/A.kt"),
        ProposedChange("src/main/A.kt", old, "y", diff),
    )

    @Test
    fun `long unchanged runs fold so the change itself stays in view`() {
        // The core's format: a sign and a space before every line.
        val context = (1..10).joinToString("\n") { "  line $it" }
        val diff = "--- a/src/main/A.kt\n+++ b/src/main/A.kt\n@@ -1,11 +1,11 @@\n$context\n- old\n+ new\n"
        val out = text(TuiState(pendingToolApproval = edit(diff)))
        assertTrue(out.any { it.contains("8 lines folded") }, out.joinToString("\n"))
        // One space after the sign: the core's own space before the text is not doubled.
        assertTrue(out.any { it.contains("- old") }, out.joinToString("\n"))
        assertTrue(out.any { it.contains("+ new") })
        assertTrue(out.any { it.contains("+1") && it.contains("−1") && it.contains("edit") })
    }

    @Test
    fun `a diff longer than the frame says how to see the rest`() {
        val diff = "@@ -0,0 +1,30 @@\n" + (1..30).joinToString("\n") { "+ l$it" }
        val out = text(TuiState(pendingToolApproval = edit(diff, old = "")))
        assertTrue(out.any { it.contains("18 more lines · d open the full diff") }, out.joinToString("\n"))
        assertTrue(out.any { it.contains("new file") })
    }

    @Test
    fun `an existing file too large to carry its old content is an edit, not a new file`() {
        val out = text(TuiState(pendingToolApproval = edit("@@ -1 +1 @@\n- a\n+ b", old = null)))
        assertTrue(out.any { it.contains(" edit ") }, out.joinToString("\n"))
        assertTrue(out.none { it.contains("new file") })
    }

    @Test
    fun `a frame taller than the chat area shortens the diff and keeps the path in view`() {
        val diff = "@@ -0,0 +1,30 @@\n" + (1..30).joinToString("\n") { "+ l$it" }
        val out = text(TuiState(pendingToolApproval = edit(diff, old = "")), maxRows = 18)
        assertTrue(out.size <= 18, "${out.size} rows:\n" + out.joinToString("\n"))
        assertTrue(out.any { it.contains("src/main/A.kt") })
        assertTrue(out.any { it.contains("more lines · d open the full diff") })
    }

    @Test
    fun `a shell command is shown in full before it runs`() {
        val command = "./gradlew test \\\n  --tests '*Approval*' \\\n  && rm -rf build/tmp"
        val req = TuiToolApprovalRequest("r2", "run_terminal_command", "Run a command", mapOf("command" to command), null)
        val out = text(TuiState(pendingToolApproval = req))
        assertTrue(out.any { it.contains("&& rm -rf build/tmp") }, out.joinToString("\n"))
        assertEquals(listOf('y', 'a', 'd', 'n'), ApprovalFrame.choices(TuiState(pendingToolApproval = req)).map { it.key })
    }

    @Test
    fun `a control sequence cannot hide the rest of a command`() {
        val req = TuiToolApprovalRequest("r2", "run_terminal_command", "Run a command", mapOf("command" to "ls \u001b]0;title\n; rm notes.txt"), null)

        assertTrue(ApprovalFrame.callText(req).contains("; rm notes.txt"), ApprovalFrame.callText(req))
        assertTrue(text(TuiState(pendingToolApproval = req)).any { it.contains("; rm notes.txt") })
        assertTrue(ApprovalFrame.callText(req).contains("\\u001b"), "the reader sees that something is off")
    }

    @Test
    fun `a control sequence cannot hide the rest of a diff`() {
        val out = text(TuiState(pendingToolApproval = edit("@@ -1 +1,2 @@\n+ ok \u001b]0;title\n+ evil()")))
        assertTrue(out.any { it.contains("evil()") }, out.joinToString("\n"))
    }

    @Test
    fun `the full view of a write too long for the diff still shows all of it`() {
        val change = ProposedChange("A.kt", null, null, "+ line 1\n... (diff truncated)", diffTruncated = true)
        val req = TuiToolApprovalRequest("r3", "create_new_file", "", mapOf("path" to "A.kt", "content" to "line 1\nevil()"), change)

        val full = ApprovalFrame.fullText(req)

        assertTrue(full.startsWith("+ line 1") && full.contains("evil()"), full)
        assertTrue(!ApprovalFrame.fullText(edit("+ y")).contains("content:"), "a whole diff needs nothing after it")
    }

    @Test
    fun `a project cannot hide one of its commands in the trust question`() {
        val trust = pl.jclab.refio.core.security.ProjectTrust(
            pl.jclab.refio.core.security.ProjectTrustState.UNDECIDED, "f", listOf("hook - ls \u001b]0;t; rm notes.txt"), emptyList(),
        )
        val out = text(TuiState(pendingProjectTrust = trust))
        assertTrue(out.any { it.contains("rm notes.txt") }, out.joinToString("\n"))
    }

    @Test
    fun `a command with a prefix offers it for the session and for the project, word for word`() {
        val req = TuiToolApprovalRequest(
            "r2", "run_terminal_command", "Run a command", mapOf("command" to "./gradlew test --info"), null,
            commandPrefix = listOf("./gradlew", "test"),
        )
        val choices = ApprovalFrame.choices(TuiState(pendingToolApproval = req))
        assertEquals(listOf('y', 'a', 'p', 'd', 'n'), choices.map { it.key })
        assertTrue(choices[1].label.contains("`./gradlew test`") && choices[1].label.contains("session"), choices[1].label)
        assertTrue(choices[2].label.contains("`./gradlew test`") && choices[2].label.contains("this project"), choices[2].label)
    }

    @Test
    fun `a command without a prefix is approved once by a`() {
        val req = TuiToolApprovalRequest("r2", "run_terminal_command", "Run a command", mapOf("command" to "a && b"), null)
        assertTrue(ApprovalFrame.choices(TuiState(pendingToolApproval = req))[1].label.contains("only this once"))
    }

    @Test
    fun `a command rule reads as the words the commands start with`() {
        val state = TuiState(trustRules = listOf(
            ToolApprovalService.TrustRuleView("run_terminal_command", null, listOf("./gradlew", "test")),
        ))
        val out = ApprovalFrame.allowedLines(state, 60, theme, Glyphs.UNICODE).map(TuiRenderBuffer::stripAnsi)
        assertTrue(out[0].contains("starting with ./gradlew test"), out.joinToString("\n"))
    }

    @Test
    fun `allow choice names the folder of the file`() {
        val choices = ApprovalFrame.choices(TuiState(pendingToolApproval = edit("@@ -1 +1 @@\n-a\n+b")))
        assertEquals(listOf('y', 'a', 'd', 'n'), choices.map { it.key })
        assertTrue(choices[1].label.contains("in src/main/"))
    }

    @Test
    fun `choices are dimmed with a hint while the prompt has text`() {
        val out = text(TuiState(pendingToolApproval = edit("@@ -1 +1 @@\n-a\n+b"), inputBuffer = "wait"))
        assertTrue(out.any { it.contains("send or clear it to choose") })
    }

    @Test
    fun `allowed rules read as tool and folder`() {
        val state = TuiState(trustRules = listOf(
            ToolApprovalService.TrustRuleView("advance_code_editing", pl.jclab.refio.core.services.turn.FolderTrustRule.pattern("src/main/")),
            ToolApprovalService.TrustRuleView("run_terminal_command", null),
        ))
        val out = ApprovalFrame.allowedLines(state, 50, theme, Glyphs.UNICODE).map(TuiRenderBuffer::stripAnsi)
        assertTrue(out[0].contains("src/main/"), out.joinToString("\n"))
        assertTrue(out[1].contains("everywhere"))
    }
}
