package pl.jclab.refio.core.db.repositories

import pl.jclab.refio.core.db.*
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.SqlExpressionBuilder.notInList
import org.jetbrains.exposed.sql.statements.api.ExposedBlob
import org.jetbrains.exposed.sql.transactions.transaction
import java.security.MessageDigest

/** One chunk row for [RagRepository.createChunksBatch]. */
data class ChunkInsert(
    val fileId: Int,
    val chunkIndex: Int,
    val content: String,
    val startLine: Int?,
    val endLine: Int?,
    val startChar: Int? = null,
    val endChar: Int? = null,
    val metadata: String? = null
)

/**
 * One embedding row for [RagRepository.createEmbeddingsBatch]. Plain class (not data)
 * because it holds a [ByteArray] — no value-equality needed and it sidesteps the
 * array-in-data-class warning.
 */
class EmbeddingInsert(
    val chunkId: Int,
    val model: String,
    val vector: ByteArray,
    val dimensions: Int
)

/** What the similarity scan reads of one embedding. */
class EmbeddingVector(val id: Int, val chunkId: Int, val vector: ByteArray)

/** What ranking needs of a chunk without its text; equal [contentHash] means equal text. */
data class ChunkLocation(
    val id: Int,
    val fileId: Int,
    val startLine: Int?,
    val endLine: Int?,
    val contentHash: String
)

/**
 * Repository for RAG (Retrieval-Augmented Generation) operations.
 *
 * Provides CRUD operations for:
 * - Indexed files
 * - Chunks
 * - Embeddings
 *
 * All operations are isolated per project via projectRoot (not taskId); each project's rows live
 * in that project's own database file.
 */
class RagRepository {

    companion object {
        /**
         * Ceiling for ids bound into a single `IN (...)` clause. sqlite-jdbc rejects a statement
         * with more than 32766 variables, and older SQLite builds cap at 999, so batched lookups
         * are windowed well below both.
         */
        private const val MAX_IN_LIST_SIZE = 900
    }

    /** Every query runs against the file that holds [projectRoot]'s index (see [RagDatabases]). */
    private fun <T> tx(projectRoot: String, block: Transaction.() -> T): T =
        transaction(RagDatabases.forProject(projectRoot)) { block() }

    // ========== Indexed Files Operations ==========

    /**
     * Create indexed file record
     */
    fun createIndexedFile(
        projectRoot: String,
        filePath: String,
        fileHash: String,
        checksum: String? = null,
        fileSize: Long,
        mimeType: String?,
        lastModified: Long,
        contentType: RagContentType = RagContentType.PROJECT_CODE,
        sourceUrl: String? = null,
        metadata: String? = null
    ): Int = tx(projectRoot) {
        IndexFilesTable.insertAndGetId {
            it[IndexFilesTable.projectRoot] = projectRoot
            it[IndexFilesTable.filePath] = filePath
            it[IndexFilesTable.fileHash] = fileHash
            it[IndexFilesTable.fileSize] = fileSize
            it[IndexFilesTable.checksum] = checksum
            it[IndexFilesTable.mimeType] = mimeType
            it[IndexFilesTable.lastModified] = lastModified
            it[IndexFilesTable.contentType] = contentType
            it[IndexFilesTable.sourceUrl] = sourceUrl
            it[IndexFilesTable.metadata] = metadata
        }.value
    }

    /**
     * Update indexed file (for incremental reindexing)
     */
    fun updateIndexedFile(
        projectRoot: String,
        fileId: Int,
        fileHash: String,
        checksum: String? = null,
        fileSize: Long,
        lastModified: Long,
        metadata: String? = null
    ): Int = tx(projectRoot) {
        IndexFilesTable.update({ IndexFilesTable.id eq fileId }) {
            it[IndexFilesTable.fileHash] = fileHash
            it[IndexFilesTable.checksum] = checksum
            it[IndexFilesTable.fileSize] = fileSize
            it[IndexFilesTable.lastModified] = lastModified
            it[indexedAt] = System.currentTimeMillis()
            if (metadata != null) {
                it[IndexFilesTable.metadata] = metadata
            }
        }
        fileId
    }

