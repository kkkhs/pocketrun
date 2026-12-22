package io.github.kkkhs.pocketrun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCoordinateMapperTest {
    @Test
    fun maps1080x2400RectIntoCanonical720x1280AndBackToCenter() {
        // Center box on a 1080x2400 Pixel/Android 16 phone: [270, 600, 810, 1800]
        val vr = ScreenCoordinateMapper.toVirtualRect(270, 600, 810, 1800, 1080, 2400)
        assertEquals(180, vr.left)
        assertEquals(320, vr.top)
        assertEquals(540, vr.right)
        assertEquals(960, vr.bottom)

        val vcx = (vr.left + vr.right) / 2 // 360
        val vcy = (vr.top + vr.bottom) / 2 // 640
        val phys = ScreenCoordinateMapper.toPhysicalPoint(vcx, vcy, 1080, 2400)
        assertTrue(phys.x in 538f..543f)
        assertTrue(phys.y in 1198f..1203f)
    }

    @Test
    fun clampsOutOfBoundsAndNegativeCoordinatesSafely() {
        val vr = ScreenCoordinateMapper.toVirtualRect(-50, -20, 3000, 5000, 1080, 2400)
        assertEquals(0, vr.left)
        assertEquals(0, vr.top)
        assertEquals(ScreenCoordinateMapper.VIRTUAL_WIDTH, vr.right)
        assertEquals(ScreenCoordinateMapper.VIRTUAL_HEIGHT, vr.bottom)

        val pt = ScreenCoordinateMapper.toPhysicalPoint(9999, -100, 1080, 2400)
        assertTrue(pt.x in 1f..1079f)
        assertTrue(pt.y in 1f..2399f)
    }
}
