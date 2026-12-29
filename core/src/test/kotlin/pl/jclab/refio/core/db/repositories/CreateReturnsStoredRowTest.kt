package pl.jclab.refio.core.db.repositories

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.Snapshot
import pl.jclab.refio.core.db.SubtaskKind
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.testutil.TestDatabase
import kotlin.test.assertEquals

/** `create` builds its result from what it wrote; it must be what a later read returns. */
class CreateReturnsStoredRowTest {

    private lateinit var db: TestDatabase.SharedInMemoryDb
    private val messages = ChatMessageRepository()
    private val subtasks = SubtaskRepository()

    @BeforeEach
    fun setup() {
        db = TestDatabase.createSharedInMemory()
        TaskRepository().create(name = "t", mode = TaskMode.AGENT, projectId = "p", projectPath = "/p", id = "task-1")
    }

    @AfterEach
    fun tearDown() {
        db.keepAlive.close()
    }

    @Test
    fun `chat message with every field`() {
        val created = messages.create(
            taskId = "task-1",
            role = MessageRole.ASSISTANT,
            content = "answer",
            thinking = "why",
            metadata = "{}",
            toolCalls = listOf(ToolCallData(id = "c1", name = "read_file", arguments = "{}")),
            rawOutput = "raw",
            tokensIn = 3,
            tokensOut = 4,
            cost = 0.25,
            agentInstanceId = "agent-1",
            agentName = "reviewer",
            agentDepth = 1
        )

        assertEquals(messages.findById(created.id), created)
    }

    @Test
    fun `tool message whose output is the one its subtask holds`() {
        val step = subtasks.create(taskId = "task-1", orderIndex = 0, kind = SubtaskKind.READ_FILE, description = "read").id
        subtasks.updateResult(step, result = "full output", summary = "short")

        val repeated = messages.createToolResult(taskId = "task-1", toolCallId = "c1", subtaskId = step, result = "short", rawOutput = "full output")
        val without = messages.createToolResult(taskId = "task-1", toolCallId = "c2", subtaskId = step, result = "short")

        assertEquals("full output", repeated.rawOutput)
        assertEquals(messages.findById(repeated.id), repeated)
        assertEquals(messages.findById(without.id), without)
    }

    @Test
    fun `api log`() {
        val logs = ApiLogRepository()

        val created = logs.create(
            taskId = "task-1",
            provider = "ollama",
            model = "qwen",
            endpoint = "http://localhost/api/chat",
            source = "Chat",
            requestPayload = "{\"api_key\":\"sk-abcdefghijklmnopqrstuvwxyz123456\"}",
            responsePayload = "{}",
            httpStatus = 200,
            inputTokens = 5,
            outputTokens = 6,
            costUsd = 0.5,
            latencyMs = 7,
            errorMessage = "boom",
            errorType = "timeout"
        )

        assertEquals(logs.findById(created.id), created)
    }

    @Test
    fun `snapshot`() {
        val group = SnapshotGroupRepository().create(taskId = "task-1", subtaskId = null)
        val snapshots = SnapshotRepository()

        val created = snapshots.create("task-1", group.id, "a.kt", "content \u017c", "hash")

        fun fields(s: Snapshot) = listOf(
            s.id, s.taskId, s.groupId, s.filePath, s.contentHash, s.contentCompressed.toList(),
            s.originalSize, s.compressionRatio, s.createdAt, s.absent
        )
        assertEquals(fields(snapshots.findById(created.id)!!), fields(created))
    }
}
