package io.github.kkkhs.pocketrun

import kotlin.math.roundToInt

/**
 * Bidirectional coordinate mapper between PocketRun's canonical 720x1280 tool coordinate space
 * and any physical Android screen resolution (e.g. 1080x2400, 1260x2800, tablets, landscape).
 *
 * Keeping the tool wire coordinate space fixed at 720x1280 preserves 100% compatibility with
 * ToolSchema, ModelToolSurface, and existing Wireless-ADB virtual display tools.
 */
internal object ScreenCoordinateMapper {
    const val VIRTUAL_WIDTH = DisplayInputPolicy.WIDTH   // 720
    const val VIRTUAL_HEIGHT = DisplayInputPolicy.HEIGHT // 1280

    data class VirtualRect(val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class PhysicalPoint(val x: Float, val y: Float)

    fun toVirtualRect(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidth: Int,
        screenHeight: Int,
    ): VirtualRect {
        val w = screenWidth.coerceAtLeast(1)
        val h = screenHeight.coerceAtLeast(1)
        val vl = ((left.toLong() * VIRTUAL_WIDTH) / w).toInt().coerceIn(0, VIRTUAL_WIDTH - 1)
        val vt = ((top.toLong() * VIRTUAL_HEIGHT) / h).toInt().coerceIn(0, VIRTUAL_HEIGHT - 1)
        val vr = ((right.toLong() * VIRTUAL_WIDTH) / w).toInt().coerceIn(vl, VIRTUAL_WIDTH)
        val vb = ((bottom.toLong() * VIRTUAL_HEIGHT) / h).toInt().coerceIn(vt, VIRTUAL_HEIGHT)
        return VirtualRect(vl, vt, vr, vb)
    }

    fun toPhysicalPoint(
        virtualX: Int,
        virtualY: Int,
        screenWidth: Int,
        screenHeight: Int,
    ): PhysicalPoint {
        val w = screenWidth.coerceAtLeast(1)
        val h = screenHeight.coerceAtLeast(1)
        val clampedVx = virtualX.coerceIn(0, VIRTUAL_WIDTH - 1)
        val clampedVy = virtualY.coerceIn(0, VIRTUAL_HEIGHT - 1)
        val px = ((clampedVx + 0.5f) / VIRTUAL_WIDTH.toFloat() * w)
            .coerceIn(1f, (w - 1).coerceAtLeast(1).toFloat())
        val py = ((clampedVy + 0.5f) / VIRTUAL_HEIGHT.toFloat() * h)
            .coerceIn(1f, (h - 1).coerceAtLeast(1).toFloat())
        return PhysicalPoint(px.roundToInt().toFloat(), py.roundToInt().toFloat())
    }
}
