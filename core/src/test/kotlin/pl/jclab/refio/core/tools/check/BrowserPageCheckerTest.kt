package pl.jclab.refio.core.tools.check

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * The browser tests run against the Chrome, Edge or Chromium installed on the machine and are
 * skipped where there is none; the rules around them run everywhere.
 */
class BrowserPageCheckerTest {

    @TempDir
    lateinit var root: Path

    private fun page(name: String, html: String): Path = root.resolve(name).also { Files.writeString(it, html) }

    private fun requireBrowser() = assumeTrue(BrowserLocator.find() != null, "no Chrome, Edge or Chromium installed")

    @Test
    fun `an error that happens only after a few animation frames is found, with its line`() {
        requireBrowser()
        val file = page("game.html", """
            <!DOCTYPE html><html><body><canvas id="c"></canvas>
            <script>
            class Game {
              #frame = 0;
              constructor() { this.ctx = document.getElementById('c').getContext('2d'); }
              loop() { this.#frame++; if (this.#frame > 5) this.drawPlayr(); requestAnimationFrame(() => this.loop()); }
              drawPlayer() { this.ctx.fillRect(0, 0, 1, 1); }
            }
            new Game().loop();
            </script></body></html>
        """.trimIndent())

        val result = BrowserPageChecker(root).check(file, "game.html", allowNetwork = false)

        assertEquals(CheckStatus.ERRORS, result.status, "result: $result")
        val problem = result.problems.first { it.message.contains("drawPlayr") }
        assertEquals(6, problem.line)
        assertEquals("game.html", problem.file)
    }

    @Test
    fun `an error in a key handler is found because the check presses keys`() {
        requireBrowser()
        val file = page("keys.html", """
            <!DOCTYPE html><html><body><script>
            document.addEventListener('keydown', e => { if (e.key === 'ArrowLeft') player.x -= 1; });
            </script></body></html>
        """.trimIndent())

        val result = BrowserPageChecker(root).check(file, "keys.html", allowNetwork = false)

        assertTrue(result.problems.any { it.message.contains("player is not defined") }, "result: $result")
    }

    @Test
    fun `a correct page with modules, a local script and a 2d canvas is clean`() {
        requireBrowser()
        Files.writeString(root.resolve("util.js"), "export const speed = 2;")
        Files.writeString(root.resolve("helper.js"), "window.helper = () => 1;")
        val file = page("ok.html", """
            <!DOCTYPE html><html><head><link rel="stylesheet" href="style.css"></head><body><canvas id="c"></canvas>
            <script src="helper.js"></script>
            <script type="module">
            import { speed } from './util.js';
            const ctx = document.getElementById('c').getContext('2d');
            let x = 0;
            function loop() { x += speed * helper(); ctx.clearRect(0, 0, 300, 150); ctx.fillRect(x % 300, 10, 5, 5); requestAnimationFrame(loop); }
            loop();
            document.addEventListener('keydown', e => { x = 0; });
            </script></body></html>
        """.trimIndent())
        Files.writeString(root.resolve("style.css"), "body { margin: 0 }")

        val result = BrowserPageChecker(root).check(file, "ok.html", allowNetwork = false)

        assertEquals(CheckStatus.CLEAN, result.status, "result: $result")
    }

    @Test
    fun `console error and a missing local script are reported`() {
        requireBrowser()
        val file = page("broken.html", """
            <!DOCTYPE html><html><body>
            <script src="missing.js"></script>
            <script>console.error('state is broken');</script>
            </body></html>
        """.trimIndent())

        val result = BrowserPageChecker(root).check(file, "broken.html", allowNetwork = false)

        assertTrue(result.problems.any { it.message.contains("state is broken") }, "result: $result")
        assertTrue(result.problems.any { it.message.contains("missing.js") }, "result: $result")
    }

    @Test
    fun `the page cannot read dot files or files outside the project through a symlink`(@TempDir outside: Path) {
        requireBrowser()
        Files.writeString(root.resolve(".env"), "SECRET=1")
        Files.writeString(outside.resolve("secret.txt"), "SECRET=2")
        val linked = runCatching { Files.createSymbolicLink(root.resolve("linked.txt"), outside.resolve("secret.txt")) }.isSuccess
        val file = page("probe.html", """
            <!DOCTYPE html><html><body><script>
            for (const name of ['.env', 'linked.txt']) {
              fetch(name).then(r => r.text().then(t => console.error(name + ' ' + r.status + ' ' + t)));
            }
            </script></body></html>
        """.trimIndent())

        val result = BrowserPageChecker(root).check(file, "probe.html", allowNetwork = false)

        assertTrue(result.problems.any { it.message.contains(".env 404") }, "result: $result")
        if (linked) {
            assertTrue(result.problems.any { it.message.contains("linked.txt 404") }, "result: $result")
        }
        assertTrue(result.problems.none { it.message.contains("SECRET") }, "result: $result")
    }

