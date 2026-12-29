package pl.jclab.refio.core.services

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.testutil.testNetworkPolicy
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A server nobody vouches for must not be able to put text into the documentation index. */
class DocumentFetcherTlsTest {

    @Test
    fun `a page served with a self-signed certificate is not fetched`(@TempDir tempDir: Path) {
        val served = AtomicInteger(0)
        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(selfSignedContext(tempDir))
        server.createContext("/") { exchange ->
            served.incrementAndGet()
            val bytes = "<html><body>injected</body></html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val fetcher = DocumentFetcher(testNetworkPolicy(noEgress = false), jsWaitMs = 0)

            val fetched = fetcher.fetch("https://127.0.0.1:${server.address.port}/guide")

            assertTrue(fetched.html.isBlank(), fetched.html)
            assertTrue(fetched.error!!.isNotBlank(), "the user has to learn why nothing was indexed")
            assertEquals(0, served.get())
        } finally {
            server.stop(0)
        }
    }

    private fun selfSignedContext(dir: Path): SSLContext {
        val store = dir.resolve("server.p12")
        val password = "changeit"
        val keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString()
        val process = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
            "-dname", "CN=127.0.0.1", "-ext", "san=ip:127.0.0.1", "-validity", "2",
            "-storetype", "PKCS12", "-keystore", store.toString(), "-storepass", password, "-keypass", password
        ).redirectErrorStream(true).redirectOutput(dir.resolve("keytool.log").toFile()).start()
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "keytool did not finish")
        assertEquals(0, process.exitValue())

        val keys = KeyStore.getInstance("PKCS12")
        Files.newInputStream(store).use { keys.load(it, password.toCharArray()) }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        managers.init(keys, password.toCharArray())
        return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
    }
}
