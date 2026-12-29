package pl.jclab.refio.core.services

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Test
import pl.jclab.refio.testutil.testNetworkPolicy
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An error or redirect answer comes as HTML too, but its text is not the documentation the user asked for. */
class DocumentFetcherStatusTest {

    private fun fetch(status: Int, location: String? = null, noEgress: Boolean = false): DocumentFetcher.FetchResult {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val bytes = "<html><body>answer with status $status</body></html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html")
            location?.let { exchange.responseHeaders.add("Location", it) }
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            return DocumentFetcher(testNetworkPolicy(noEgress = noEgress), jsWaitMs = 0)
                .fetch("http://127.0.0.1:${server.address.port}/docs")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `an error page of the server is not taken for the documentation`() {
        for (status in listOf(403, 404, 503)) {
            val fetched = fetch(status)

            assertTrue(fetched.error.orEmpty().contains("$status"), "$status: ${fetched.error}")
            assertEquals("", fetched.html)
        }
    }

    @Test
    fun `a redirect that no-egress does not follow is reported with its target`() {
        val fetched = fetch(301, location = "/docs/", noEgress = true)

        assertTrue(fetched.error.orEmpty().contains("301") && fetched.error.orEmpty().contains("/docs/"), fetched.error)
        assertEquals("", fetched.html)
    }

    @Test
    fun `a page the server returns is read`() {
        val fetched = fetch(200)

        assertEquals(null, fetched.error)
        assertTrue(fetched.html.contains("answer with status 200"))
    }
}
