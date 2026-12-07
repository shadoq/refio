package pl.jclab.refio.core.db.repositories

import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.db.ChatMessagesTable
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.SubtasksTable
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.migrations.V10SharedToolOutput
import pl.jclab.refio.testutil.TestDatabase
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A tool's full output was stored up to three times: in its subtask's result, again as the tool
 * message's raw output, and again as the subtask's summary when the summary was the output itself.
 * It is now stored once, and whoever reads a message or a subtask still gets the same values.
 */
class SharedToolOutputTest {

    @TempDir
    lateinit var dir: Path

    private val tasks = TaskRepository()
    private val subtasks = SubtaskRepository()
    private val messages = ChatMessageRepository()

    private fun setUp(): String {
        val (_, path) = TestDatabase.createTemporary(dir)
        tasks.create(name = "t", mode = TaskMode.AGENT, projectId = "p", projectPath = "/p", id = "task-1")
        return path
    }

    private fun toolStep(output: String?, summary: String? = output, error: String? = null): String {
        val id = subtasks.create(taskId = "task-1", orderIndex = 0, kind = SubtaskKind.READ_FILE, description = "read").id
        subtasks.updateResult(id, result = output, summary = summary, errorMessage = error)
        return id
    }

    private fun toolMessage(subtaskId: String, output: String?) =
        messages.createToolResult(taskId = "task-1", toolCallId = "c1", subtaskId = subtaskId, result = "short", rawOutput = output)

    private fun storedRawOutput(messageId: String) = transaction {
        ChatMessagesTable.selectAll().where { ChatMessagesTable.id eq messageId }.single()[ChatMessagesTable.rawOutput]
    }

    @Test
    fun `a tool message reads its full output from the subtask that holds it`() {
        setUp()
        val output = "line\n".repeat(1000)
        val step = toolStep(output)

        val message = toolMessage(step, output)

        assertNull(storedRawOutput(message.id), "the output is not stored a second time")
        assertEquals(output, message.rawOutput)
        assertEquals(output, messages.findByTaskId("task-1").single().rawOutput)
        assertEquals(output, subtasks.findById(step)!!.summary, "a summary that is the output reads as the output")
    }

    @Test
    fun `a failed tool with a result but no summary still has no summary`() {
        setUp()
        val step = toolStep("Error: step 2 failed", summary = null, error = "Error: step 2 failed")

        assertNull(subtasks.findById(step)!!.summary)
        assertEquals("Error: step 2 failed", subtasks.findById(step)!!.result)
    }

    @Test
    fun `a tool that failed before producing output keeps no output`() {
        setUp()
        val step = toolStep(output = null, summary = null, error = "Not permitted")

        assertNull(toolMessage(step, null).rawOutput)
    }

    @Test
    fun `deleting the steps keeps the output in the conversation`() {
        setUp()
        val output = "full output of the step"
        val message = toolMessage(toolStep(output), output)

        subtasks.deleteByTaskId("task-1")

        assertEquals(output, messages.findById(message.id)!!.rawOutput)
    }

    @Test
    fun `a fork reads the same output, with the ids of its own steps`() {
        setUp()
        val step = toolStep("pending")
        val output = "see step $step"
        subtasks.updateResult(step, result = output, summary = output)
        toolMessage(step, output)

        val fork = tasks.forkTask("task-1")!!

        val forked = messages.findByTaskId(fork.id).single()
        assertEquals("see step ${forked.subtaskId}", forked.rawOutput)
    }

    @Test
    fun `existing copies are dropped and every read returns what it returned before`() {
        val path = setUp()
        val output = "x".repeat(5000)
        val step = subtasks.create(taskId = "task-1", orderIndex = 0, kind = SubtaskKind.READ_FILE, description = "read").id
        val failed = subtasks.create(taskId = "task-1", orderIndex = 1, kind = SubtaskKind.RUN_CODE, description = "run").id
        // Rows the way a previous version wrote them: the output three times.
        transaction {
            SubtasksTable.update({ SubtasksTable.id eq step }) { it[SubtasksTable.result] = output; it[SubtasksTable.summary] = output }
            SubtasksTable.update({ SubtasksTable.id eq failed }) { it[SubtasksTable.result] = "boom" }
        }
        val message = toolMessage(step, "placeholder")
        transaction {
            ChatMessagesTable.update({ ChatMessagesTable.id eq message.id }) { it[ChatMessagesTable.rawOutput] = output }
        }
        val before = Triple(messages.findById(message.id)!!.rawOutput, subtasks.findById(step)!!.summary, subtasks.findById(failed)!!.summary)

        DriverManager.getConnection("jdbc:sqlite:$path").use { V10SharedToolOutput().migrateOnConnection(it) }

        assertNull(storedRawOutput(message.id))
        assertNull(transaction { SubtasksTable.selectAll().where { SubtasksTable.id eq step }.single()[SubtasksTable.summary] })
        assertEquals(before, Triple(messages.findById(message.id)!!.rawOutput, subtasks.findById(step)!!.summary, subtasks.findById(failed)!!.summary))
    }
}