    /**
     * Create or refresh one indexed file together with all of its chunks in a SINGLE transaction.
     *
     * Indexing used to run this as three independent transactions: commit the new checksum,
     * delete the old chunks, insert the new ones. Losing the process between them (IDE closed,
     * kill) left the file row carrying an up-to-date checksum with zero chunks under it, and
     * since indexing classifies files by checksum alone that file was reported as unchanged by
     * every later run - a permanent hole in the index that only a manual Clear Index could fix.
     * The mirror case (new checksum, stale chunks) was just as durable.
     *
     * Doing all of it in one transaction makes the replacement atomic: either the file has its
     * new fingerprint together with its new chunks, or nothing changed at all and the next run
     * reindexes it. The inner repository calls join this transaction (Exposed nests by default),
     * so this also costs one writer-lock acquisition instead of three.
     *
     * On the refresh path only the fingerprint columns are written - path, mime type, content
     * type and source URL keep their stored values, matching [updateIndexedFile].
     *
     * @param existingFileId row to refresh, or null to create a new file row
     * @param chunks builds the chunk rows once the file id is known
     * @return the file id
     */
    fun upsertIndexedFileWithChunks(
        existingFileId: Int?,
        projectRoot: String,
        filePath: String,
        fileHash: String,
        checksum: String? = null,
        fileSize: Long,
        mimeType: String? = null,
        lastModified: Long,
        contentType: RagContentType = RagContentType.PROJECT_CODE,
        sourceUrl: String? = null,
        metadata: String? = null,
        chunks: (fileId: Int) -> List<ChunkInsert>
    ): Int = tx(projectRoot) {
        val fileId = if (existingFileId != null) {
            updateIndexedFile(
                projectRoot = projectRoot,
                fileId = existingFileId,
                fileHash = fileHash,
                checksum = checksum,
                fileSize = fileSize,
                lastModified = lastModified,
                metadata = metadata
            )
            deleteChunksForFile(projectRoot, existingFileId)
            existingFileId
        } else {
            createIndexedFile(
                projectRoot = projectRoot,
                filePath = filePath,
                fileHash = fileHash,
                checksum = checksum,
                fileSize = fileSize,
                mimeType = mimeType,
                lastModified = lastModified,
                contentType = contentType,
                sourceUrl = sourceUrl,
                metadata = metadata
            )
        }

        createChunksBatch(projectRoot, chunks(fileId))
        fileId
    }

    /**
     * Update indexed file metadata JSON (nullable to allow clearing).
     */
    fun updateIndexedFileMetadata(projectRoot: String, fileId: Int, metadata: String?) = tx(projectRoot) {
        IndexFilesTable.update({ IndexFilesTable.id eq fileId }) {
            it[IndexFilesTable.metadata] = metadata
        }
    }

    /**
     * Get indexed files for project (isolated per project root)
     */
    fun getIndexedFiles(
        projectRoot: String,
        contentType: RagContentType? = null
    ): List<IndexFile> = tx(projectRoot) {
        var query = IndexFilesTable.selectAll().where { IndexFilesTable.projectRoot eq projectRoot }

        if (contentType != null) {
            query = query.andWhere { IndexFilesTable.contentType eq contentType }
        }

        query.map { mapIndexFile(it) }
    }

    /**
     * Get indexed file by ID
     */
    fun getIndexedFile(projectRoot: String, fileId: Int): IndexFile? = tx(projectRoot) {
        IndexFilesTable.selectAll().where { IndexFilesTable.id eq fileId }
            .map { mapIndexFile(it) }
            .firstOrNull()
    }

    /**
     * Get indexed files by IDs in batch (OPTIMIZATION for RAG search)
     * Fetches multiple files in a single query instead of N individual queries
     */
    fun getFilesBatch(projectRoot: String, fileIds: List<Int>): List<IndexFile> = tx(projectRoot) {
        if (fileIds.isEmpty()) {
            return@tx emptyList()
        }

        fileIds.chunked(MAX_IN_LIST_SIZE).flatMap { window ->
            IndexFilesTable.selectAll().where { IndexFilesTable.id inList window }
                .map { mapIndexFile(it) }
        }
    }

