package pl.jclab.refio.cli

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.api.TaskResponse
import pl.jclab.refio.core.api.routers.TaskRouter
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `--resume`, `--continue`, `--fork` and `--new` decide which task a run's prompt goes to. A prompt
 * sent with `--resume` must land in that very task (not a new one), and a task of another project must
 * be refused: its tools would work in the wrong folder.
 */
class SessionStartTest {

    @TempDir
    lateinit var project: Path

    @TempDir
    lateinit var otherProject: Path

    private val tasks = mockk<TaskRouter>()

    private fun task(id: String, path: Path) = TaskResponse(
        id = id, name = "Fix login", mode = "AGENT", status = "SUCCESS", readOnly = false, pinned = false,
        executionMode = "AUTO", uiState = null, createdAt = 0, updatedAt = 0, projectId = "p", projectPath = path.toString(),
    )

    @Test
    fun `--resume with a prompt continues that task instead of starting a new one`() {
        every { tasks.getTask("t1") } returns task("t1", project)

        assertEquals("t1", SessionStart.taskFor(SessionStart.Resume("t1"), tasks, project, "p"))
        verify(exactly = 0) { tasks.createTask(any()) }
    }

    @Test
    fun `a task of another project is refused and names the right --project`() {
        every { tasks.getTask("t1") } returns task("t1", otherProject)

        val error = assertFailsWith<IllegalArgumentException> {
            SessionStart.taskFor(SessionStart.Resume("t1"), tasks, project, "p")
        }
        assertTrue(error.message!!.contains("--project"))
    }

    @Test
    fun `an unknown task id is refused`() {
        every { tasks.getTask("nope") } returns null

        assertFailsWith<IllegalArgumentException> { SessionStart.taskFor(SessionStart.Resume("nope"), tasks, project, "p") }
    }

    @Test
    fun `--fork continues in the copy, not in the original`() {
        every { tasks.getTask("t1") } returns task("t1", project)
        every { tasks.forkTask("t1") } returns "t2"

        assertEquals("t2", SessionStart.taskFor(SessionStart.Fork("t1"), tasks, project, "p"))
    }

    @Test
    fun `--continue takes the project's last session, --new none`() {
        every { tasks.getLastSessionForProject("p") } returns task("last", project)

        assertEquals("last", SessionStart.taskFor(SessionStart.Last, tasks, project, "p"))
        assertNull(SessionStart.taskFor(SessionStart.New, tasks, project, "p"))
    }
}
