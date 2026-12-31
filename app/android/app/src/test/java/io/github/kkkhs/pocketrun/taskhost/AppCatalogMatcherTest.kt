package io.github.kkkhs.pocketrun.taskhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCatalogMatcherTest {
    private val vivoSampleApps = buildList {
        for (i in 1..120) {
            add(AppCatalogEntry("App $i", "com.example.app$i"))
        }
        add(AppCatalogEntry("应用商店", "com.bbk.appstore"))
        add(AppCatalogEntry("腾讯视频", "com.tencent.qqlive"))
        add(AppCatalogEntry("设置", "com.android.settings"))
        add(AppCatalogEntry("天气", "com.vivo.weather"))
    }

    @Test
    fun findsVivoAppStoreAcrossChineseAndEnglishAliasesEvenWith120PlusApps() {
        for (q in listOf("应用商店", "app store", "AppStore", "vivo商店", "market")) {
            val res = AppCatalogMatcher.search(vivoSampleApps, q)
            assertEquals("Query '$q' should expose appStore", "应用商店 (com.bbk.appstore)", res.appStore)
            assertTrue("Query '$q' should match vivo App Store, got ${res.lines}", res.lines.any { it.contains("com.bbk.appstore") })
            assertEquals("Query '$q' should rank appStore first", "应用商店 (com.bbk.appstore)", res.lines.first())
        }
    }

    @Test
    fun queryingMissingAppReturnsEmptyInsteadOf64RandomAppsAndStillProvidesAppStore() {
        val res = AppCatalogMatcher.search(vivoSampleApps, "小红书")
        assertEquals(0, res.returnedCount)
        assertTrue(res.lines.isEmpty())
        assertEquals("应用商店 (com.bbk.appstore)", res.appStore)
    }

    @Test
    fun queryingQqStillExposesAppStoreHintAlongsidePartialPackageMatch() {
        val res = AppCatalogMatcher.search(vivoSampleApps, "qq")
        assertEquals(1, res.returnedCount)
        assertEquals("腾讯视频 (com.tencent.qqlive)", res.lines.single())
        assertEquals("应用商店 (com.bbk.appstore)", res.appStore)
    }
}
