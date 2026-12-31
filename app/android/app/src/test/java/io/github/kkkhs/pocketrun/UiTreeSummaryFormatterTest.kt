package io.github.kkkhs.pocketrun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiTreeSummaryFormatterTest {
    @Test
    fun formatsVisibleOnScreenNodesAndTracksRawNodeCount() {
        val tree = UiTreeCodec.Tree(
            displayId = 2,
            status = UiTreeCodec.Status.Available,
            truncated = false,
            nodes = listOf(
                UiTreeCodec.Node(
                    parentIndex = -1, windowId = 1, depth = 0,
                    className = "android.widget.FrameLayout", packageName = "com.android.settings",
                    viewId = "", text = "", contentDescription = "",
                    left = 0, top = 0, right = 720, bottom = 1280,
                    clickable = false, editable = false, enabled = true, focused = false,
                ),
                UiTreeCodec.Node(
                    parentIndex = 0, windowId = 1, depth = 1,
                    className = "android.widget.TextView", packageName = "com.android.settings",
                    viewId = "com.android.settings:id/title", text = "WLAN", contentDescription = "",
                    left = 40, top = 200, right = 680, bottom = 280,
                    clickable = true, editable = false, enabled = true, focused = false,
                ),
            ),
        )
        val summary = UiTreeSummaryFormatter.format(tree)
        assertEquals("com.android.settings", summary.topPackage)
        assertEquals(1, summary.elementCount)
        assertEquals(2, summary.rawNodeCount)
        assertTrue(summary.text.contains("\"WLAN\""))
        assertTrue(summary.text.contains("center=(360,240)"))
    }

    @Test
    fun fallsBackToClampedCoordinatesWhenOemReportsPhysicalBoundsOutsideVirtualDisplay() {
        val tree = UiTreeCodec.Tree(
            displayId = 2,
            status = UiTreeCodec.Status.Available,
            truncated = false,
            nodes = listOf(
                UiTreeCodec.Node(
                    parentIndex = -1, windowId = 1, depth = 0,
                    className = "android.widget.FrameLayout", packageName = "com.vivo.weather",
                    viewId = "", text = "", contentDescription = "",
                    left = 0, top = 0, right = 1216, bottom = 2640,
                    clickable = false, editable = false, enabled = true, focused = false,
                ),
                UiTreeCodec.Node(
                    parentIndex = 0, windowId = 1, depth = 1,
                    className = "android.widget.TextView", packageName = "com.vivo.weather",
                    viewId = "com.vivo.weather:id/temp", text = "北京 16°C 晴", contentDescription = "",
                    left = 800, top = 1500, right = 1100, bottom = 1650,
                    clickable = false, editable = false, enabled = true, focused = false,
                ),
            ),
        )
        val summary = UiTreeSummaryFormatter.format(tree)
        assertEquals("com.vivo.weather", summary.topPackage)
        assertEquals(1, summary.elementCount)
        assertEquals(2, summary.rawNodeCount)
        assertTrue(summary.text.contains("北京 16°C 晴"))
        assertTrue(summary.text.contains("center=(719,1279)"))
    }
}
