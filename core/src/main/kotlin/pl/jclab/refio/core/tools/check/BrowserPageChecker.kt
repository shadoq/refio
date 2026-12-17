package pl.jclab.refio.core.tools.check

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import pl.jclab.refio.core.logging.dualLogger
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private val logger = dualLogger("BrowserPageChecker")

/**
 * Opens an HTML page in the Chrome, Edge or Chromium already installed on the machine (headless,
 * driven over the DevTools protocol), presses a few keys, clicks the middle of the page, and
 * reports uncaught exceptions, `console.error` calls and files that failed to load.
 *
 * Why a real browser: the JavaScript engine of HtmlUnit (already a dependency) rejects `class`,
 * `async`/`await` and ES modules, so nearly every modern page would fail on code that is fine.
 *
 * The page is served from a made-up origin, [ORIGIN], answered from disk by request
 * interception, not opened as `file://`: Chrome blocks ES module imports from `file://`, and
 * interception is also where requests to the internet are let through or refused. Only files
 * inside [projectRoot] are served.
 */
class BrowserPageChecker(
    private val projectRoot: Path,
    private val findBrowser: () -> Path? = { BrowserLocator.find() },
    private val loadTimeoutMs: Long = 15_000,
    private val runAfterLoadMs: Long = 1_500,
    private val runAfterInputMs: Long = 1_000,
) {

    fun check(page: Path, displayPath: String, allowNetwork: Boolean): CheckStepResult {
        val root = runCatching { projectRoot.toRealPath() }.getOrElse { projectRoot.toAbsolutePath().normalize() }
        val pagePath = runCatching { page.toRealPath() }.getOrElse { page.toAbsolutePath().normalize() }
        if (!pagePath.startsWith(root)) {
            return CheckStepResult.notChecked(STEP, listOf(displayPath), "page is outside the project")
        }
        val html = runCatching { Files.readString(pagePath) }.getOrElse {
            return CheckStepResult.notChecked(STEP, listOf(displayPath), "cannot read the page: ${it.message}")
        }
        if (!allowNetwork) {
            externalReference(html)?.let { url ->
                return CheckStepResult.notChecked(
                    STEP, listOf(displayPath),
                    "the page loads $url from the internet and no-egress mode is on; without it the page cannot run as written",
                )
            }
        }
        val browser = findBrowser() ?: return CheckStepResult.notChecked(
            STEP, listOf(displayPath),
            "no Chrome, Edge or Chromium found; set REFIO_BROWSER to the browser's executable to enable this step",
        )
        return try {
            BrowserSession(browser, root, allowNetwork).use { session ->
                val pageUrl = ORIGIN + root.relativize(pagePath).joinToString("/") { encodeSegment(it.toString()) }
                val problems = session.run(pageUrl, displayPath)
                CheckStepResult.of(STEP, listOf(displayPath), problems)
            }
        } catch (e: Exception) {
            logger.warn { "[CHECK] browser run failed for $displayPath: ${e.message}" }
            CheckStepResult.notChecked(STEP, listOf(displayPath), "browser could not run the page: ${e.message}")
        }
    }

    private inner class BrowserSession(
        browser: Path,
        private val root: Path,
        private val allowNetwork: Boolean,
    ) : AutoCloseable {
        private val profile: Path = Files.createTempDirectory("refio-check-browser")
        private val process: Process
        private val socket: WebSocket
        private val nextId = AtomicInteger(1)
        private val pending = ConcurrentHashMap<Int, CompletableFuture<JsonObject>>()
        private val problems = mutableListOf<CodeProblem>()
        private val loaded = CountDownLatch(1)
        private lateinit var displayPath: String
        @Volatile private var sessionId: String? = null

        init {
            process = ProcessBuilder(
                listOf(browser.toString()) + (if (allowNetwork) LOCAL_BLOCK_FLAGS else NO_EGRESS_FLAGS) + listOf(
                "--headless=new",
                "--remote-debugging-port=0",
                "--user-data-dir=$profile",
                "--no-first-run",
                "--no-default-browser-check",
                "--disable-extensions",
                "--disable-sync",
                "--disable-background-networking",
                "--disable-component-update",
                "--mute-audio",
                "--autoplay-policy=no-user-gesture-required",
                "--window-size=1280,800",
                "about:blank",
            )).redirectErrorStream(true).start()
            val endpoint = readDevToolsEndpoint(process)
            socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create(endpoint), Listener())
                .get(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }

        fun run(pageUrl: String, displayPath: String): List<CodeProblem> {
            this.displayPath = displayPath
            val target = call("Target.createTarget", JsonObject().apply { addProperty("url", "about:blank") })
            val attached = call("Target.attachToTarget", JsonObject().apply {
                addProperty("targetId", target.get("targetId").asString)
                addProperty("flatten", true)
            })
            sessionId = attached.get("sessionId").asString
            call("Fetch.enable", JsonObject().apply {
                add("patterns", JsonArray().apply { add(JsonObject().apply { addProperty("urlPattern", "*") }) })
            })
            // Request interception does not see WebSocket connections.
            if (allowNetwork) {
                call("Page.addScriptToEvaluateOnNewDocument", JsonObject().apply { addProperty("source", LOCAL_WEBSOCKET_GUARD) })
            } else {
                call("Network.enable")
                call("Network.setBlockedURLs", JsonObject().apply {
                    add("urls", JsonArray().apply { add("ws://*"); add("wss://*") })
                })
            }
            call("Runtime.enable")
            call("Log.enable")
            call("Page.enable")
            call("Page.navigate", JsonObject().apply { addProperty("url", pageUrl) })

            if (!loaded.await(loadTimeoutMs, TimeUnit.MILLISECONDS)) {
                record(CodeProblem(displayPath, null, null,
                    "the page did not finish loading within ${loadTimeoutMs / 1000} s (an endless loop in a script, or a file that never arrives?)"))
                return snapshot()
            }
            Thread.sleep(runAfterLoadMs)
            pressKeysAndClick()
            Thread.sleep(runAfterInputMs)
            return snapshot()
        }

        private fun snapshot(): List<CodeProblem> = synchronized(problems) { problems.distinct().take(MAX_PROBLEMS) }

        private fun record(problem: CodeProblem) {
            synchronized(problems) { problems += problem }
        }

        private fun pressKeysAndClick() {
            for (key in KEYS) {
                for (type in listOf("keyDown", "keyUp")) {
                    callQuietly("Input.dispatchKeyEvent", JsonObject().apply {
                        addProperty("type", type)
                        addProperty("key", key.key)
                        addProperty("code", key.code)
                        addProperty("windowsVirtualKeyCode", key.keyCode)
                        if (type == "keyDown" && key.text != null) addProperty("text", key.text)
                    })
                }
            }
            for (type in listOf("mousePressed", "mouseReleased")) {
                callQuietly("Input.dispatchMouseEvent", JsonObject().apply {
                    addProperty("type", type)
                    addProperty("x", 640)
                    addProperty("y", 400)
                    addProperty("button", "left")
                    addProperty("clickCount", 1)
                })
            }
        }

        private fun call(method: String, params: JsonObject = JsonObject()): JsonObject {
            val id = nextId.getAndIncrement()
            val future = CompletableFuture<JsonObject>()
            pending[id] = future
            val message = JsonObject().apply {
                addProperty("id", id)
                addProperty("method", method)
                add("params", params)
                if (!isBrowserLevel(method)) sessionId?.let { addProperty("sessionId", it) }
            }
            sendRaw(message.toString())
            val reply = future.get(COMMAND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            reply.getAsJsonObject("error")?.let { throw IllegalStateException("$method: ${it.get("message")?.asString}") }
            return reply.getAsJsonObject("result") ?: JsonObject()
        }

        private fun callQuietly(method: String, params: JsonObject) {
            runCatching { call(method, params) }.onFailure { logger.debug { "[CHECK] $method failed: ${it.message}" } }
        }

        private fun send(method: String, params: JsonObject) {
            val message = JsonObject().apply {
                addProperty("id", nextId.getAndIncrement())
                addProperty("method", method)
                add("params", params)
                if (!isBrowserLevel(method)) sessionId?.let { addProperty("sessionId", it) }
            }
            sendRaw(message.toString())
        }

        /**
         * The JDK WebSocket allows one outstanding send at a time, and both the caller's thread and
         * the listener (answering intercepted requests) send.
         */
        private fun sendRaw(text: String) {
            synchronized(socket) { socket.sendText(text, true).get(COMMAND_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
        }

        /** Commands for the browser as a whole go without the page's session id. */
        private fun isBrowserLevel(method: String) = method.startsWith("Target.") || method.startsWith("Browser.")

        fun onMessage(message: JsonObject) {
            message.get("id")?.takeIf { !it.isJsonNull }?.let { id ->
                pending.remove(id.asInt)?.complete(message)
                return
            }
            val params = message.getAsJsonObject("params") ?: return
            when (message.get("method")?.asString) {
                "Fetch.requestPaused" -> onRequest(params)
                "Page.loadEventFired" -> loaded.countDown()
                "Runtime.exceptionThrown" -> onException(params.getAsJsonObject("exceptionDetails"))
                "Runtime.consoleAPICalled" -> onConsole(params)
                "Log.entryAdded" -> onLogEntry(params.getAsJsonObject("entry"))
            }
        }

        private fun onRequest(params: JsonObject) {
            val requestId = params.get("requestId").asString
            val url = params.getAsJsonObject("request").get("url").asString
            if (url.startsWith(ORIGIN)) {
                val relative = URLDecoder.decode(url.removePrefix(ORIGIN).substringBefore('?').substringBefore('#'), "UTF-8")
                val file = servableFile(relative)
                when {
                    file != null -> fulfill(requestId, 200, mimeType(file), Files.readAllBytes(file))
                    relative == "favicon.ico" -> fulfill(requestId, 204, "image/x-icon", ByteArray(0))
                    else -> fulfill(requestId, 404, "text/plain", ByteArray(0))
                }
            } else if (url.startsWith("data:") || url.startsWith("blob:") || (allowNetwork && !isLocalAddress(url))) {
                send("Fetch.continueRequest", JsonObject().apply { addProperty("requestId", requestId) })
            } else {
                send("Fetch.failRequest", JsonObject().apply {
                    addProperty("requestId", requestId)
                    addProperty("errorReason", "BlockedByClient")
                })
                val why = if (allowNetwork) "pages may not reach this machine or the local network" else "no-egress mode is on"
                record(CodeProblem(displayPath, null, null, "request to $url blocked: $why"))
            }
        }

        /**
         * The file behind [relative], or null when it must not reach the page: outside the project
         * once symlinks are resolved (a page that may talk to the internet could send it away), or
         * under a dot-named file or folder (`.env`, `.git`, `.refio`), which no page needs.
         */
        private fun servableFile(relative: String): Path? {
            if (relative.split('/', '\\').any { it.startsWith(".") && it != "." && it != ".." }) return null
            val real = runCatching { root.resolve(relative).toRealPath() }.getOrNull() ?: return null
            if (!real.startsWith(root) || !Files.isRegularFile(real)) return null
            if (root.relativize(real).any { it.toString().startsWith(".") }) return null
            return real
        }

        private fun fulfill(requestId: String, status: Int, contentType: String, body: ByteArray) {
            send("Fetch.fulfillRequest", JsonObject().apply {
                addProperty("requestId", requestId)
                addProperty("responseCode", status)
                add("responseHeaders", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("name", "Content-Type")
                        addProperty("value", contentType)
                    })
                })
                addProperty("body", Base64.getEncoder().encodeToString(body))
            })
        }

        private fun onException(details: JsonObject?) {
            details ?: return
            val description = details.getAsJsonObject("exception")?.get("description")?.asString
            val message = (description ?: details.get("text")?.asString ?: "uncaught exception").lineSequence().first()
            record(problemAt(details.get("url")?.asString, details.get("lineNumber")?.asInt, details.get("columnNumber")?.asInt,
                "uncaught $message".replace("uncaught Uncaught", "uncaught")))
        }

        private fun onConsole(params: JsonObject) {
            val type = params.get("type")?.asString
            if (type != "error" && type != "assert") return
            val text = params.getAsJsonArray("args")?.joinToString(" ") { arg ->
                val obj = arg.asJsonObject
                obj.get("value")?.let { if (it.isJsonPrimitive) it.asString else it.toString() }
                    ?: obj.get("description")?.asString
                    ?: obj.get("type")?.asString.orEmpty()
            }.orEmpty()
            val frame = params.getAsJsonObject("stackTrace")?.getAsJsonArray("callFrames")?.firstOrNull()?.asJsonObject
            record(problemAt(frame?.get("url")?.asString, frame?.get("lineNumber")?.asInt, frame?.get("columnNumber")?.asInt,
                "console.$type: ${text.take(MESSAGE_CHARS)}"))
        }

        private fun onLogEntry(entry: JsonObject?) {
            entry ?: return
            if (entry.get("level")?.asString != "error") return
            // Script errors also arrive as Runtime.exceptionThrown; the log adds what that misses,
            // chiefly local files that failed to load (a wrong <script src> path).
            if (entry.get("source")?.asString == "javascript") return
            val url = entry.get("url")?.asString
            val text = entry.get("text")?.asString.orEmpty()
            if (url != null && url.startsWith(ORIGIN)) {
                record(CodeProblem(displayPath, null, null, "$text: ${url.removePrefix(ORIGIN)}"))
            } else if (allowNetwork) {
                record(CodeProblem(displayPath, null, null, "$text${url?.let { ": $it" }.orEmpty()}"))
            }
        }

        /** Maps a browser URL and 0-based position back to a project file and 1-based position. */
        private fun problemAt(url: String?, line: Int?, column: Int?, message: String): CodeProblem {
            val file = when {
                url == null || url.isBlank() -> displayPath
                url.startsWith(ORIGIN) -> URLDecoder.decode(url.removePrefix(ORIGIN), "UTF-8")
                else -> url
            }
            return CodeProblem(file, line?.plus(1), column?.plus(1), message.take(MESSAGE_CHARS))
        }

        override fun close() {
            runCatching { send("Browser.close", JsonObject()) }
            runCatching { socket.abort() }
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.descendants().forEach { it.destroyForcibly() }
                process.destroyForcibly()
                process.waitFor(5, TimeUnit.SECONDS)
            }
            deleteQuietly(profile.toFile())
        }

        private inner class Listener : WebSocket.Listener {
            private val buffer = StringBuilder()

            override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                buffer.append(data)
                if (last) {
                    val text = buffer.toString()
                    buffer.setLength(0)
                    runCatching { onMessage(JsonParser.parseString(text).asJsonObject) }
                        .onFailure { logger.debug { "[CHECK] bad DevTools message: ${it.message}" } }
                }
                webSocket.request(1)
                return null
            }
        }
    }

    private data class Key(val key: String, val code: String, val keyCode: Int, val text: String? = null)

    companion object {
        const val STEP = "browser"
        const val ORIGIN = "http://refio-check.local/"
        private const val MAX_PROBLEMS = 20
        private const val MESSAGE_CHARS = 300
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val COMMAND_TIMEOUT_MS = 10_000L
        private const val STARTUP_TIMEOUT_MS = 20_000L

        /**
         * No-egress at the browser's own network layer, under the request interception: every
         * connection goes to a proxy port nobody listens on (loopback included), host names do
         * not resolve, and WebRTC may not send UDP around the proxy. The page itself is served by
         * interception and never reaches the network.
         */
        private val NO_EGRESS_FLAGS = listOf(
            "--proxy-server=127.0.0.1:9",
            "--proxy-bypass-list=<-loopback>",
            "--host-resolver-rules=MAP * ~NOTFOUND",
            "--force-webrtc-ip-handling-policy=disable_non_proxied_udp",
        )

        private val IPV4_LITERAL = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

        /**
         * With the network allowed, a proxy rule sends every connection to this machine or a
         * private network (WebSocket included, which request interception does not see, and names
         * that resolve to such addresses) to a port nobody listens on; the rest goes direct.
         */
        private val LOCAL_BLOCK_PAC = """
            function FindProxyForURL(url, host) {
              var dead = "PROXY 127.0.0.1:9";
              host = host.toLowerCase();
              if (host.charAt(0) == "[") host = host.substring(1, host.length - 1);
              if (host == "localhost" || dnsDomainIs(host, ".localhost")) return dead;
              // Any IPv6 literal: mapped forms hide IPv4 addresses, and pages do not need them.
              if (host.indexOf(":") >= 0) return dead;
              var ip = /^[0-9]+(\.[0-9]+){3}$/.test(host) ? host : dnsResolve(host);
              // A name without an IPv4 address could still lead to a local IPv6 one.
              if (!ip) return dead;
              var nets = [["127.0.0.0", "255.0.0.0"], ["10.0.0.0", "255.0.0.0"], ["172.16.0.0", "255.240.0.0"],
                          ["192.168.0.0", "255.255.0.0"], ["169.254.0.0", "255.255.0.0"], ["0.0.0.0", "255.0.0.0"]];
              for (var i = 0; i < nets.length; i++) if (isInNet(ip, nets[i][0], nets[i][1])) return dead;
              return "DIRECT";
            }
        """.trimIndent()

        /**
         * With the network allowed, the proxy rule above does not stop WebSocket connections
         * (checked with Edge), so the page's WebSocket refuses this machine and private networks.
         * Code in a worker is not covered; the page under check is the agent's own, not hostile.
         */
        private val LOCAL_WEBSOCKET_GUARD = """
            (() => {
              const Native = window.WebSocket;
              const local = /^(localhost|.*\.localhost|127\.|10\.|192\.168\.|169\.254\.|0\.|172\.(1[6-9]|2[0-9]|3[01])\.|\[)/i;
              window.WebSocket = new Proxy(Native, {
                construct(target, args) {
                  const host = new URL(String(args[0]), location.href).hostname;
                  if (local.test(host)) {
                    throw new DOMException('WebSocket to ' + host + ' blocked: pages may not reach this machine or the local network', 'SecurityError');
                  }
                  return Reflect.construct(target, args);
                }
              });
            })();
        """.trimIndent()

        private val LOCAL_BLOCK_FLAGS = listOf(
            "--proxy-pac-url=data:application/x-ns-proxy-autoconfig;base64," +
                Base64.getEncoder().encodeToString(LOCAL_BLOCK_PAC.toByteArray()),
            "--proxy-bypass-list=<-loopback>",
        )

        /**
         * True when [url] names this machine or a private network by its address, which a checked
         * page must not reach even when the network is allowed: it could call local services or
         * send them project files. A public name that resolves to such an address is not caught.
         */
        internal fun isLocalAddress(url: String): Boolean {
            val host = try {
                URI(url).rawAuthority?.substringAfterLast('@')?.lowercase() ?: return false
            } catch (e: Exception) {
                return true
            }
            // Every IPv6 literal counts as local: mapped forms such as [::ffff:127.0.0.1] hide
            // an IPv4 address, and a page has no need to name a public IPv6 address directly.
            if (host.startsWith("[")) return true
            val name = host.substringBefore(':')
            if (name == "localhost" || name.endsWith(".localhost")) return true
            if (!IPV4_LITERAL.matches(name)) return false
            val address = runCatching { java.net.InetAddress.getByName(name) }.getOrNull() ?: return true
            return address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress || address.isAnyLocalAddress
        }

        private val KEYS = listOf(
            Key("Enter", "Enter", 13, "\r"),
            Key(" ", "Space", 32, " "),
            Key("ArrowRight", "ArrowRight", 39),
            Key("ArrowLeft", "ArrowLeft", 37),
            Key("ArrowUp", "ArrowUp", 38),
            Key("ArrowDown", "ArrowDown", 40),
        )

        private val EXTERNAL_REFERENCE = Regex(
            """(?:src|href)\s*=\s*["']?((?:https?:)?//[^"'\s>]+)|\bimport\b[^;\n]*?["']((?:https?:)?//[^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )

        /** First URL on another host that the page loads as a script, style or module, or null. */
        internal fun externalReference(html: String): String? =
            EXTERNAL_REFERENCE.findAll(html)
                .mapNotNull { match -> match.groupValues.drop(1).firstOrNull { it.isNotEmpty() } }
                // A plain link (<a href>) is not loaded by the page; only resources matter, and
                // telling them apart reliably needs the markup context, so links to other sites
                // in anchors are filtered by the tag they sit in.
                .firstOrNull { url -> isLoadedResource(html, url) }

        private fun isLoadedResource(html: String, url: String): Boolean {
            val at = html.indexOf(url)
            if (at < 0) return false
            val tagStart = html.lastIndexOf('<', at)
            if (tagStart < 0) return true
            val tag = html.substring(tagStart + 1).takeWhile { it.isLetter() }.lowercase()
            return when (tag) {
                "a", "" -> false
                "link" -> {
                    val tagText = html.substring(tagStart, html.indexOf('>', at).let { if (it < 0) html.length else it })
                    Regex("""rel\s*=\s*["']?(stylesheet|modulepreload|preload)""", RegexOption.IGNORE_CASE).containsMatchIn(tagText)
                }
                else -> true
            }
        }

        private fun readDevToolsEndpoint(process: Process): String {
            val found = CompletableFuture<String>()
            val reader = Thread {
                runCatching {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        if (!found.isDone) {
                            Regex("DevTools listening on (ws://\\S+)").find(line)?.let { found.complete(it.groupValues[1]) }
                        }
                    }
                }
                found.completeExceptionally(IllegalStateException("the browser exited before opening its DevTools port"))
            }
            reader.isDaemon = true
            reader.start()
            return found.get(STARTUP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }

        private fun mimeType(file: Path): String = when (file.fileName.toString().substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html; charset=utf-8"
            "js", "mjs", "cjs" -> "text/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "json", "map" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "wasm" -> "application/wasm"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "txt" -> "text/plain; charset=utf-8"
            else -> "application/octet-stream"
        }

        private fun encodeSegment(segment: String): String =
            java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

        private fun deleteQuietly(dir: File) {
            // The browser can hold files in its profile for a moment after exiting on Windows.
            repeat(3) {
                if (!dir.exists() || dir.deleteRecursively()) return
                Thread.sleep(300)
            }
        }
    }
}

