package pl.jclab.refio.core.services

import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.db.ChatMessagesTable
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.db.SnapshotGroupsTable
import pl.jclab.refio.core.db.TaskMode
import pl.jclab.refio.core.db.repositories.ChatMessageRepository
import pl.jclab.refio.core.db.repositories.SnapshotGroupRepository
import pl.jclab.refio.core.db.repositories.SnapshotRepository
import pl.jclab.refio.core.db.repositories.SubtaskRepository
import pl.jclab.refio.core.db.repositories.TaskRepository
import pl.jclab.refio.core.services.SessionUndoService.FileChangeKind
import pl.jclab.refio.core.services.SessionUndoService.FileRestoreAction
import pl.jclab.refio.testutil.TestDatabase
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Undo turn by turn: the files written by tools go back to how they were before a chosen user
 * message, a file a turn created disappears, and earlier turns keep both their changes and their
 * restore points.
 */
class SessionUndoServiceTest {

    @TempDir
    lateinit var projectRoot: Path

    private lateinit var db: TestDatabase.SharedInMemoryDb
    private val snapshotRepository = SnapshotRepository()
    private val groupRepository = SnapshotGroupRepository()
    private val chatRepository = ChatMessageRepository()
    private val subtaskRepository = SubtaskRepository()
    private lateinit var snapshots: SnapshotService
    private lateinit var undo: SessionUndoService
    private val taskId = "task-undo"
    private var step = 0

    @BeforeEach
    fun setup() {
        db = TestDatabase.createSharedInMemory()
        TaskRepository().create(name = "Undo", mode = TaskMode.AGENT, projectId = "p", projectPath = projectRoot.toString(), id = taskId)
        snapshots = SnapshotService(snapshotRepository, groupRepository, projectRoot)
        undo = SessionUndoService(snapshots, snapshotRepository, groupRepository, chatRepository, subtaskRepository)
    }

    @AfterEach
    fun tearDown() {
        db.keepAlive.close()
    }

    private fun userTurn(text: String): String = chatRepository.create(taskId = taskId, role = MessageRole.USER, content = text).id

    /** A tool write in the turn of [userMessageId]: snapshot first, then the file is written. */
    private fun toolWrite(userMessageId: String, path: String, content: String) {
        snapshots.createSnapshot(taskId, "step-${++step}", listOf(path), userMessageId)
        projectRoot.resolve(path).writeText(content)
    }

    private fun file(path: String) = projectRoot.resolve(path)

    private fun groupCount(): Long = transaction { SnapshotGroupsTable.selectAll().count() }

    @Test
    fun `a file the undone turn created is deleted`() {
        val turn = userTurn("create a helper")
        toolWrite(turn, "Helper.kt", "class Helper")

        val result = undo.restoreToBefore(taskId, turn)

        assertTrue(result.success)
        assertEquals(listOf("Helper.kt"), result.deletedFiles)
        assertFalse(file("Helper.kt").exists())
    }

    @Test
    fun `a file the undone turn edited gets its earlier content back`() {
        file("Main.kt").writeText("fun main() = Unit")
        val turn = userTurn("print hello")
        toolWrite(turn, "Main.kt", "fun main() = println(\"hello\")")
        toolWrite(turn, "Main.kt", "fun main() = println(\"hello!\")")

        val result = undo.restoreToBefore(taskId, turn)

        assertEquals(listOf("Main.kt"), result.restoredFiles)
        assertEquals("fun main() = Unit", file("Main.kt").readText())
    }

    @Test
    fun `restoring to before turn 2 of 3 keeps what turn 1 did`() {
        val first = userTurn("create the config")
        toolWrite(first, "config.yaml", "version: 1")
        val second = userTurn("bump the version and add notes")
        toolWrite(second, "config.yaml", "version: 2")
        toolWrite(second, "NOTES.md", "notes")
        val third = userTurn("bump again")
        toolWrite(third, "config.yaml", "version: 3")

        val plan = undo.planRestoreToBefore(taskId, second)
        undo.restoreToBefore(taskId, second)

        assertEquals(
            mapOf("config.yaml" to FileRestoreAction.RESTORE, "NOTES.md" to FileRestoreAction.DELETE),
            plan.files.associate { it.path to it.action }
        )
        assertEquals("version: 1", file("config.yaml").readText())
        assertFalse(file("NOTES.md").exists())
    }

    @Test
    fun `rewinding keeps the restore points of earlier turns`() {
        val first = userTurn("create a")
        toolWrite(first, "a.txt", "a")
        val second = userTurn("create b")
        toolWrite(second, "b.txt", "b")

        undo.deleteTurnDataFrom(taskId, second)
        chatRepository.deleteFromMessageInclusive(taskId, second)

        val timeline = undo.timeline(taskId)
        assertEquals(listOf(first), timeline.map { it.userMessageId })
        assertEquals(listOf("a.txt"), timeline.single().files.map { it.path })
        assertEquals(listOf("a.txt"), undo.planRestoreToBefore(taskId, first).files.map { it.path })
    }

    @Test
    fun `the timeline tells created from edited files and ignores the backup a restore takes`() {
        file("existing.kt").writeText("old")
        val first = userTurn("edit and add")
        toolWrite(first, "existing.kt", "new")
        toolWrite(first, "added.kt", "added")
        val second = userTurn("just talk")

        undo.restoreToBefore(taskId, first)
        val timeline = undo.timeline(taskId)

        assertEquals(listOf(first, second), timeline.map { it.userMessageId })
        assertEquals(
            mapOf("existing.kt" to FileChangeKind.EDITED, "added.kt" to FileChangeKind.CREATED),
            timeline[0].files.associate { it.path to it.kind }
        )
        assertTrue(timeline[0].restorable)
        assertFalse(timeline[1].restorable, "a turn without file writes has nothing to restore")
    }

    @Test
    fun `a group written before groups were tagged belongs to the turn that precedes it in time`() {
        val first = userTurn("first")
        val second = userTurn("second")
        transaction {
            ChatMessagesTable.update({ ChatMessagesTable.id eq first }) { it[createdAt] = 1_000L }
            ChatMessagesTable.update({ ChatMessagesTable.id eq second }) { it[createdAt] = 2_000L }
        }
        val legacyGroup = snapshots.createSnapshot(taskId, "legacy-step", listOf("legacy.txt"))!!
        transaction {
            SnapshotGroupsTable.update({ SnapshotGroupsTable.id eq legacyGroup }) { it[createdAt] = 1_500L }
        }

        val timeline = undo.timeline(taskId)

        assertEquals(listOf("legacy.txt"), timeline.single { it.userMessageId == first }.files.map { it.path })
        assertTrue(timeline.single { it.userMessageId == second }.files.isEmpty())
    }

    @Test
    fun `pruning old snapshots also removes the groups it leaves empty`() {
        val turn = userTurn("many writes")
        toolWrite(turn, "one.txt", "1")
        toolWrite(turn, "two.txt", "2")
        toolWrite(turn, "three.txt", "3")
        assertEquals(3, groupCount())

        snapshots.cleanupOldSnapshots(taskId, keepLatest = 1)

        assertEquals(1, groupCount())
    }
}
