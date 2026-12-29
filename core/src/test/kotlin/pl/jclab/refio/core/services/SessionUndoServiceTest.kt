package pl.jclab.refio.core.services

import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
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
import pl.jclab.refio.core.db.SnapshotsTable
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

    // --- What changed, per turn and for the whole session (the /changes screen) ---

    @Test
    fun `each turn shows what its own writes did to a file, not what later turns did`() {
        file("Calc.kt").writeText("fun add() = 1\n")
        val first = userTurn("add sub")
        toolWrite(first, "Calc.kt", "fun add() = 1\nfun sub() = 2\n")
        val second = userTurn("add mul")
        toolWrite(second, "Calc.kt", "fun add() = 1\nfun sub() = 2\nfun mul() = 3\n")

        val changes = undo.changes(taskId)

        val firstFile = changes.turns.single { it.userMessageId == first }.files.single()
        assertEquals("fun add() = 1\nfun sub() = 2\n", firstFile.after)
        assertEquals(1, firstFile.added)
        val secondFile = changes.turns.single { it.userMessageId == second }.files.single()
        assertEquals("fun add() = 1\nfun sub() = 2\n", secondFile.before)
        assertTrue(secondFile.diff.contains("+ fun mul() = 3"), secondFile.diff)
    }

    @Test
    fun `the whole session compares the files before the first change with how they are now`() {
        file("Calc.kt").writeText("fun add() = 1\n")
        toolWrite(userTurn("add sub"), "Calc.kt", "fun add() = 1\nfun sub() = 2\n")
        toolWrite(userTurn("add mul"), "Calc.kt", "fun add() = 1\nfun sub() = 2\nfun mul() = 3\n")
        toolWrite(userTurn("add a test"), "CalcTest.kt", "class CalcTest\n")

        val session = undo.changes(taskId).session.associateBy { it.path }

        assertEquals("fun add() = 1\n", session.getValue("Calc.kt").before)
        assertEquals(2, session.getValue("Calc.kt").added)
        assertEquals(FileChangeKind.CREATED, session.getValue("CalcTest.kt").kind)
    }

    @Test
    fun `a file a later turn put back the way it was is no change for the session`() {
        file("Main.kt").writeText("original\n")
        toolWrite(userTurn("break it"), "Main.kt", "broken\n")
        toolWrite(userTurn("fix it"), "Main.kt", "original\n")

        val changes = undo.changes(taskId)

        assertTrue(changes.session.isEmpty(), changes.session.toString())
        assertEquals(2, changes.turns.count { it.files.isNotEmpty() })
    }

    @Test
    fun `a file a turn created and that is gone now shows as deleted`() {
        val turn = userTurn("scratch file")
        toolWrite(turn, "Tmp.kt", "tmp\n")
        file("Tmp.kt").toFile().delete()

        val change = undo.changes(taskId).turns.single().files.single()

        assertEquals(null, change.after)
        assertEquals(FileChangeKind.CREATED, change.kind)
    }

    @Test
    fun `the output of a shell command the user ran is no turn of its own on the changes list`() {
        chatRepository.create(
            taskId = taskId, role = MessageRole.USER, content = "I ran this command…",
            metadata = """{"type":"user_shell","command":"ls"}""",
        )
        toolWrite(userTurn("add a file"), "A.kt", "a\n")

        val turns = undo.changes(taskId).turns

        assertEquals(listOf("add a file"), turns.map { it.preview })
    }

    /** Moves the writes of [userMessageId]'s turn [days] back in time. */
    private fun backdate(userMessageId: String, days: Int) {
        val at = System.currentTimeMillis() - days * DAY_MS
        transaction {
            val groups = SnapshotGroupsTable.select(SnapshotGroupsTable.id)
                .where { SnapshotGroupsTable.userMessageId eq userMessageId }
                .map { it[SnapshotGroupsTable.id] }
            SnapshotGroupsTable.update({ SnapshotGroupsTable.id inList groups }) { it[createdAt] = at }
            SnapshotsTable.update({ SnapshotsTable.groupId inList groups }) { it[createdAt] = at }
        }
    }

    private fun sweepOlderThan30Days() {
        snapshotRepository.deleteOfTasksIdleSince(System.currentTimeMillis() - 30 * DAY_MS)
    }

    @Test
    fun `a session still in use can be rewound to a message older than the retention period`() {
        file("a.txt").writeText("original")
        val first = userTurn("one")
        toolWrite(first, "a.txt", "v1")
        toolWrite(first, "created.txt", "new")
        backdate(first, days = 45)
        toolWrite(userTurn("two"), "a.txt", "v2")

        sweepOlderThan30Days()
        undo.restoreToBefore(taskId, first)

        assertEquals("original", file("a.txt").readText())
        assertFalse(file("created.txt").exists(), "the first turn created it")
    }

    @Test
    fun `a rewind past file copies that were already deleted says it is incomplete`() {
        file("a.txt").writeText("original")
        val first = userTurn("one")
        toolWrite(first, "a.txt", "v1")
        backdate(first, days = 45)
        sweepOlderThan30Days()
        val second = userTurn("two, after a long break")
        toolWrite(second, "a.txt", "v2")

        assertTrue(undo.planRestoreToBefore(taskId, first).incomplete, "the state before the first write is gone")
        assertFalse(undo.planRestoreToBefore(taskId, second).incomplete)
        assertEquals(listOf(true, false), undo.timeline(taskId).map { it.incomplete })
    }

    @Test
    fun `the changes list says when copies were deleted instead of claiming that nothing changed`() {
        val first = userTurn("one")
        toolWrite(first, "a.txt", "v1")
        backdate(first, days = 45)
        sweepOlderThan30Days()

        val afterSweep = undo.changes(taskId)
        assertTrue(afterSweep.incomplete)
        assertTrue(afterSweep.turns.single().incomplete)

        toolWrite(userTurn("two"), "a.txt", "v2")
        assertEquals(listOf(true, false), undo.changes(taskId).turns.map { it.incomplete })
    }

    @Test
    fun `a rewind past the copies a long task dropped says it is incomplete`() {
        val turn = userTurn("many writes")
        toolWrite(turn, "one.txt", "1")
        toolWrite(turn, "two.txt", "2")
        assertFalse(undo.planRestoreToBefore(taskId, turn).incomplete)

        snapshots.cleanupOldSnapshots(taskId, keepLatest = 1)

        assertTrue(undo.planRestoreToBefore(taskId, turn).incomplete)
    }

    @Test
    fun `removing a turn also removes the trace of its deleted copies`() {
        val question = userTurn("only a question")
        val writes = userTurn("many writes")
        toolWrite(writes, "one.txt", "1")
        toolWrite(writes, "two.txt", "2")
        snapshots.cleanupOldSnapshots(taskId, keepLatest = 1)

        undo.deleteTurnDataFrom(taskId, writes)

        assertFalse(undo.planRestoreToBefore(taskId, question).incomplete, "the turn before it lost nothing")
        assertEquals(0, groupCount())
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
