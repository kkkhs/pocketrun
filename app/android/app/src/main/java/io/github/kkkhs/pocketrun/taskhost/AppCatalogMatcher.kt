package io.github.kkkhs.pocketrun.taskhost

internal data class AppCatalogEntry(
    val label: String,
    val packageName: String,
) {
    val display: String
        get() = if (label.isNotEmpty() && label != packageName) "$label ($packageName)" else packageName
}

internal data class AppCatalogSearchResult(
    val lines: List<String>,
    val returnedCount: Int,
    val appStore: String?,
)

/**
 * Pure JVM matcher for installed launchable Android apps.
 * Handles Chinese/English synonyms, whitespace normalization, relevance ranking, and OEM App Store detection.
 */
internal object AppCatalogMatcher {
    private const val MAX_ITEMS = 64
    private const val MAX_UTF8_BYTES = 3_800

    private val KNOWN_STORE_PACKAGES = listOf(
        "com.bbk.appstore",
        "com.huawei.appmarket",
        "com.hihonor.appmarket",
        "com.xiaomi.market",
        "com.heytap.market",
        "com.oppo.market",
        "com.sec.android.app.samsungapps",
        "com.android.vending",
        "com.tencent.android.qqdownloader",
        "com.coolapk.market",
        "com.wandoujia.phoenix2",
    )

    private val STORE_LABEL_HINTS = listOf("应用商店", "应用市场", "软件商店", "appstore", "playstore", "appmarket")

    private val ALIAS_GROUPS: List<List<String>> = listOf(
        listOf("应用商店", "商店", "应用市场", "软件商店", "市场", "appstore", "store", "market", "vending", "play"),
        listOf("设置", "系统设置", "settings", "setting"),
        listOf("浏览器", "网页", "browser", "chrome", "edge", "firefox", "via", "quark"),
        listOf("天气", "weather"),
        listOf("微信", "wechat", "weixin", "tencentmm"),
        listOf("相机", "拍照", "camera"),
        listOf("相册", "图库", "照片", "gallery", "photos", "album"),
        listOf("日历", "calendar"),
        listOf("时钟", "闹钟", "clock", "alarm"),
        listOf("计算器", "calculator", "calc"),
        listOf("电话", "拨号", "联系人", "通讯录", "dialer", "phone", "contacts"),
        listOf("短信", "信息", "mms", "messaging", "messages"),
        listOf("音乐", "music"),
        listOf("地图", "导航", "maps", "amap", "baidumap"),
    )

    fun detectAppStore(entries: List<AppCatalogEntry>): String? {
        val byPkg = entries.associateBy { it.packageName.lowercase() }
        for (pkg in KNOWN_STORE_PACKAGES) {
            byPkg[pkg]?.let { return it.display }
        }
        return entries.firstOrNull { entry ->
            val compactLabel = compact(entry.label)
            val compactPkg = compact(entry.packageName)
            STORE_LABEL_HINTS.any { hint -> compactLabel.contains(hint) || compactPkg.contains(hint) }
        }?.display
    }

    fun search(entries: List<AppCatalogEntry>, rawQuery: String?): AppCatalogSearchResult {
        val appStore = detectAppStore(entries)
        val filter = rawQuery?.trim()?.lowercase().orEmpty()
        val chosen: List<String> = if (filter.isEmpty()) {
            entries.map { it.display }.sorted()
        } else {
            val compactQuery = compact(filter)
            val expanded = expandAliases(compactQuery)
            val tokens = filter.split(Regex("[\\s,，、/+]+")).map(::compact).filter { it.length >= 2 }
            entries.mapNotNull { entry ->
                val rank = matchRank(entry, compactQuery, expanded, tokens)
                if (rank < Int.MAX_VALUE) rank to entry.display else null
            }
                .sortedWith(compareBy<Pair<Int, String>>({ it.first }, { it.second }))
                .map { it.second }
        }

        val lines = mutableListOf<String>()
        var usedBytes = 0
        for (item in chosen) {
            if (lines.size >= MAX_ITEMS) break
            val added = item.toByteArray(Charsets.UTF_8).size + if (lines.isEmpty()) 0 else 1
            if (usedBytes + added > MAX_UTF8_BYTES) break
            lines += item
            usedBytes += added
        }
        return AppCatalogSearchResult(lines = lines, returnedCount = lines.size, appStore = appStore)
    }

    private fun matchRank(
        entry: AppCatalogEntry,
        compactQuery: String,
        expanded: Set<String>,
        tokens: List<String>,
    ): Int {
        val label = compact(entry.label)
        val pkg = compact(entry.packageName)
        if (compactQuery.isEmpty()) return 0
        if (label == compactQuery || pkg == compactQuery) return 0
        if (label.isNotEmpty() && (label.contains(compactQuery) || compactQuery.contains(label) && label.length >= 2)) {
            return 1
        }
        if (pkg.contains(compactQuery)) return 2
        if (expanded.any { alias ->
                (label.isNotEmpty() && label.contains(alias)) || pkg.contains(alias)
            }
        ) {
            return 3
        }
        if (tokens.isNotEmpty() && tokens.any { tok ->
                (label.isNotEmpty() && label.contains(tok)) || pkg.contains(tok)
            }
        ) {
            return 4
        }
        return Int.MAX_VALUE
    }

    private fun expandAliases(compactQuery: String): Set<String> {
        if (compactQuery.isEmpty()) return emptySet()
        val out = linkedSetOf<String>()
        for (group in ALIAS_GROUPS) {
            if (group.any { alias -> compactQuery == alias || (alias.length >= 2 && compactQuery.contains(alias)) }) {
                out += group
            }
        }
        return out
    }

    private fun compact(raw: String): String =
        raw.lowercase().replace(Regex("[\\s._\\-()（）]+"), "")
}
