package pl.jclab.refio.core.services

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import pl.jclab.refio.core.db.DocIndexingStatus
import pl.jclab.refio.core.db.DocSourceType
import pl.jclab.refio.core.db.DocumentationSource
import pl.jclab.refio.core.db.repositories.DocumentationRepository
import pl.jclab.refio.core.db.repositories.RagRepository
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Indexing documentation again must not cost the user the index they had: when the site cannot be
 * read (a certificate nobody vouches for, no connection), the source says why and the old pages stay.
 */
class DocumentationIndexingServiceTest {

    private val root = "/project"
    private val url = "https://docs.example/guide"
    private val documentation = mockk<DocumentationRepository>(relaxed = true)
    private val rag = mockk<RagRepository>(relaxed = true) { every { getIndexedFileByPath(any(), any()) } returns null }
    private val fetcher = mockk<DocumentFetcher>()
    private val service = DocumentationIndexingService(documentation, rag, fetcher = fetcher)

    private fun source(status: DocIndexingStatus, pages: Int) = DocumentationSource(
        id = 7, projectRoot = root, url = url, sourceType = DocSourceType.URL, filePath = null, title = null,
        description = null, status = status, errorMessage = null, crawlDepth = 1, pagesIndexed = pages,
        totalPages = pages, lastIndexed = null, createdAt = 1L, updatedAt = 1L,
    )

    private fun page(address: String, body: String) =
        DocumentFetcher.FetchResult(address, 200, "text/html", "<html><body>$body</body></html>")

    private fun unreadable(address: String) =
        DocumentFetcher.FetchResult(address, 0, null, "", error = "PKIX path building failed")

    private fun reindex() = runBlocking {
        every { documentation.createOrGetDocSource(any(), any(), any()) } returns source(DocIndexingStatus.INDEXED, 12)
        service.indexDocumentation(root, url, crawlDepth = 1, replaceExisting = true).collect()
    }

    @Test
    fun `a site that cannot be read ends as failed with the reason and keeps the old pages`() {
        every { fetcher.fetch(any()) } answers { unreadable(firstArg()) }

        val failure = assertThrows<IllegalStateException> { reindex() }

        assertTrue(failure.message!!.contains("PKIX path building failed"), failure.message)
        verify {
            documentation.updateDocSource(
                root, 7, DocIndexingStatus.FAILED, any(), any(), any(), match { it.contains("PKIX path building failed") },
            )
        }
        verify(exactly = 0) { rag.deleteIndexedFilesBySourceUrl(any(), any()) }
    }

    @Test
    fun `a start page without text ends as failed and keeps the old pages`() {
        every { fetcher.fetch(url) } returns page(url, "")

        assertThrows<IllegalStateException> { reindex() }

        verify(exactly = 0) { rag.deleteIndexedFilesBySourceUrl(any(), any()) }
    }

    @Test
    fun `the old pages are replaced once the start page was read`() {
        every { fetcher.fetch(url) } returns page(url, "New text")

        reindex()

        verifyOrder {
            fetcher.fetch(url)
            rag.deleteIndexedFilesBySourceUrl(root, url)
            documentation.updateDocSource(root, 7, DocIndexingStatus.INDEXED, any(), 1, any(), any())
        }
    }

    @Test
    fun `one unreadable page further down does not fail the whole site`() {
        every { fetcher.fetch(any()) } answers { unreadable(firstArg()) }
        every { fetcher.fetch(url) } returns page(url, "Start <a href=\"https://docs.example/broken\">more</a>")

        reindex()

        verify { fetcher.fetch("https://docs.example/broken") }
        verify { documentation.updateDocSource(root, 7, DocIndexingStatus.INDEXED, any(), 1, any(), any()) }
    }

    @Test
    fun `pages kept after a failed reindex can still be searched`() {
        val expected = mapOf(
            source(DocIndexingStatus.INDEXED, 0) to true,
            source(DocIndexingStatus.FAILED, 12) to true,
            source(DocIndexingStatus.FAILED, 0) to false,
            source(DocIndexingStatus.PENDING, 0) to false,
        )

        expected.forEach { (source, searchable) ->
            assertEquals(searchable, source.searchable, "${source.status}, ${source.pagesIndexed} pages")
        }
    }
}