    @Test
    fun `with no-egress a page cannot open a websocket or fetch, even to this machine`() {
        assertPageCannotReachThisMachine(allowNetwork = false, host = "127.0.0.1")
    }

    @Test
    fun `with the network allowed a page still cannot reach services on this machine`() {
        assertPageCannotReachThisMachine(allowNetwork = true, host = "127.0.0.1")
        assertPageCannotReachThisMachine(allowNetwork = true, host = "localhost")
    }

    @Test
    fun `local and private network addresses are recognised`() {
        listOf(
            "http://localhost:8080/", "http://app.localhost/", "ws://127.0.0.1:1/", "http://10.1.2.3/",
            "https://192.168.5.60:11434/api", "http://172.20.0.1/", "http://169.254.169.254/latest", "http://[::1]:80/",
            "http://user@127.0.0.1/", "http://[::ffff:127.0.0.1]/", "http://[::ffff:7f00:1]:8080/", "http://0.0.0.0/",
        ).forEach { assertTrue(BrowserPageChecker.isLocalAddress(it), it) }
        listOf("https://cdn.example.com/lib.js", "https://172.32.0.1/", "https://unpkg.com/three")
            .forEach { assertFalse(BrowserPageChecker.isLocalAddress(it), it) }
    }

    private fun assertPageCannotReachThisMachine(allowNetwork: Boolean, host: String) {
        requireBrowser()
        java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 200
            val connections = java.util.concurrent.atomic.AtomicInteger()
            val listener = Thread {
                while (!server.isClosed) {
                    runCatching { server.accept().close(); connections.incrementAndGet() }
                }
            }.apply { isDaemon = true; start() }
            val port = server.localPort
            val file = page("leak.html", """
                <!DOCTYPE html><html><body><script>
                try { new WebSocket('ws://$host:$port/'); } catch (e) {}
                fetch('http://$host:$port/x').catch(() => {});
                </script></body></html>
            """.trimIndent())

            BrowserPageChecker(root).check(file, "leak.html", allowNetwork = allowNetwork)

            server.close()
            listener.join(1000)
            assertEquals(0, connections.get(), "the page reached $host (network allowed: $allowNetwork)")
        }
    }

    @Test
    fun `a page that needs a library from the internet is not checked when no-egress is on`() {
        val file = page("gui.html", """
            <html><head><script src="https://cdn.jsdelivr.net/npm/dat.gui@0.7.9/build/dat.gui.min.js"></script></head>
            <body><script>new dat.GUI();</script></body></html>
        """.trimIndent())

        val result = BrowserPageChecker(root, findBrowser = { error("must not start a browser") }).check(file, "gui.html", allowNetwork = false)

        assertEquals(CheckStatus.NOT_CHECKED, result.status)
        assertTrue(result.note!!.contains("no-egress"))
    }

    @Test
    fun `no browser on the machine is not checked`() {
        val file = page("a.html", "<html><body></body></html>")

        val result = BrowserPageChecker(root, findBrowser = { null }).check(file, "a.html", allowNetwork = true)

        assertEquals(CheckStatus.NOT_CHECKED, result.status)
        assertTrue(result.note!!.contains("REFIO_BROWSER"))
    }

    @Test
    fun `links to other sites are not resources the page loads`() {
        assertNull(BrowserPageChecker.externalReference("""<a href="https://example.com">site</a><link rel="canonical" href="https://example.com/">"""))
        assertEquals(
            "https://cdn.example.com/lib.js",
            BrowserPageChecker.externalReference("""<script src="https://cdn.example.com/lib.js"></script>"""),
        )
        assertEquals(
            "https://unpkg.com/three@0.160.0/build/three.module.js",
            BrowserPageChecker.externalReference("""<script type="module">import * as THREE from 'https://unpkg.com/three@0.160.0/build/three.module.js';</script>"""),
        )
        assertEquals(
            "https://fonts.googleapis.com/css2?family=Inter",
            BrowserPageChecker.externalReference("""<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Inter">"""),
        )
    }

    @Test
    fun `REFIO_BROWSER wins over the usual install places`() {
        val custom = Path.of("/opt/custom/chrome")
        val found = BrowserLocator.find(
            env = { if (it == "REFIO_BROWSER") custom.toString() else null },
            osName = "Linux",
            exists = { it == custom },
        )
        assertEquals(custom, found)
    }

    @Test
    fun `a PATH entry that is not a valid path is skipped instead of breaking the search`() {
        val good = Path.of("/opt/browsers")
        val found = BrowserLocator.find(
            env = { if (it == "PATH") "/bad\u0000dir" + java.io.File.pathSeparator + good else null },
            osName = "Linux",
            exists = { it == good.resolve("chromium") },
        )
        assertEquals(good.resolve("chromium"), found)
    }
}
