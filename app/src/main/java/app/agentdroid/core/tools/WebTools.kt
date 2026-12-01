package app.agentdroid.core.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Html
import app.agentdroid.BuildConfig
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset

/** Query/place validation shared by the browser and map tools. */
object WebQueryValidation {

    fun normalizeQuery(raw: String, max: Int = 300): String? {
        val query = raw.replace(Regex("[\\u0000-\\u001f\\u007f]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (query.isEmpty() || query.length > max) return null
        return query
    }
}

/** Opens the user's browser on a search results page. It does not read it. */
class SearchWebTool(private val context: Context) : Tool {

    override val name = "search_web"

    override val description =
        "Open a web search in the user default browser. Use this when the user " +
            "asks to search the web, look something up, or find a recipe/page. " +
            "Pass a short query, not a URL. The browser opens on the results; " +
            "AgentDroid cannot read those results, so never invent an answer from " +
            "this tool alone. If the user gives you a page URL and asks what is on " +
            "it, use web_fetch instead."

    override val parametersJson =
        """{"type":"object","properties":{"query":{"type":"string","description":"Search query, at most 300 characters"}},"required":["query"]}"""

    override val riskLevel = RiskLevel.Sensitive

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.Main) {
        val raw = runCatching { JSONObject(argumentsJson).optString("query") }.getOrDefault("")
        val query = WebQueryValidation.normalizeQuery(raw)
            ?: return@withContext ToolResult(
                """{"error":"query is empty or longer than 300 characters"}""",
                isError = true,
            )
        val russian = java.util.Locale.getDefault().language == "ru"
        val engine = if (russian) "yandex" else "duckduckgo"
        val base = if (russian) "https://ya.ru/search/?text=" else "https://duckduckgo.com/?q="
        val url = base + URLEncoder.encode(query, "UTF-8")
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            AppLog.i("SearchWebTool", "opened search for ${query.length} chars")
            ToolResult(
                JSONObject()
                    .put("opened", true)
                    .put("query", query)
                    .put("engine", engine)
                    .put("note", "Search results are open in the browser; the agent cannot read them.")
                    .toString(),
                isError = false,
            )
        } catch (e: Exception) {
            AppLog.e("SearchWebTool", "failed to open search", e)
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "could not open a browser")}}""", isError = true)
        }
    }
}

/** Rejects loopback, private, link-local and carrier-grade NAT addresses. */
object WebAddressGuard {

    /** Returns a normalized https/http URL or throws with a model-readable reason. */
    fun validate(raw: String): URL {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048) {
            throw IllegalArgumentException("url is empty or longer than 2048 characters")
        }
        val url = runCatching { URL(trimmed) }.getOrElse {
            throw IllegalArgumentException("invalid URL")
        }
        if (url.protocol != "http" && url.protocol != "https") {
            throw IllegalArgumentException("only http(s) URLs are allowed")
        }
        if (url.userInfo != null) throw IllegalArgumentException("URLs with embedded credentials are blocked")
        val host = url.host.removeSurrounding("[", "]")
        if (host.isBlank()) throw IllegalArgumentException("URL has no host")
        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrElse {
            throw IllegalArgumentException("could not resolve host '$host'")
        }
        if (addresses.isEmpty() || addresses.any { isBlocked(it) }) {
            throw IllegalArgumentException("local and private network addresses are blocked")
        }
        return url
    }

    fun isBlocked(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) return true
        val bytes = address.address
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            // 0.0.0.0/8 "this network" and the limited broadcast address.
            if (a == 0 || a == 255) return true
            // 100.64.0.0/10 carrier-grade NAT.
            if (a == 100 && b in 64..127) return true
            // 198.18.0.0/15 benchmarking range.
            if (a == 198 && (b == 18 || b == 19)) return true
        }
        if (bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc) return true
        return false
    }
}

/** Fetches one public web page and returns readable text, never raw HTML. */
class WebFetchTool : Tool {

    override val name = "web_fetch"

    override val description =
        "Fetch one public web page and return its readable text. Use this when the " +
            "user gives you a URL and asks what it says, to follow a link, or to " +
            "read a recipe/article. Only http(s) public pages are allowed; local " +
            "and private addresses are blocked. The result is truncated, so do not " +
            "claim to have read the whole page."

    override val parametersJson =
        """{"type":"object","properties":{"url":{"type":"string","description":"Absolute public http(s) URL"}},"required":["url"]}"""

    override val riskLevel = RiskLevel.ReadOnly

    override suspend fun execute(argumentsJson: String): ToolResult = withContext(Dispatchers.IO) {
        val raw = runCatching { JSONObject(argumentsJson).optString("url") }.getOrDefault("")
        try {
            val first = WebAddressGuard.validate(raw)
            val fetched = fetch(first)
            val text = WebContent.readable(fetched.body, MAX_TEXT)
            if (text.isBlank()) {
                return@withContext ToolResult(
                    """{"error":"the page has no readable text"}""",
                    isError = true,
                )
            }
            val title = WebContent.title(fetched.body)
            val json = JSONObject()
                .put("url", fetched.url)
                .put("title", title)
                .put("text", text)
                .put("truncated", text.length >= MAX_TEXT || fetched.truncated)
            ToolResult(json.toString(), isError = false)
        } catch (e: IllegalArgumentException) {
            ToolResult("""{"error":${JSONObject.quote(e.message ?: "invalid URL")}}""", isError = true)
        } catch (e: Exception) {
            AppLog.e("WebFetchTool", "fetch failed", e)
            ToolResult(
                """{"error":${JSONObject.quote(e.message ?: "could not fetch the page")}}""",
                isError = true,
            )
        }
    }

    private data class Fetched(val url: String, val body: String, val truncated: Boolean)
    private data class Body(val bytes: ByteArray, val truncated: Boolean)

    private fun fetch(start: URL): Fetched {
        var current = start
        repeat(MAX_REDIRECTS + 1) {
            val conn = (current.openConnection() as java.net.HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.1")
                setRequestProperty("Accept-Language", "ru,en;q=0.8")
                setRequestProperty("Accept-Encoding", "identity")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalArgumentException("redirect without a location")
                    current = WebAddressGuard.validate(URL(current, location).toString())
                    return@repeat
                }
                if (code !in 200..299) {
                    val detail = conn.errorStream?.use { stream ->
                        val buffer = ByteArray(512)
                        val out = java.io.ByteArrayOutputStream()
                        while (out.size() < 4096) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                        }
                        String(out.toByteArray(), Charsets.UTF_8)
                    }?.take(300)?.replace(Regex("\\s+"), " ")
                    throw IllegalArgumentException("page returned HTTP $code" +
                        (if (detail.isNullOrBlank()) "" else ": $detail"))
                }
                val type = conn.contentType?.lowercase().orEmpty()
                if (type.isNotBlank() && !type.startsWith("text/") &&
                    !type.contains("json") && !type.contains("xml")
                ) {
                    throw IllegalArgumentException("unsupported content type: $type")
                }
                val body = readCapped(conn.inputStream)
                val charsetName = conn.contentType
                    ?.substringAfter("charset=", "")?.trim()?.trim('"')?.substringBefore(";")
                    ?.takeIf { it.isNotBlank() }
                val charset = runCatching { Charset.forName(charsetName ?: "UTF-8") }
                    .getOrDefault(Charsets.UTF_8)
                return Fetched(current.toString(), String(body.bytes, charset), body.truncated)
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalArgumentException("too many redirects")
    }

    private fun readCapped(input: java.io.InputStream): Body {
        input.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (out.size() <= MAX_BYTES) {
                val read = stream.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            val truncated = out.size() > MAX_BYTES
            return Body(out.toByteArray().copyOf(minOf(out.size(), MAX_BYTES)), truncated)
        }
    }

    companion object {
        private const val MAX_BYTES = 1_500_000
        private const val MAX_TEXT = 12_000
        private const val MAX_REDIRECTS = 3
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 AgentDroid/${BuildConfig.VERSION_NAME}"
    }
}

/** HTML → compact readable text. Never returns scripts, styles or tags. */
object WebContent {

    fun title(html: String): String = Regex("(?is)<title[^>]*>(.*?)</title>")
        .find(html)?.groupValues?.get(1)?.let(::decode)?.trim().orEmpty().take(300)

    fun readable(html: String, maxChars: Int): String {
        var text = html
            .replace(Regex("(?is)<!--.*?-->"), " ")
            .replace(Regex("(?is)<(script|style|noscript|svg|template)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?is)<br\\s*/?>"), "\n")
            .replace(Regex("(?is)</(p|div|li|h[1-6]|tr|section|article|header|footer)>"), "\n")
            .replace(Regex("(?s)<[^>]+>"), " ")
        text = decode(text)
            .replace('\u00a0', ' ')
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .replace(Regex("\\n[ \\t]*"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        if (text.length <= maxChars) return text
        val cut = text.take(maxChars)
        val boundary = cut.lastIndexOfAny(charArrayOf(' ', '\n', '.', '!', '?'))
        return (if (boundary > maxChars / 2) cut.take(boundary) else cut).trim() + "…"
    }

    private fun decode(value: String): String =
        runCatching { Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString() }
            .getOrDefault(value)
}