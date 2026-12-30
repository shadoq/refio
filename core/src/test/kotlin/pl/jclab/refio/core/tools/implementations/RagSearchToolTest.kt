package pl.jclab.refio.core.tools.implementations

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import pl.jclab.refio.core.services.RagSearchService
import pl.jclab.refio.core.services.rag.RagSearchConfig
import java.nio.file.Path
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RagSearchToolTest {

    private val service = mockk<RagSearchService> {
        coEvery { search(any(), any(), any(), any<RagSearchConfig>()) } returns emptyList()
    }
    private var ragEnabled = true
    private val tool = RagSearchTool(service, "nomic-embed-text", Path.of("."), ragEnabled = { ragEnabled })

    @Test
    fun `switching RAG off takes rag_search away from the model without a restart`() {
        assertTrue(tool.isAvailable)

        ragEnabled = false

        assertFalse(tool.isAvailable)
    }

    @Test
    fun `a call that still arrives while RAG is off does not search the index`() = runTest {
        ragEnabled = false

        val result = tool.execute(mapOf("query" to "login flow"))

        assertFalse(result.success)
        coVerify(exactly = 0) { service.search(any(), any(), any(), any<RagSearchConfig>()) }
    }
}