    /**
     * Get indexed file by path (for checking if already indexed)
     */
    fun getIndexedFileByPath(projectRoot: String, filePath: String): IndexFile? = tx(projectRoot) {
        IndexFilesTable.selectAll()
            .where { (IndexFilesTable.projectRoot eq projectRoot) and (IndexFilesTable.filePath eq filePath) }
            .map { mapIndexFile(it) }
            .firstOrNull()
    }

    /**
     * Get indexed files by source URLs (for documentation)
     */
    fun getIndexedFilesBySourceUrls(projectRoot: String, sourceUrls: List<String>): List<IndexFile> = tx(projectRoot) {
        if (sourceUrls.isEmpty()) {
            return@tx emptyList()
        }

        IndexFilesTable.selectAll()
            .where { IndexFilesTable.sourceUrl inList sourceUrls }
            .orderBy(IndexFilesTable.indexedAt to SortOrder.DESC)
            .map { mapIndexFile(it) }
    }

    /**
     * Delete indexed file and cascading chunks/embeddings
     */
    fun deleteIndexedFile(projectRoot: String, fileId: Int) = tx(projectRoot) {
        IndexFilesTable.deleteWhere { IndexFilesTable.id eq fileId }
    }

    /**
     * Delete all indexed files for project (cleanup)
     */
    fun deleteIndexedFilesForProject(projectRoot: String) = tx(projectRoot) {
        IndexFilesTable.deleteWhere { IndexFilesTable.projectRoot eq projectRoot }
    }

    /**
     * Delete indexed files by sourceUrl (for documentation cleanup)
     */
    fun deleteIndexedFilesBySourceUrl(projectRoot: String, sourceUrl: String) = tx(projectRoot) {
        IndexFilesTable.deleteWhere {
            (contentType eq RagContentType.DOCUMENTATION) and
            (IndexFilesTable.sourceUrl eq sourceUrl)
        }
    }

    // ========== Chunks Operations ==========

    /**
     * Create chunk
     */
    fun createChunk(
        projectRoot: String,
        fileId: Int,
        chunkIndex: Int,
        content: String,
        startLine: Int?,
        endLine: Int?,
        startChar: Int? = null,
        endChar: Int? = null,
        metadata: String? = null
    ): Int = tx(projectRoot) {
        val contentHash = calculateContentHash(content)

        IndexChunksTable.insertAndGetId {
            it[IndexChunksTable.fileId] = fileId
            it[IndexChunksTable.chunkIndex] = chunkIndex
            it[IndexChunksTable.content] = content
            it[IndexChunksTable.contentHash] = contentHash
            it[IndexChunksTable.startLine] = startLine
            it[IndexChunksTable.endLine] = endLine
            it[IndexChunksTable.startChar] = startChar
            it[IndexChunksTable.endChar] = endChar
            it[IndexChunksTable.metadata] = metadata
        }.value
    }

    /**
     * Insert all chunks of a file in ONE transaction via batchInsert. Replaces N
     * per-chunk [createChunk] calls (N separate writer-lock acquisitions) with a single
     * lock acquisition — cuts the SQLite write pressure that contends with agent tool
     * writes during background indexing. Returns the number of rows inserted.
     */
    fun createChunksBatch(projectRoot: String, chunks: List<ChunkInsert>): Int = tx(projectRoot) {
        if (chunks.isEmpty()) return@tx 0
        IndexChunksTable.batchInsert(chunks) { c ->
            this[IndexChunksTable.fileId] = c.fileId
            this[IndexChunksTable.chunkIndex] = c.chunkIndex
            this[IndexChunksTable.content] = c.content
            this[IndexChunksTable.contentHash] = calculateContentHash(c.content)
            this[IndexChunksTable.startLine] = c.startLine
            this[IndexChunksTable.endLine] = c.endLine
            this[IndexChunksTable.startChar] = c.startChar
            this[IndexChunksTable.endChar] = c.endChar
            this[IndexChunksTable.metadata] = c.metadata
        }.size
    }

    /**
     * Update chunk metadata JSON (nullable to allow clearing).
     */
    fun updateChunkMetadata(projectRoot: String, chunkId: Int, metadata: String?) = tx(projectRoot) {
        IndexChunksTable.update({ IndexChunksTable.id eq chunkId }) {
            it[IndexChunksTable.metadata] = metadata
        }
    }

