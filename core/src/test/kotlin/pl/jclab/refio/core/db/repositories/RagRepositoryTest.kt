package pl.jclab.refio.core.db.repositories

import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.db.*
import pl.jclab.refio.testutil.TestDatabase
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Testy dla RagRepository.
 */
class RagRepositoryTest {

    private lateinit var db: TestDatabase.SharedInMemoryDb
    private lateinit var repository: RagRepository

    @BeforeEach
    fun setup() {
        db = TestDatabase.createSharedInMemory()
        // An earlier test in the same JVM may have pointed the RAG tables at files on disk; keep them
        // in this test's in-memory database.
        RagDatabases.configure(null, null)
        repository = RagRepository()
    }

    @AfterEach
    fun tearDown() {
        db.keepAlive.close()
    }

    @Nested
    inner class IndexedFileTests {

        @Test
        fun `should create indexed file`() {
            transaction {
                // When
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/src/main.kt",
                    fileHash = "hash123",
                    fileSize = 1024,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )

                // Then
                assertNotNull(fileId)
                assertTrue(fileId > 0)
            }
        }

        @Test
        fun `should find indexed files by project root`() {
            transaction {
                // Given
                repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/file1.kt",
                    fileHash = "h1",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )
                repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/file2.kt",
                    fileHash = "h2",
                    fileSize = 200,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )

                // When
                val files = repository.getIndexedFiles("/test/project")

