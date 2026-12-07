package pl.jclab.refio.core.db

import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertAndGetId
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.statements.api.ExposedBlob
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.db.repositories.DocumentationRepository
import pl.jclab.refio.core.db.repositories.RagRepository
import pl.jclab.refio.testutil.TestDatabase
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Each project's RAG index lives in its own file under `<data>/rag/`, so the shared database stops
 * growing with every project's index and a rebuilt index no longer leaves free pages in it.
 */
class RagDatabasesTest {

    @TempDir
    lateinit var dir: Path

    private val repo = RagRepository()

    @AfterEach
    fun tearDown() {
        RagDatabases.configure(null, null)
        TransactionManager.defaultDatabase = null
    }

    @Test
    fun `the index a previous version kept in the shared database moves to one file per project`() {
        val (main, mainPath) = TestDatabase.createTemporary(dir)
        val a = Files.createDirectories(dir.resolve("work/shop")).toString()
        val b = Files.createDirectories(dir.resolve("other/shop")).toString()
        seedOldIndex(main, a, files = 2)
        seedOldIndex(main, b, files = 1)
        RagDatabases.configure(dir.resolve("rag"), main)

        val report = RagStoreMigration.run(mainPath)

        assertEquals(RagStoreMigration.Report(projects = 2, moved = 2, oldTablesDropped = true), report)
        // Same folder name, two projects: two files, each with only its own rows.
        assertNotEquals(RagDatabases.pathFor(a), RagDatabases.pathFor(b))
        assertTrue(Files.exists(RagDatabases.pathFor(a)!!) && Files.exists(RagDatabases.pathFor(b)!!))
        assertEquals(RagStatisticsOf(2, 4, 4), stats(a))
        assertEquals(RagStatisticsOf(1, 2, 2), stats(b))
        assertEquals(listOf("https://docs.example/$a"), DocumentationRepository().getDocSources(a).map { it.url })
        assertFalse("index_files" in tablesOf(mainPath), "the shared database keeps no RAG tables")

        // A second start finds nothing left to move and duplicates nothing.
        assertEquals(RagStoreMigration.Report(0, 0, false), RagStoreMigration.run(mainPath))
        assertEquals(RagStatisticsOf(2, 4, 4), stats(a))
    }

    @Test
    fun `opening a project's index file does not take over the database sessions are written to`() {
        val (main, _) = TestDatabase.createTemporary(dir)
        RagDatabases.configure(dir.resolve("rag"), main)
        val project = Files.createDirectories(dir.resolve("p")).toString()

        repo.createIndexedFile(projectRoot = project, filePath = "A.kt", fileHash = "h", fileSize = 1, mimeType = null, lastModified = 0)

        // Exposed makes the last connected database the default; sessions must still land in the shared one.
        assertEquals(main, TransactionManager.defaultDatabase)
        transaction { TasksTable.selectAll().count() }
        assertEquals(1, repo.getIndexedFiles(project).size)
        assertEquals(0L, transaction(main) { IndexFilesTable.selectAll().count() })
    }

    @Test
    fun `one project written different ways shares one index file`() {
        val project = Files.createDirectories(dir.resolve("refio")).toString()
        RagDatabases.configure(dir.resolve("rag"), null)

        assertEquals(RagDatabases.pathFor(project), RagDatabases.pathFor("$project/"))
        assertEquals(RagDatabases.pathFor(project), RagDatabases.pathFor("$project/./"))
        assertTrue(RagDatabases.fileName(project).startsWith("refio-"))
    }

    @Test
    fun `compaction gives the free pages of deleted rows back and leaves a full file alone`() {
        val url = "jdbc:sqlite:${dir.resolve("c.sqlite")}"
        DriverManager.getConnection(url).use { c ->
            c.createStatement().use { s ->
                s.execute("CREATE TABLE t (b BLOB)")
                s.execute("WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 600) INSERT INTO t SELECT randomblob(8192) FROM n")
            }
        }
        assertFalse(SqliteCompaction.compactIfMostlyFree(url, minFreeBytes = 1024 * 1024).compacted, "nothing deleted yet")

        DriverManager.getConnection(url).use { c -> c.createStatement().use { it.execute("DELETE FROM t") } }
        val result = SqliteCompaction.compactIfMostlyFree(url, minFreeBytes = 1024 * 1024)

        assertTrue(result.compacted)
        assertTrue(result.bytesAfter < result.bytesBefore / 10, "$result")
    }

    private data class RagStatisticsOf(val files: Int, val chunks: Int, val embeddings: Int)

    private fun stats(project: String) = repo.getStatistics(project).let { RagStatisticsOf(it.filesCount, it.chunksCount, it.embeddingsCount) }

    /** Rows the way a previous version wrote them: in the shared database. */
    private fun seedOldIndex(db: Database, project: String, files: Int) = transaction(db) {
        repeat(files) { f ->
            val fileId = IndexFilesTable.insertAndGetId {
                it[projectRoot] = project
                it[filePath] = "F$f.kt"
                it[fileHash] = "h$f"
                it[fileSize] = 10
                it[lastModified] = 0
            }.value
            repeat(2) { c ->
                val chunkId = IndexChunksTable.insertAndGetId {
                    it[IndexChunksTable.fileId] = fileId
                    it[chunkIndex] = c
                    it[content] = "chunk $c"
                    it[contentHash] = "x"
                }.value
                EmbeddingsTable.insert {
                    it[this.chunkId] = chunkId
                    it[model] = "m"
                    it[vector] = ExposedBlob(ByteArray(8))
                    it[dimensions] = 2
                }
            }
        }
        if (files > 1) {
            DocumentationSourcesTable.insert {
                it[projectRoot] = project
                it[url] = "https://docs.example/$project"
            }
        }
        IndexingProgressTable.insert {
            it[projectRoot] = project
            it[status] = IndexingProgressStatus.COMPLETED.name
            it[startedAt] = 0
        }
    }

    private fun tablesOf(path: String): Set<String> = DriverManager.getConnection("jdbc:sqlite:$path").use { c ->
        c.createStatement().use { s ->
            s.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table'").use { rs -> buildSet { while (rs.next()) add(rs.getString(1)) } }
        }
    }
}