    /**
     * Get chunk by ID
     */
    fun getChunk(projectRoot: String, chunkId: Int): IndexChunk? = tx(projectRoot) {
        IndexChunksTable.selectAll().where { IndexChunksTable.id eq chunkId }
            .map { mapIndexChunk(it) }
            .firstOrNull()
    }

    /** Where each of [chunkIds] sits, without loading its text. */
    fun getChunkLocations(projectRoot: String, chunkIds: List<Int>): List<ChunkLocation> = tx(projectRoot) {
        chunkIds.chunked(MAX_IN_LIST_SIZE).flatMap { window ->
            IndexChunksTable
                .select(
                    IndexChunksTable.id,
                    IndexChunksTable.fileId,
                    IndexChunksTable.startLine,
                    IndexChunksTable.endLine,
                    IndexChunksTable.contentHash
                )
                .where { IndexChunksTable.id inList window }
                .map {
                    ChunkLocation(
                        id = it[IndexChunksTable.id].value,
                        fileId = it[IndexChunksTable.fileId],
                        startLine = it[IndexChunksTable.startLine],
                        endLine = it[IndexChunksTable.endLine],
                        contentHash = it[IndexChunksTable.contentHash]
                    )
                }
        }
    }

    /** Text of each of [chunkIds] that still exists. */
    fun getChunkContents(projectRoot: String, chunkIds: List<Int>): Map<Int, String> = tx(projectRoot) {
        chunkIds.chunked(MAX_IN_LIST_SIZE).flatMap { window ->
            IndexChunksTable
                .select(IndexChunksTable.id, IndexChunksTable.content)
                .where { IndexChunksTable.id inList window }
                .map { it[IndexChunksTable.id].value to it[IndexChunksTable.content] }
        }.toMap()
    }

    /**
     * File ids of a project that currently have at least one chunk row.
     *
     * Lets indexing spot a file whose chunks are missing even though its checksum looks current
     * - the state an interrupted reindex used to leave behind - and rebuild it instead of
     * trusting the checksum. Also heals indexes already broken that way, since nothing else
     * reconciles them.
     */
    fun getFileIdsWithChunks(
        projectRoot: String,
        contentType: RagContentType? = null
    ): Set<Int> = tx(projectRoot) {
        val query = IndexChunksTable
            .innerJoin(IndexFilesTable, { fileId }, { IndexFilesTable.id })
            .select(IndexChunksTable.fileId)
            .where { IndexFilesTable.projectRoot eq projectRoot }

        val filtered = if (contentType != null) {
            query.andWhere { IndexFilesTable.contentType eq contentType }
        } else {
            query
        }

        filtered.withDistinct().map { it[IndexChunksTable.fileId] }.toSet()
    }

    /**
     * Get chunks for file
     */
    fun getChunksForFile(projectRoot: String, fileId: Int): List<IndexChunk> = tx(projectRoot) {
        IndexChunksTable.selectAll().where { IndexChunksTable.fileId eq fileId }
            .orderBy(IndexChunksTable.chunkIndex to SortOrder.ASC)
            .map { mapIndexChunk(it) }
    }

    /**
     * Get chunks for project
     */
    fun getChunksForProject(projectRoot: String): List<IndexChunk> = tx(projectRoot) {
        IndexChunksTable
            .innerJoin(IndexFilesTable, { fileId }, { IndexFilesTable.id })
            .selectAll().where { IndexFilesTable.projectRoot eq projectRoot }
            .map { mapIndexChunk(it) }
    }

    /**
     * Get chunks without embeddings for specific model
     */
    fun getChunksWithoutEmbeddings(projectRoot: String, model: String): List<IndexChunk> = tx(projectRoot) {
        // SQL anti-join: LEFT JOIN embeddings (per model) and keep rows without a match.
        // Avoids materializing every embedded chunk id in memory and shipping a giant
        // NOT IN list back to SQLite.
        IndexChunksTable
            .innerJoin(IndexFilesTable, { fileId }, { IndexFilesTable.id })
            .join(
                EmbeddingsTable,
                JoinType.LEFT,
                additionalConstraint = {
                    (EmbeddingsTable.chunkId eq IndexChunksTable.id) and (EmbeddingsTable.model eq model)
                }
            )
            .select(IndexChunksTable.columns)
            .where {
                (IndexFilesTable.projectRoot eq projectRoot) and EmbeddingsTable.id.isNull()
            }
            .map { mapIndexChunk(it) }
    }

