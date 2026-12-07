package pl.jclab.refio.core.api.routers

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.testutil.TestDatabase
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * `--fork` and `/fork`: the user tries another direction in a copy of the conversation. The copy must
 * read exactly like the original to the model (same rows in the same order, each tool result still
 * tied to its own step), and the original must not change at all.
 */
class TaskForkTest {

    private lateinit var db: TestDatabase.SharedInMemoryDb
    private val tasks = TaskRepository()
    private val messages = ChatMessageRepository()
    private val subtasks = SubtaskRepository()
    private lateinit var router: TaskRouter

    @BeforeEach
    fun setup() {
        db = TestDatabase.createSharedInMemory()
        router = TaskRouter(tasks)
    }

    @AfterEach
    fun tearDown() {
        db.keepAlive.close()
    }

    private fun conversation(): String {
        val task = tasks.create(name = "Fix login", mode = TaskMode.AGENT, projectId = "p1", projectPath = "/work/app")
        tasks.setCompletionCondition(task.id, "tests pass")
        val step = subtasks.create(task.id, 0, SubtaskKind.READ_FILE, "read_file Login.kt")
        val first = messages.create(task.id, MessageRole.USER, "Why does login fail?")
        messages.create(
            task.id, MessageRole.ASSISTANT, "Reading the code.",
            toolCalls = listOf(ToolCallData("call-1", "read_file", """{"path":"Login.kt"}""")),
            agentInstanceId = null,
        )
        messages.createToolResult(task.id, "call-1", step.id, "class Login", rawOutput = "class Login {}")
        messages.create(
            task.id, MessageRole.SYSTEM, "<conversation_summary>read Login.kt</conversation_summary>",
            metadata = """{"type":"conversation_summary","last_message_id":"${first.id}"}""",
        )
        messages.create(task.id, MessageRole.ASSISTANT, "The token check is inverted.")
        return task.id
    }

    @Test
    fun `the fork holds the same conversation in the same order under new ids`() {
        val original = conversation()

        val forkId = router.forkTask(original)

        val source = messages.findByTaskId(original)
        val copy = messages.findByTaskId(forkId)
        assertEquals(source.map { it.role to it.content.take(20) }, copy.map { it.role to it.content.take(20) })
        assertTrue(copy.none { c -> source.any { it.id == c.id } }, "every copied message has its own id")
        val fork = tasks.findById(forkId)!!
        assertEquals("Fix login (fork)", fork.name)
        assertEquals(TaskMode.AGENT, fork.mode)
        assertEquals("/work/app", fork.projectPath)
        assertEquals(null, fork.completionCondition, "the goal stays with the original")
    }

    @Test
    fun `a copied tool result points at the copied step and a summary at the copied message`() {
        val original = conversation()

        val forkId = router.forkTask(original)

        val copiedStep = subtasks.findByTaskId(forkId).single()
        val toolRow = messages.findByTaskId(forkId).single { it.role == MessageRole.TOOL }
        assertEquals(copiedStep.id, toolRow.subtaskId)
        assertEquals("call-1", toolRow.toolCallId)
        assertEquals("call-1", messages.findByTaskId(forkId).single { it.toolCalls != null }.toolCalls!!.single().id)
        val copiedFirst = messages.findByTaskId(forkId).first()
        val summary = messages.findByTaskId(forkId).single { it.role == MessageRole.SYSTEM }
        assertTrue(summary.metadata!!.contains(copiedFirst.id), "the summary's boundary moves to the copy")
    }

    @Test
    fun `forking leaves the original untouched and the two then grow apart`() {
        val original = conversation()
        val before = messages.findByTaskId(original)
        val stepBefore = subtasks.findByTaskId(original).single()

        val forkId = router.forkTask(original)
        messages.create(forkId, MessageRole.USER, "Try another fix")

        assertEquals(before, messages.findByTaskId(original))
        assertEquals(stepBefore, subtasks.findByTaskId(original).single())
        assertEquals(before.size + 1, messages.findByTaskId(forkId).size)
        assertNotEquals(original, forkId)
    }

    @Test
    fun `forking a task that does not exist fails`() {
        assertFailsWith<IllegalArgumentException> { router.forkTask("missing") }
    }
}
