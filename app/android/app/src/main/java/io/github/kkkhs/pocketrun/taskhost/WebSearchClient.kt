package io.github.kkkhs.pocketrun.taskhost

import okhttp3.Call
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URLEncoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

internal data class WebSearchItem(
    val title: String,
    val url: String,
    val snippet: String,
    val pubDate: String = "",
)

internal data class WebSearchResponse(
    val query: String,
    val provider: String,
    val items: List<WebSearchItem>,
    val formattedText: String,
)

internal data class WebFetchResponse(
    val url: String,
    val finalUrl: String,
    val statusCode: Int,
    val title: String,
    val content: String,
    val truncated: Boolean,
)

/**
 * Pure-Kotlin native HTTP search & safe webpage fetcher powered by OkHttp.
 * - Search uses Bing RSS (cn.bing.com -> www.bing.com fallback) for fast, zero-JS, CN/global results.
 * - Fetch strictly enforces HTTPS-only, port 443, manual redirect validation (<= 3 hops),
 *   DNS-level anti-SSRF IP blocking, text-only content types, and bounded byte reads.
 */
internal class WebSearchClient(
    private val searchClient: OkHttpClient = defaultClient(followRedirects = true),
    private val fetchClient: OkHttpClient = defaultClient(followRedirects = false),
) {
    fun search(
        query: String,
        limit: Int = DEFAULT_LIMIT,
        onCallCreated: (Call) -> Unit = {},
    ): WebSearchResponse {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotEmpty()) { "Search query must not be empty." }
        val boundedLimit = limit.coerceIn(1, MAX_LIMIT)
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")

        val providers = listOf(
            "bing-cn-rss" to "https://cn.bing.com/search?format=rss&q=$encoded",
            "bing-global-rss" to "https://www.bing.com/search?format=rss&q=$encoded",
        )
        var lastError: Exception? = null
        for ((provider, url) in providers) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", MOBILE_USER_AGENT)
                    .header("Accept", "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.5")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                    .build()
                val call = searchClient.newCall(request)
                onCallCreated(call)
                val (statusCode, bytes) = call.execute().use { response ->
                    val bodyBytes = readBoundedBytes(response.body?.byteStream(), MAX_RAW_BYTES)
                    response.code to bodyBytes
                }
                if (statusCode !in 200..299 || bytes.isEmpty()) {
                    lastError = IOException("HTTP $statusCode from $provider")
                    continue
                }
                val xml = String(bytes, StandardCharsets.UTF_8)
                val items = parseBingRss(xml, boundedLimit)
                if (items.isNotEmpty()) {
                    return WebSearchResponse(
                        query = cleanQuery,
                        provider = provider,
                        items = items,
                        formattedText = formatSearchResults(items),
                    )
                }
            } catch (error: IOException) {
                if (error.message?.contains("Canceled", ignoreCase = true) == true) throw error
                lastError = error
            }
        }
        if (lastError != null) {
            throw IOException("联网搜索失败：${lastError.message ?: "无法连接到搜索引擎"}", lastError)
        }
        return WebSearchResponse(
            query = cleanQuery,
            provider = "bing-cn-rss",
            items = emptyList(),
            formattedText = "(未找到与「$cleanQuery」相关的公开网页结果)",
        )
    }

    fun fetch(
        rawUrl: String,
        onCallCreated: (Call) -> Unit = {},
    ): WebFetchResponse {
        var currentUrl = validatePublicHttpsUrl(rawUrl)
        var hops = 0
        while (true) {
            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", MOBILE_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,text/plain,application/json,application/xml;q=0.9")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .build()
            val call = fetchClient.newCall(request)
            onCallCreated(call)
            call.execute().use { response ->
                val code = response.code
                if (code in REDIRECT_CODES) {
                    val location = response.header("Location")?.trim().orEmpty()
                    if (location.isEmpty() || hops >= MAX_REDIRECTS) {
                        throw IOException("重定向次数过多或目标无效（HTTP $code）。")
                    }
                    val resolved = currentUrl.resolve(location)
                        ?: throw IOException("无法解析重定向地址。")
                    currentUrl = validatePublicHttpsUrl(resolved.toString())
                    hops += 1
                    return@use
                }

                val contentType = response.header("Content-Type").orEmpty()
                if (!isAllowedTextContentType(contentType)) {
                    throw IOException("仅支持读取网页或纯文本内容，已跳过二进制资源（$contentType）。")
                }
                val rawBytes = readBoundedBytes(response.body?.byteStream(), MAX_RAW_BYTES)
                val charset = resolveCharset(contentType, rawBytes)
                val decoded = String(rawBytes, charset)
                val lowerType = contentType.lowercase()
                val isHtml = lowerType.contains("html") ||
                    (lowerType.isBlank() && decoded.contains("<html", ignoreCase = true))

                val title: String
                val extracted: String
                if (isHtml) {
                    val parsed = extractReadableHtml(decoded)
                    title = parsed.first
                    extracted = parsed.second
                } else {
                    title = ""
                    extracted = normalizeWhitespace(decoded)
                }

                val (boundedText, wasTruncated) = truncateUtf8(extracted, MAX_FETCH_TEXT_BYTES)
                val truncated = wasTruncated || rawBytes.size >= MAX_RAW_BYTES
                return WebFetchResponse(
                    url = rawUrl.trim(),
                    finalUrl = currentUrl.toString(),
                    statusCode = code,
                    title = truncateUtf8(title, 220).first,
                    content = boundedText.ifBlank { "(页面正文为空或需要登录/JavaScript 渲染)" },
                    truncated = truncated,
                )
            }
        }
    }

    companion object {
        const val DEFAULT_LIMIT = 5
        const val MAX_LIMIT = 8
        const val MAX_RAW_BYTES = 256 * 1024
        const val MAX_SEARCH_TEXT_BYTES = 7_600
        const val MAX_FETCH_TEXT_BYTES = 7_500
        private const val MAX_REDIRECTS = 3
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        private val ITEM_REGEX = Regex("<item\\b[^>]*>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val TITLE_TAG_REGEX = Regex("<title\\b[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val LINK_TAG_REGEX = Regex("<link\\b[^>]*>(.*?)</link>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val DESC_TAG_REGEX = Regex("<description\\b[^>]*>(.*?)</description>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val PUB_DATE_REGEX = Regex("<pubDate\\b[^>]*>(.*?)</pubDate>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val CDATA_REGEX = Regex("<!\\[CDATA\\[(.*?)]]>|<!\\[CDATA\\[(.*)", setOf(RegexOption.DOT_MATCHES_ALL))
        private val HTML_NOISE_REGEX = Regex(
            "<(script|style|noscript|svg|template|iframe|canvas|head)\\b[^>]*>.*?</\\1>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private val HTML_COMMENT_REGEX = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
        private val HTML_BLOCK_BREAK_REGEX = Regex(
            "</?(p|div|br|li|tr|h[1-6]|section|article|header|footer|blockquote|pre|hr)\\b[^>]*>",
            RegexOption.IGNORE_CASE,
        )
        private val HTML_ANY_TAG_REGEX = Regex("<[^>]+>")
        private val NUMERIC_ENTITY_REGEX = Regex("&#(x?[0-9a-fA-F]+);")
        private val META_CHARSET_REGEX = Regex("charset\\s*=\\s*['\"]?([A-Za-z0-9._-]+)", RegexOption.IGNORE_CASE)

        private val BLOCKED_HOST_SUFFIXES = listOf(".localhost", ".local", ".internal", ".home.arpa", ".localdomain")

        private val publicOnlyDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val addresses = Dns.SYSTEM.lookup(hostname)
                if (addresses.isEmpty()) throw IOException("DNS 解析无结果：$hostname")
                for (addr in addresses) {
                    if (isBlockedIpAddress(addr)) {
                        throw IOException("已拦截内网或本机地址访问：$hostname")
                    }
                }
                return addresses
            }
        }

        private fun defaultClient(followRedirects: Boolean): OkHttpClient = OkHttpClient.Builder()
            .dns(publicOnlyDns)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(13, TimeUnit.SECONDS)
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .build()

        internal fun validatePublicHttpsUrl(rawUrl: String): HttpUrl {
            val trimmed = rawUrl.trim()
            val parsed = trimmed.toHttpUrlOrNull()
                ?: throw ToolValidationException("INVALID_URL", "URL 格式无效。")
            if (!parsed.isHttps) {
                throw ToolValidationException("INVALID_URL", "仅允许访问公开的 https:// 网页地址。")
            }
            if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
                throw ToolValidationException("INVALID_URL", "URL 不允许携带认证凭据。")
            }
            if (parsed.port != 443) {
                throw ToolValidationException("INVALID_URL", "仅允许标准 HTTPS 443 端口。")
            }
            val host = parsed.host.lowercase().trimEnd('.')
            if (host.isEmpty() || host == "localhost" || BLOCKED_HOST_SUFFIXES.any { host.endsWith(it) }) {
                throw ToolValidationException("BLOCKED_HOST", "已拦截本机或内网域名访问。")
            }
            // Reject raw numeric / IP literals that point to private ranges before hitting network
            if (isIpLiteral(host)) {
                val addr = runCatching { InetAddress.getByName(host) }.getOrNull()
                    ?: throw ToolValidationException("BLOCKED_HOST", "无效的 IP 地址。")
                if (isBlockedIpAddress(addr)) {
                    throw ToolValidationException("BLOCKED_HOST", "已拦截内网或本机 IP 访问。")
                }
            }
            return parsed
        }

        internal fun isIpLiteral(host: String): Boolean {
            val clean = host.removePrefix("[").removeSuffix("]")
            if (clean.contains(':')) return true
            return clean.all { it.isDigit() || it == '.' } || clean.startsWith("0x", ignoreCase = true)
        }

        internal fun isBlockedIpAddress(address: InetAddress): Boolean {
            if (address.isAnyLocalAddress ||
                address.isLoopbackAddress ||
                address.isLinkLocalAddress ||
                address.isSiteLocalAddress ||
                address.isMulticastAddress
            ) {
                return true
            }
            val bytes = address.address
            return when (address) {
                is Inet4Address -> isBlockedIpv4Bytes(bytes)
                is Inet6Address -> {
                    // IPv4-mapped IPv6 ::ffff:a.b.c.d
                    if (bytes.size == 16 &&
                        (0..9).all { bytes[it].toInt() == 0 } &&
                        bytes[10] == 0xff.toByte() &&
                        bytes[11] == 0xff.toByte()
                    ) {
                        val v4 = bytes.copyOfRange(12, 16)
                        return isBlockedIpv4Bytes(v4)
                    }
                    val first = bytes[0].toInt() and 0xFF
                    // fc00::/7 Unique Local Address, fe80::/10 Link-Local
                    (first and 0xFE) == 0xFC || (first == 0xFE && ((bytes[1].toInt() and 0xC0) == 0x80))
                }
                else -> true
            }
        }

        private fun isBlockedIpv4Bytes(b: ByteArray): Boolean {
            if (b.size != 4) return true
            val b0 = b[0].toInt() and 0xFF
            val b1 = b[1].toInt() and 0xFF
            val b2 = b[2].toInt() and 0xFF
            return b0 == 0 || // 0.0.0.0/8
                b0 == 10 || // 10.0.0.0/8
                b0 == 127 || // 127.0.0.0/8
                (b0 == 100 && b1 in 64..127) || // 100.64.0.0/10 CGNAT
                (b0 == 169 && b1 == 254) || // 169.254.0.0/16 Link-local / Cloud metadata
                (b0 == 172 && b1 in 16..31) || // 172.16.0.0/12
                (b0 == 192 && b1 == 0 && b2 == 0) || // 192.0.0.0/24
                (b0 == 192 && b1 == 0 && b2 == 2) || // TEST-NET-1
                (b0 == 192 && b1 == 168) || // 192.168.0.0/16
                (b0 == 198 && b1 in 18..19) || // Benchmark
                (b0 == 198 && b1 == 51 && b2 == 100) || // TEST-NET-2
                (b0 == 203 && b1 == 0 && b2 == 113) || // TEST-NET-3
                b0 >= 224 // Multicast & Reserved
        }

        internal fun isAllowedTextContentType(contentType: String): Boolean {
            val mime = contentType.substringBefore(';').trim().lowercase()
            if (mime.isEmpty()) return true
            return mime.startsWith("text/") ||
                mime == "application/json" ||
                mime == "application/xml" ||
                mime == "application/xhtml+xml" ||
                mime == "application/rss+xml" ||
                mime == "application/atom+xml" ||
                mime.endsWith("+json") ||
                mime.endsWith("+xml")
        }

        internal fun parseBingRss(xml: String, limit: Int): List<WebSearchItem> {
            val results = mutableListOf<WebSearchItem>()
            for (match in ITEM_REGEX.findAll(xml)) {
                if (results.size >= limit) break
                val block = match.groupValues[1]
                val title = cleanXmlText(TITLE_TAG_REGEX.find(block)?.groupValues?.get(1).orEmpty())
                val link = cleanXmlText(LINK_TAG_REGEX.find(block)?.groupValues?.get(1).orEmpty())
                val desc = cleanXmlText(DESC_TAG_REGEX.find(block)?.groupValues?.get(1).orEmpty())
                val pubDate = cleanXmlText(PUB_DATE_REGEX.find(block)?.groupValues?.get(1).orEmpty())
                if (title.isEmpty() && link.isEmpty()) continue
                results += WebSearchItem(
                    title = title.take(160),
                    url = link.take(400),
                    snippet = desc.take(360),
                    pubDate = pubDate.take(64),
                )
            }
            return results
        }

        internal fun formatSearchResults(items: List<WebSearchItem>): String {
            if (items.isEmpty()) return "(无搜索结果)"
            val sb = StringBuilder()
            items.forEachIndexed { idx, item ->
                if (idx > 0) sb.append("\n\n")
                sb.append(idx + 1).append(". ").append(item.title)
                if (item.url.isNotEmpty()) sb.append("\nURL: ").append(item.url)
                if (item.pubDate.isNotEmpty()) sb.append("\nDate: ").append(item.pubDate)
                if (item.snippet.isNotEmpty()) sb.append("\nSnippet: ").append(item.snippet)
            }
            return truncateUtf8(sb.toString(), MAX_SEARCH_TEXT_BYTES).first
        }

        internal fun extractReadableHtml(html: String): Pair<String, String> {
            val rawTitle = TITLE_TAG_REGEX.find(html)?.groupValues?.get(1).orEmpty()
            val title = cleanXmlText(rawTitle)
            var cleaned = HTML_COMMENT_REGEX.replace(html, " ")
            cleaned = HTML_NOISE_REGEX.replace(cleaned, " ")
            cleaned = HTML_BLOCK_BREAK_REGEX.replace(cleaned, "\n")
            cleaned = HTML_ANY_TAG_REGEX.replace(cleaned, " ")
            cleaned = decodeEntities(cleaned)
            return title to normalizeWhitespace(cleaned)
        }

        internal fun cleanXmlText(raw: String): String {
            val unwrapped = CDATA_REGEX.replace(raw) { m ->
                m.groupValues[1].ifEmpty { m.groupValues[2] }
            }
            val noTags = HTML_ANY_TAG_REGEX.replace(unwrapped, " ")
            return decodeEntities(noTags).replace(Regex("\\s+"), " ").trim()
        }

        internal fun decodeEntities(input: String): String {
            var out = input
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
            out = NUMERIC_ENTITY_REGEX.replace(out) { m ->
                val spec = m.groupValues[1]
                val codePoint = runCatching {
                    if (spec.startsWith("x", ignoreCase = true)) spec.substring(1).toInt(16)
                    else spec.toInt(10)
                }.getOrNull()
                if (codePoint != null && Character.isValidCodePoint(codePoint) && codePoint >= 0x20) {
                    String(Character.toChars(codePoint))
                } else {
                    " "
                }
            }
            return out
        }

        private fun normalizeWhitespace(text: String): String {
            val lines = text
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .split('\n')
                .map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
                .filter { it.isNotEmpty() }
            return lines.joinToString("\n")
        }

        private fun resolveCharset(contentType: String, rawBytes: ByteArray): Charset {
            val fromHeader = META_CHARSET_REGEX.find(contentType)?.groupValues?.get(1)
            if (!fromHeader.isNullOrBlank()) {
                runCatching { return Charset.forName(fromHeader) }
            }
            val probe = String(rawBytes, 0, minOf(rawBytes.size, 2048), StandardCharsets.ISO_8859_1)
            val fromMeta = META_CHARSET_REGEX.find(probe)?.groupValues?.get(1)
            if (!fromMeta.isNullOrBlank()) {
                runCatching { return Charset.forName(fromMeta) }
            }
            return StandardCharsets.UTF_8
        }

        private fun readBoundedBytes(stream: java.io.InputStream?, maxBytes: Int): ByteArray {
            if (stream == null) return ByteArray(0)
            val out = ByteArrayOutputStream(minOf(maxBytes, 16_384))
            val buf = ByteArray(8_192)
            var remaining = maxBytes
            while (remaining > 0) {
                val read = stream.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            return out.toByteArray()
        }

        internal fun truncateUtf8(text: String, maxBytes: Int): Pair<String, Boolean> {
            val bytes = text.toByteArray(StandardCharsets.UTF_8)
            if (bytes.size <= maxBytes) return text to false
            var end = maxBytes
            // Step back over UTF-8 continuation bytes (10xxxxxx)
            while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) {
                end -= 1
            }
            return String(bytes, 0, end, StandardCharsets.UTF_8).trimEnd() to true
        }
    }
}