    /**
     * Lightweight chunkIndex -> chunk id lookup for one file (no content column loaded).
     * Used to attach batch-inserted embeddings to their freshly batch-inserted chunks.
     */
    fun getChunkIdsByIndexForFile(projectRoot: String, fileId: Int): Map<Int, Int> = tx(projectRoot) {
        IndexChunksTable
            .select(IndexChunksTable.id, IndexChunksTable.chunkIndex)
            .where { IndexChunksTable.fileId eq fileId }
            .associate { it[IndexChunksTable.chunkIndex] to it[IndexChunksTable.id].value }
    }

    /**
     * Delete chunks for file (for reindexing)
     */
    fun deleteChunksForFile(projectRoot: String, fileId: Int) = tx(projectRoot) {
        IndexChunksTable.deleteWhere { IndexChunksTable.fileId eq fileId }
    }

    /**
     * Delete all chunks for project (cleanup)
     */
    fun deleteChunksForProject(projectRoot: String) = tx(projectRoot) {
        val fileIds = IndexFilesTable
            .selectAll()
            .where { IndexFilesTable.projectRoot eq projectRoot }
            .map { it[IndexFilesTable.id].value }

        if (fileIds.isNotEmpty()) {
            IndexChunksTable.deleteWhere { fileId inList fileIds }
        }
    }

    // ========== Embeddings Operations ==========

    /**
     * Create embedding.
     *
     * Uses INSERT OR IGNORE: if the parent chunk has been concurrently deleted
     * (FK violation) or the (chunkId, model) unique key already exists, the
     * insert is silently skipped and `null` is returned. This avoids spamming
     * the log with `SQLITE_CONSTRAINT_FOREIGNKEY` exceptions during concurrent
     * RAG index refreshes (FileAnalyzerService re-indexes while another caller
     * may have evicted the file row).
     */
    fun createEmbedding(
        projectRoot: String,
        chunkId: Int,
        model: String,
        vector: ByteArray,
        dimensions: Int
    ): Int? = tx(projectRoot) {
        EmbeddingsTable.insertIgnoreAndGetId {
            it[EmbeddingsTable.chunkId] = chunkId
            it[EmbeddingsTable.model] = model
            it[EmbeddingsTable.vector] = ExposedBlob(vector)
            it[EmbeddingsTable.dimensions] = dimensions
        }?.value
    }

    /**
     * Insert a batch of embeddings in ONE transaction (INSERT OR IGNORE per row, same
     * semantics as [createEmbedding]). Replaces N per-chunk [createEmbedding] calls during
     * background embedding generation with a single writer-lock acquisition. Returns the
     * number of rows the batch attempted (duplicates ignored by SQLite are not subtracted).
     */
    fun createEmbeddingsBatch(projectRoot: String, items: List<EmbeddingInsert>): Int = tx(projectRoot) {
        if (items.isEmpty()) return@tx 0
        EmbeddingsTable.batchInsert(items, ignore = true) { e ->
            this[EmbeddingsTable.chunkId] = e.chunkId
            this[EmbeddingsTable.model] = e.model
            this[EmbeddingsTable.vector] = ExposedBlob(e.vector)
            this[EmbeddingsTable.dimensions] = e.dimensions
        }.size
    }

    /**
     * Get embedding for chunk and model
     */
    fun getEmbedding(projectRoot: String, chunkId: Int, model: String): Embedding? = tx(projectRoot) {
        EmbeddingsTable.selectAll().where { (EmbeddingsTable.chunkId eq chunkId) and (EmbeddingsTable.model eq model) }
            .map { mapEmbedding(it) }
            .firstOrNull()
    }