                // Then
                assertEquals(2, files.size)
            }
        }
    }

    @Nested
    inner class ChunkTests {

        @Test
        fun `should create chunk`() {
            transaction {
                // Given
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/test.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )

                // When
                val chunkId = repository.createChunk(
                    projectRoot = "/test/project",
                    fileId = fileId,
                    chunkIndex = 0,
                    content = "test content",
                    startLine = 1,
                    endLine = 5
                )

                // Then
                assertNotNull(chunkId)
                assertTrue(chunkId > 0)
            }
        }

        @Test
        fun `should get chunks for file`() {
            transaction {
                // Given
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/test.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )
                repository.createChunk("/test/project", fileId, 0, "chunk 1", 1, 5)
                repository.createChunk("/test/project", fileId, 1, "chunk 2", 6, 10)

                // When
                val chunks = repository.getChunksForFile("/test/project", fileId)

                // Then
                assertEquals(2, chunks.size)
            }
        }

        @Test
        fun `createChunksBatch inserts every chunk in one transaction`() {
            transaction {
                // Given
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/test.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )

                // When — batched path used by RagIndexingService instead of N createChunk calls
                val inserted = repository.createChunksBatch(
                    projectRoot = "/test/project",
                    listOf(
                        ChunkInsert(fileId, 0, "chunk 0", 1, 5),
                        ChunkInsert(fileId, 1, "chunk 1", 6, 10),
                        ChunkInsert(fileId, 2, "chunk 2", 11, 15)
                    )
                )

                // Then — all rows persisted, order/content preserved (intent: indexing must
                // not silently drop chunks when we batch the insert).
                assertEquals(3, inserted)
                val chunks = repository.getChunksForFile("/test/project", fileId).sortedBy { it.chunkIndex }
                assertEquals(3, chunks.size)
                assertEquals("chunk 1", chunks[1].content)
            }
        }

        @Test
        fun `createChunksBatch on empty list is a no-op`() {
            transaction {
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/empty.kt",
                    fileHash = "hash",
                    fileSize = 0,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )

                assertEquals(0, repository.createChunksBatch("/test/project", emptyList()))
                assertEquals(0, repository.getChunksForFile("/test/project", fileId).size)
            }
        }
    }

    @Nested
    inner class DeleteTests {

        @Test
        fun `should delete chunks for file`() {
            transaction {
                // Given
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/test.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )
                repository.createChunk("/test/project", fileId, 0, "chunk 1", 1, 5)
                repository.createChunk("/test/project", fileId, 1, "chunk 2", 6, 10)

                // When
                val deleted = repository.deleteChunksForFile("/test/project", fileId)

                // Then
                assertEquals(2, deleted)
            }
        }
    }

    @Nested
    inner class EmbeddingBatchTests {

        @Test
        fun `createEmbeddingsBatch inserts an embedding per chunk`() {
            transaction {
                // Given
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/emb.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )
                val c0 = repository.createChunk("/test/project", fileId, 0, "chunk 0", 1, 5)
                val c1 = repository.createChunk("/test/project", fileId, 1, "chunk 1", 6, 10)
                val model = "ollama/nomic-embed-text"

                // When — batched path used by RagEmbeddingService instead of N createEmbedding calls
                val inserted = repository.createEmbeddingsBatch(
                    projectRoot = "/test/project",
                    listOf(
                        EmbeddingInsert(c0, model, byteArrayOf(1, 2, 3, 4), 4),
                        EmbeddingInsert(c1, model, byteArrayOf(5, 6, 7, 8), 4)
                    )
                )

                // Then — every chunk ends up with an embedding (intent: batching must not
                // drop embeddings, or RAG search silently loses recall).
                assertEquals(2, inserted)
                assertNotNull(repository.getEmbedding("/test/project", c0, model))
                assertNotNull(repository.getEmbedding("/test/project", c1, model))
            }
        }

        @Test
        fun `createEmbeddingsBatch ignores a duplicate (chunkId, model)`() {
            transaction {
                // Given an existing embedding
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/emb2.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )
                val c0 = repository.createChunk("/test/project", fileId, 0, "chunk 0", 1, 5)
                val model = "ollama/nomic-embed-text"
                repository.createEmbedding("/test/project", c0, model, byteArrayOf(1, 2), 2)

                // When re-inserting the same (chunkId, model) — must not throw (INSERT OR IGNORE,
                // matching createEmbedding's semantics during concurrent re-index).
                repository.createEmbeddingsBatch("/test/project", listOf(EmbeddingInsert(c0, model, byteArrayOf(9, 9), 2)))

                // Then the original survives.
                assertNotNull(repository.getEmbedding("/test/project", c0, model))
            }
        }
    }

    @Nested
    inner class AtomicReindexTests {

        @Test
        fun `a failed chunk insert leaves the previous chunks and fingerprint untouched`() {
            // No outer transaction here on purpose: the point is what survives a commit boundary.
            val fileId = repository.createIndexedFile(
                projectRoot = "/test/project",
                filePath = "/a.kt",
                fileHash = "old",
                checksum = "old",
                fileSize = 10,
                lastModified = 1L,
                mimeType = "text/x-kotlin"
            )
            repository.createChunk("/test/project", fileId, 0, "old chunk", 1, 5)

            // A reindex that dies halfway through writing the new chunks (here: a duplicate
            // chunk index violating uk_file_chunk).
            assertFailsWith<Exception> {
                repository.upsertIndexedFileWithChunks(
                    existingFileId = fileId,
                    projectRoot = "/test/project",
                    filePath = "/a.kt",
                    fileHash = "new",
                    checksum = "new",
                    fileSize = 20,
                    lastModified = 2L
                ) { id ->
                    listOf(
                        ChunkInsert(id, 0, "new chunk", 1, 5),
                        ChunkInsert(id, 0, "duplicate index", 6, 10)
                    )
                }
            }

            // Nothing may be half-committed: a file left with a fresh checksum and no chunks is
            // classified as unchanged forever, so it never gets reindexed.
            assertEquals(listOf("old chunk"), repository.getChunksForFile("/test/project", fileId).map { it.content })
            assertEquals("old", repository.getIndexedFile("/test/project", fileId)?.checksum)
        }
    }

    @Nested
    inner class MissingEmbeddingTests {

        @Test
        fun `getChunksWithoutEmbeddings returns only chunks lacking an embedding for the model`() {
            transaction {
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/missing.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )
                val embedded = repository.createChunk("/test/project", fileId, 0, "embedded chunk", 1, 5)
                val missing = repository.createChunk("/test/project", fileId, 1, "missing chunk", 6, 10)
                val model = "ollama/nomic-embed-text"

                repository.createEmbedding("/test/project", embedded, model, byteArrayOf(1, 2, 3, 4), 4)
                // An embedding for ANOTHER model must not satisfy the requested model
                repository.createEmbedding("/test/project", missing, "other-model", byteArrayOf(9, 9), 2)

                val result = repository.getChunksWithoutEmbeddings("/test/project", model)

                assertEquals(listOf(missing), result.map { it.id })
            }
        }

        @Test
        fun `getChunkIdsByIndexForFile maps chunkIndex to id`() {
            transaction {
                val fileId = repository.createIndexedFile(
                    projectRoot = "/test/project",
                    filePath = "/map.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )
                val c0 = repository.createChunk("/test/project", fileId, 0, "chunk 0", 1, 5)
                val c1 = repository.createChunk("/test/project", fileId, 1, "chunk 1", 6, 10)

                assertEquals(mapOf(0 to c0, 1 to c1), repository.getChunkIdsByIndexForFile("/test/project", fileId))
            }
        }

        @Test
        fun `the similarity scan and the text lookup read the same rows the index holds`() {
            transaction {
                val root = "/test/project"
                val fileId = repository.createIndexedFile(
                    projectRoot = root,
                    filePath = "/scan.kt",
                    fileHash = "hash",
                    fileSize = 100,
                    lastModified = System.currentTimeMillis(),
                    mimeType = "text/x-kotlin"
                )
                val first = repository.createChunk(root, fileId, 0, "same text", 1, 5)
                val second = repository.createChunk(root, fileId, 1, "same text", 6, 10)
                val other = repository.createChunk(root, fileId, 2, "other text", 11, 15)
                listOf(first, second, other).forEach {
                    repository.createEmbedding(root, it, "model", byteArrayOf(it.toByte(), 0, 0, 0), 1)
                }

                val scanned = repository.getEmbeddingsBatch(root, "model", limit = 10)
                assertEquals(listOf(first, second, other), scanned.map { it.chunkId })
                assertEquals(listOf(first, second, other), scanned.map { it.vector[0].toInt() })

                val locations = repository.getChunkLocations(root, listOf(first, second, other)).associateBy { it.id }
                assertEquals(locations.getValue(first).contentHash, locations.getValue(second).contentHash)
                assertNotEquals(locations.getValue(first).contentHash, locations.getValue(other).contentHash)
                assertEquals(11, locations.getValue(other).startLine)

                assertEquals(mapOf(other to "other text"), repository.getChunkContents(root, listOf(other)))
            }
        }
    }
}
