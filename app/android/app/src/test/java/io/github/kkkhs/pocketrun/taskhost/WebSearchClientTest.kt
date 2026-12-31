package io.github.kkkhs.pocketrun.taskhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress

class WebSearchClientTest {
    @Test
    fun acceptsPublicHttpsUrlsAndBlocksSchemesPortsAndPrivateTargets() {
        val ok = WebSearchClient.validatePublicHttpsUrl("https://developer.android.com/compose?hl=zh-cn")
        assertEquals("developer.android.com", ok.host)

        val blockedUrls = listOf(
            "http://example.com/news",
            "file:///etc/passwd",
            "https://localhost/admin",
            "https://foo.local/api",
            "https://metadata.internal/",
            "https://127.0.0.1/secret",
            "https://10.0.0.5/",
            "https://192.168.1.1/",
            "https://169.254.169.254/latest/meta-data/",
            "https://100.64.0.10/",
            "https://[::1]/",
            "https://user:pass@example.com/",
            "https://example.com:8443/custom",
        )
        for (url in blockedUrls) {
            try {
                WebSearchClient.validatePublicHttpsUrl(url)
                fail("Expected URL to be rejected: $url")
            } catch (_: ToolValidationException) {
                // expected
            }
        }
    }

    @Test
    fun blocksPrivateAndReservedIpAddressesWhileAllowingPublicIps() {
        val blocked = listOf(
            "127.0.0.1",
            "10.1.2.3",
            "172.16.0.1",
            "192.168.0.100",
            "169.254.169.254",
            "100.64.1.1",
            "0.0.0.0",
            "::1",
            "fc00::1",
            "fe80::1",
        )
        for (ip in blocked) {
            assertTrue("Expected $ip to be blocked", WebSearchClient.isBlockedIpAddress(InetAddress.getByName(ip)))
        }
        assertFalse(WebSearchClient.isBlockedIpAddress(InetAddress.getByName("1.1.1.1")))
        assertFalse(WebSearchClient.isBlockedIpAddress(InetAddress.getByName("8.8.8.8")))
    }

    @Test
    fun parsesBingRssXmlAndDecodesEntitiesAndCdata() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0"><channel>
            <item>
              <title><![CDATA[Jetpack Compose &amp; Kotlin 2.0 新特性]]></title>
              <link>https://developer.android.com/compose</link>
              <description>原生 UI 性能提升 &lt;b&gt;30%&lt;/b&gt;，内存更低。</description>
              <pubDate>Thu, 03 Dec 2026 08:00:00 GMT</pubDate>
            </item>
            <item>
              <title>第二条测试结果</title>
              <link>https://example.org/post-2</link>
              <description>简洁摘要 &#39;ok&#39;</description>
            </item>
            </channel></rss>
        """.trimIndent()
        val items = WebSearchClient.parseBingRss(xml, limit = 5)
        assertEquals(2, items.size)
        assertEquals("Jetpack Compose & Kotlin 2.0 新特性", items[0].title)
        assertEquals("https://developer.android.com/compose", items[0].url)
        assertTrue(items[0].snippet.contains("原生 UI 性能提升"))
        assertEquals("简洁摘要 'ok'", items[1].snippet)

        val formatted = WebSearchClient.formatSearchResults(items)
        assertTrue(formatted.contains("1. Jetpack Compose & Kotlin 2.0 新特性"))
        assertTrue(formatted.contains("URL: https://developer.android.com/compose"))
    }

    @Test
    fun extractsReadableHtmlStrippingScriptsAndStyles() {
        val html = """
            <html><head>
              <title>PocketRun 今日早报 &amp; 洞察</title>
              <style>body { color: red; }</style>
              <script>window.secret = 'ignore-me';</script>
            </head>
            <body>
              <!-- hidden comment -->
              <h1>今日热点</h1>
              <p>第一段：端侧 AI 助手进入纯原生时代。</p>
              <p>第二段：支持联网搜索与定时任务。</p>
            </body></html>
        """.trimIndent()
        val (title, body) = WebSearchClient.extractReadableHtml(html)
        assertEquals("PocketRun 今日早报 & 洞察", title)
        assertFalse(body.contains("ignore-me"))
        assertFalse(body.contains("color: red"))
        assertFalse(body.contains("hidden comment"))
        assertTrue(body.contains("今日热点"))
        assertTrue(body.contains("端侧 AI 助手进入纯原生时代"))
    }

    @Test
    fun truncatesUtf8CleanlyOnCharacterBoundaries() {
        val chinese = "你好世界测试截断边界"
        val (cut, truncated) = WebSearchClient.truncateUtf8(chinese, 10)
        assertTrue(truncated)
        assertTrue(cut.toByteArray(Charsets.UTF_8).size <= 10)
        assertEquals("你好世", cut)
    }

    @Test
    fun validatesWebToolsInToolSchema() {
        val search = ToolSchema.validate(RawToolCall("web.search", mapOf("query" to "AI 新闻", "limit" to 3)))
        assertEquals(ParsedAction.WebSearch("AI 新闻", 3), search)
        assertFalse(search.approvalRequired)

        val fetch = ToolSchema.validate(RawToolCall("web.fetch", mapOf("url" to "https://example.com/article")))
        assertTrue(fetch is ParsedAction.WebFetch)
        assertFalse(fetch.approvalRequired)
    }
}