    /**
     * Get all embeddings for project and model (for search)
     */
    fun getEmbeddings(
        projectRoot: String,
        model: String,
        contentType: RagContentType? = null
    ): List<Embedding> = tx(projectRoot) {
        val query = EmbeddingsTable
            .innerJoin(IndexChunksTable, { chunkId }, { IndexChunksTable.id })
            .innerJoin(IndexFilesTable, { IndexChunksTable.fileId }, { IndexFilesTable.id })
            .selectAll().where { (IndexFilesTable.projectRoot eq projectRoot) and (EmbeddingsTable.model eq model) }

        val filtered = if (contentType != null) {
            query.andWhere { IndexFilesTable.contentType eq contentType }
        } else {
            query
        }

        filtered.map(::mapEmbedding)
    }

    fun countEmbeddings(
        projectRoot: String,
        model: String,
        contentType: RagContentType? = null
    ): Int = tx(projectRoot) {
        val query = EmbeddingsTable
            .innerJoin(IndexChunksTable, { chunkId }, { IndexChunksTable.id })
            .innerJoin(IndexFilesTable, { IndexChunksTable.fileId }, { IndexFilesTable.id })
            .selectAll().where { (IndexFilesTable.projectRoot eq projectRoot) and (EmbeddingsTable.model eq model) }

        val filtered = if (contentType != null) {
            query.andWhere { IndexFilesTable.contentType eq contentType }
        } else {
            query
        }

        filtered.count().toInt()
    }

    fun getEmbeddingsBatch(
        projectRoot: String,
        model: String,
        contentType: RagContentType? = null,
        afterId: Int = 0,
        limit: Int
    ): List<EmbeddingVector> = tx(projectRoot) {
        // Keyset pagination (id > afterId) instead of OFFSET so paging over a large
        // embedding table stays O(page) per query rather than scanning skipped rows.
        val query = EmbeddingsTable
            .innerJoin(IndexChunksTable, { chunkId }, { IndexChunksTable.id })
            .innerJoin(IndexFilesTable, { IndexChunksTable.fileId }, { IndexFilesTable.id })
            .select(EmbeddingsTable.id, EmbeddingsTable.chunkId, EmbeddingsTable.vector)
            .where {
                (IndexFilesTable.projectRoot eq projectRoot) and
                    (EmbeddingsTable.model eq model) and
                    (EmbeddingsTable.id greater afterId)
            }

        val filtered = if (contentType != null) {
            query.andWhere { IndexFilesTable.contentType eq contentType }
        } else {
            query
        }

        filtered
            .orderBy(EmbeddingsTable.id to SortOrder.ASC)
            .limit(limit)
            .map {
                EmbeddingVector(
                    id = it[EmbeddingsTable.id].value,
                    chunkId = it[EmbeddingsTable.chunkId],
                    vector = it[EmbeddingsTable.vector].bytes
                )
            }
    }

    /**
     * Get embeddings for file
     */
    fun getEmbeddingsForFile(projectRoot: String, fileId: Int, model: String? = null): List<Embedding> = tx(projectRoot) {
        val chunks = IndexChunksTable
            .selectAll()
            .where { IndexChunksTable.fileId eq fileId }
            .map { it[IndexChunksTable.id].value }

        if (chunks.isEmpty()) {
            return@tx emptyList()
        }

        var query = EmbeddingsTable.selectAll().where { EmbeddingsTable.chunkId inList chunks }

        if (model != null) {
            query = query.andWhere { EmbeddingsTable.model eq model }
        }

        query.map { mapEmbedding(it) }
    }

    /**
     * Delete embeddings for chunk
     */
    fun deleteEmbeddingsForChunk(projectRoot: String, chunkId: Int) = tx(projectRoot) {
        EmbeddingsTable.deleteWhere { EmbeddingsTable.chunkId eq chunkId }
    }

    /**
     * Delete all embeddings for project (cleanup)
     */
    fun deleteEmbeddingsForProject(projectRoot: String) = tx(projectRoot) {
        val chunkIds = IndexChunksTable
            .innerJoin(IndexFilesTable, { fileId }, { IndexFilesTable.id })
            .selectAll()
            .where { IndexFilesTable.projectRoot eq projectRoot }
            .map { it[IndexChunksTable.id].value }

        if (chunkIds.isNotEmpty()) {
            EmbeddingsTable.deleteWhere { chunkId inList chunkIds }
        }
    }

