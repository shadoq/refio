package pl.jclab.refio.core.context.providers

import pl.jclab.refio.core.context.*
import pl.jclab.refio.core.llm.NoEgressViolationException
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.security.NetworkPolicy
import pl.jclab.refio.core.security.UrlPolicy
import io.ktor.client.*
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.URL

private val logger = dualLogger("UrlContextProvider")
private const val MAX_REDIRECTS = 5

/**
 * Provider for web content from URLs.
 *
 * Usage: @url:https://example.com
 * Fetches and includes web page content.
 *
 * Note: Uses Ktor HttpClient for HTTP requests.
 */
class UrlContextProvider(
    private val networkPolicyFor: (workspacePath: String) -> NetworkPolicy,
    private val urlPolicy: UrlPolicy,
    httpEngine: HttpClientEngine? = null
) : BaseContextProvider() {

    override val description = ContextProviderDescription(
        title = "url",
        displayTitle = "url",
        description = "Fetch content from web URLs",
        type = ProviderType.QUERY,
        icon = "🌐"
    )

    private val client = httpEngine?.let { HttpClient(it) { configure() } }
        ?: HttpClient(CIO) {
            configure()
            // Add timeouts to prevent hanging
            engine {
                requestTimeout = 30000  // 30 seconds
                endpoint {
                    connectTimeout = 5000  // 5 seconds
                    socketTimeout = 25000  // 25 seconds
                }
            }
        }

    private fun HttpClientConfig<*>.configure() {
        // Redirects are followed by hand so the guards re-apply to every hop.
        followRedirects = false
        expectSuccess = false
    }

    /**
     * GET that asks the no-egress gate before the first request and before every redirect hop.
     * The user names the first address, so any is allowed (in no-egress mode only a local one).
     * A redirect to another origin is named by the server, so it may not lead to this machine or
     * a private network; a move from http to https on the same host stays with the user's choice.
     */
    private suspend fun guardedGet(url: String, networkPolicy: NetworkPolicy): HttpResponse {
        var currentUrl = url
        var hops = 0
        while (true) {
            networkPolicy.assertRemoteEgressAllowed("@url", currentUrl)
            if (hops > 0 && !staysOnSite(url, currentUrl)) urlPolicy.validate(currentUrl)
            val response = client.get(currentUrl)
            if (response.status.value !in 300..399 || hops >= MAX_REDIRECTS) return response
            val location = response.headers[HttpHeaders.Location] ?: return response
            currentUrl = URI(currentUrl).resolve(location).toString()
            hops++
        }
    }

    /** Same origin, or the https side of the same host. Another port over http is another service. */
    private fun staysOnSite(first: String, second: String): Boolean {
        fun origin(address: String) = runCatching {
            val uri = URI(address)
            val port = if (uri.port != -1) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
            Triple(uri.scheme?.lowercase(), uri.host?.lowercase(), port)
        }.getOrNull()
        val a = origin(first) ?: return false
        val b = origin(second) ?: return false
        if (a.second == null || a.second != b.second) return false
        return a == b || (a.first == "http" && b.first == "https")
    }

    override suspend fun getContextItems(
        query: String,
        extras: ContextProviderExtras
    ): List<ContextItem> = withContext(Dispatchers.IO) {
        val urlString = query.trim()
        if (urlString.isEmpty()) {
            logger.warn { "Empty URL provided" }
            return@withContext emptyList()
        }

        logger.debug { "URL fetch request: $urlString" }

        // Validate URL
        val url = try {
            URL(urlString)
        } catch (e: Exception) {
            logger.error(e) { "Invalid URL: $urlString" }
            return@withContext listOf(
                ContextItem(
                    description = "Invalid URL",
                    content = "[Error: Invalid URL format: $urlString]",
                    name = "URL Error",
                    uri = ContextUri(type = "url", value = urlString)
                )
            )
        }

        try {
            logger.info { "Fetching URL: $urlString" }

            val response = guardedGet(urlString, networkPolicyFor(extras.workspacePath))

            if (!response.status.isSuccess()) {
                logger.warn { "HTTP error: ${response.status.value} ${response.status.description}" }
                return@withContext listOf(
                    ContextItem(
                        description = "HTTP Error ${response.status.value}",
                        content = buildString {
                            appendLine("Failed to fetch URL: $urlString")
                            appendLine("Status: ${response.status.value} ${response.status.description}")
                            appendLine()
                            appendLine("Please check:")
                            appendLine("- URL is accessible")
                            appendLine("- No authentication required")
                            appendLine("- No CORS restrictions")
                        },
                        name = "URL Error",
                        uri = ContextUri(type = "url", value = urlString)
                    )
                )
            }

            val content = response.bodyAsText()
            val contentType = response.headers[HttpHeaders.ContentType] ?: "unknown"
            val contentLength = content.length

            logger.info { "Fetched $contentLength bytes from $urlString (type: $contentType)" }

            // Limit content size to prevent huge contexts
            val maxContentLength = 100_000  // 100 KB
            val truncatedContent = if (content.length > maxContentLength) {
                logger.warn { "Content truncated from ${content.length} to $maxContentLength bytes" }
                content.take(maxContentLength) + "\n\n[Content truncated - original size: ${content.length} bytes]"
            } else {
                content
            }

            return@withContext listOf(
                ContextItem(
                    description = "URL: ${url.host}",
                    content = buildString {
                        appendLine("URL: $urlString")
                        appendLine("Status: ${response.status.value}")
                        appendLine("Content-Type: $contentType")
                        appendLine("Content-Length: $contentLength bytes")
                        appendLine()
                        appendLine("Content:")
                        appendLine("---")
                        appendLine(truncatedContent)
                    },
                    name = url.host,
                    uri = ContextUri(type = "url", value = urlString)
                )
            )
        } catch (e: NoEgressViolationException) {
            return@withContext listOf(blockedItem(urlString, e.message))
        } catch (e: SecurityException) {
            return@withContext listOf(blockedItem(urlString, e.message))
        } catch (e: Exception) {
            logger.error(e) { "Failed to fetch URL: $urlString" }
            return@withContext listOf(
                ContextItem(
                    description = "Error fetching URL",
                    content = buildString {
                        appendLine("Failed to fetch $urlString")
                        appendLine()
                        appendLine("Error: ${e.message}")
                        appendLine()
                        appendLine("Possible causes:")
                        appendLine("- Network connectivity issues")
                        appendLine("- Invalid URL")
                        appendLine("- Server timeout")
                        appendLine("- SSL/TLS certificate errors")
                    },
                    name = "Error",
                    uri = ContextUri(type = "error", value = urlString)
                )
            )
        }
    }

    private fun blockedItem(url: String, reason: String?): ContextItem {
        logger.warn { "URL blocked: $reason" }
        return ContextItem(
            description = "URL blocked",
            content = "[Error: $reason]",
            name = "URL Error",
            uri = ContextUri(type = "error", value = url)
        )
    }
}