/** Finds an installed Chromium-based browser: REFIO_BROWSER first, then the usual install places and PATH. */
object BrowserLocator {
    fun find(
        env: (String) -> String? = System::getenv,
        osName: String = System.getProperty("os.name"),
        exists: (Path) -> Boolean = { Files.isRegularFile(it) && Files.isExecutable(it) },
    ): Path? {
        env("REFIO_BROWSER")?.takeIf { it.isNotBlank() }?.let { configured ->
            return pathOrNull(configured)?.takeIf(exists)
        }
        val os = osName.lowercase()
        val candidates = mutableListOf<Path>()
        if (os.contains("windows")) {
            listOfNotNull(env("ProgramFiles"), env("ProgramFiles(x86)"), env("LOCALAPPDATA")).forEach { base ->
                candidates.addAll(listOfNotNull(
                    pathOrNull(base, "Google", "Chrome", "Application", "chrome.exe"),
                    pathOrNull(base, "Microsoft", "Edge", "Application", "msedge.exe"),
                    pathOrNull(base, "Chromium", "Application", "chrome.exe"),
                ))
            }
        } else if (os.contains("mac")) {
            candidates.add(Path.of("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"))
            candidates.add(Path.of("/Applications/Chromium.app/Contents/MacOS/Chromium"))
            candidates.add(Path.of("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"))
        }
        val names = listOf("google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge", "chrome", "msedge")
        env("PATH")?.split(File.pathSeparatorChar)?.filter { it.isNotBlank() }?.forEach { dir ->
            names.forEach { name ->
                pathOrNull(dir, name)?.let { candidates.add(it) }
                if (os.contains("windows")) pathOrNull(dir, "$name.exe")?.let { candidates.add(it) }
            }
        }
        return candidates.firstOrNull(exists)
    }

    // PATH and the other variables may hold entries no Path accepts (a `\\?\` prefix, a stray
    // character); such an entry names no browser and must not end the search.
    private fun pathOrNull(first: String, vararg more: String): Path? =
        try { Path.of(first, *more) } catch (e: java.nio.file.InvalidPathException) { null }
}