    /**
     * Get the contentHash for a specific chunk.
     */
    fun getChunkContentHash(projectRoot: String, chunkId: Int): String? = tx(projectRoot) {
        IndexChunksTable.selectAll().where { IndexChunksTable.id eq chunkId }
            .map { it[IndexChunksTable.contentHash] }
            .firstOrNull()
    }

    /**
     * Get all chunk IDs that have embeddings for a given model in a project.
     */
    fun getEmbeddingChunkIds(projectRoot: String, model: String): Set<Int> = tx(projectRoot) {
        EmbeddingsTable
            .innerJoin(IndexChunksTable, { chunkId }, { IndexChunksTable.id })
            .innerJoin(IndexFilesTable, { IndexChunksTable.fileId }, { IndexFilesTable.id })
            .select(EmbeddingsTable.chunkId)
            .where { (IndexFilesTable.projectRoot eq projectRoot) and (EmbeddingsTable.model eq model) }
            .map { it[EmbeddingsTable.chunkId] }
            .toSet()
    }

    // ========== Statistics ==========

    /**
     * Get RAG statistics for project
     */
    fun getStatistics(projectRoot: String): RagStatistics = tx(projectRoot) {
        val filesCount = IndexFilesTable
            .selectAll().where { IndexFilesTable.projectRoot eq projectRoot }
            .count()

        val chunksCount = IndexChunksTable
            .innerJoin(IndexFilesTable, { fileId }, { IndexFilesTable.id })
            .selectAll().where { IndexFilesTable.projectRoot eq projectRoot }
            .count()

        val embeddingsCount = EmbeddingsTable
            .innerJoin(IndexChunksTable, { chunkId }, { IndexChunksTable.id })
            .innerJoin(IndexFilesTable, { IndexChunksTable.fileId }, { IndexFilesTable.id })
            .selectAll().where { IndexFilesTable.projectRoot eq projectRoot }
            .count()

        RagStatistics(
            filesCount = filesCount.toInt(),
            chunksCount = chunksCount.toInt(),
            embeddingsCount = embeddingsCount.toInt()
        )
    }

    // ========== Helper Methods ==========

    private fun mapIndexFile(row: ResultRow) = IndexFile(
        id = row[IndexFilesTable.id].value,
        projectRoot = row[IndexFilesTable.projectRoot],
        filePath = row[IndexFilesTable.filePath],
        fileHash = row[IndexFilesTable.fileHash],
        checksum = row[IndexFilesTable.checksum],
        fileSize = row[IndexFilesTable.fileSize],
        mimeType = row[IndexFilesTable.mimeType],
        metadata = row[IndexFilesTable.metadata],
        contentType = row[IndexFilesTable.contentType],
        sourceUrl = row[IndexFilesTable.sourceUrl],
        indexedAt = row[IndexFilesTable.indexedAt],
        lastModified = row[IndexFilesTable.lastModified]
    )

    private fun mapIndexChunk(row: ResultRow) = IndexChunk(
        id = row[IndexChunksTable.id].value,
        fileId = row[IndexChunksTable.fileId],
        chunkIndex = row[IndexChunksTable.chunkIndex],
        content = row[IndexChunksTable.content],
        contentHash = row[IndexChunksTable.contentHash],
        metadata = row[IndexChunksTable.metadata],
        startLine = row[IndexChunksTable.startLine],
        endLine = row[IndexChunksTable.endLine],
        startChar = row[IndexChunksTable.startChar],
        endChar = row[IndexChunksTable.endChar],
        createdAt = row[IndexChunksTable.createdAt]
    )

    private fun mapEmbedding(row: ResultRow) = Embedding(
        id = row[EmbeddingsTable.id].value,
        chunkId = row[EmbeddingsTable.chunkId],
        model = row[EmbeddingsTable.model],
        vector = row[EmbeddingsTable.vector].bytes,
        dimensions = row[EmbeddingsTable.dimensions],
        createdAt = row[EmbeddingsTable.createdAt]
    )

    private fun calculateContentHash(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(content.toByteArray())
        return hash.joinToString("") { "%02x".format(it) }
    }
}

/**
 * RAG statistics data class
 */
data class RagStatistics(
    val filesCount: Int,
    val chunksCount: Int,
    val embeddingsCount: Int
)
