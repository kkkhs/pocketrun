package io.github.kkkhs.pocketrun

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/**
 * Zero-permission visual pointer overlay (TYPE_ACCESSIBILITY_OVERLAY) that renders smooth
 * electric-blue tap ripples and traveling swipe trails so users can see every AI screen action
 * in real time. Automatically hides itself cleanly during screenshot capture.
 */
internal class CursorOverlayWindow(private val serviceContext: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = serviceContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: CursorCanvasView? = null
    private var attached = false
    @Volatile private var hiddenForCapture = false

    fun showTap(x: Float, y: Float) {
        mainHandler.post {
            val canvasView = ensureAttached() ?: return@post
            canvasView.triggerTap(x, y)
        }
    }

    fun showSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Int) {
        mainHandler.post {
            val canvasView = ensureAttached() ?: return@post
            canvasView.triggerSwipe(x1, y1, x2, y2, durationMs.coerceIn(220, 1400).toLong())
        }
    }

    fun setHiddenForCapture(hidden: Boolean) {
        hiddenForCapture = hidden
        mainHandler.post {
            view?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        }
    }

    fun dismiss() {
        mainHandler.post {
            val existing = view ?: return@post
            existing.cancelAnimations()
            if (attached) {
                runCatching { windowManager.removeViewImmediate(existing) }
                attached = false
            }
            view = null
        }
    }

    private fun ensureAttached(): CursorCanvasView? {
        if (attached && view != null) return view
        val v = CursorCanvasView(serviceContext).apply {
            visibility = if (hiddenForCapture) View.INVISIBLE else View.VISIBLE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        return runCatching {
            windowManager.addView(v, params)
            view = v
            attached = true
            v
        }.getOrNull()
    }

    private class CursorCanvasView(context: Context) : View(context) {
        private val dp = context.resources.displayMetrics.density
        private var animator: ValueAnimator? = null
        private var progress = 1f
        private var mode = Mode.NONE
        private var x1 = 0f
        private var y1 = 0f
        private var x2 = 0f
        private var y2 = 0f

        private enum class Mode { NONE, TAP, SWIPE }

        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#3B82F6")
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f * dp
            color = Color.parseColor("#2563EB")
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#2563EB")
        }
        private val dotBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * dp
            color = Color.WHITE
        }
        private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 6f * dp
            color = Color.parseColor("#3B82F6")
        }
        private val trailPath = Path()

        fun triggerTap(x: Float, y: Float) {
            cancelAnimations()
            mode = Mode.TAP
            x1 = x
            y1 = y
            progress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 680L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun triggerSwipe(sx: Float, sy: Float, ex: Float, ey: Float, durationMs: Long) {
            cancelAnimations()
            mode = Mode.SWIPE
            x1 = sx
            y1 = sy
            x2 = ex
            y2 = ey
            progress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs + 340L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun cancelAnimations() {
            animator?.cancel()
            animator = null
            mode = Mode.NONE
            progress = 1f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (mode == Mode.NONE || progress >= 1f) return
            val alphaFactor = if (progress > 0.72f) ((1f - progress) / 0.28f).coerceIn(0f, 1f) else 1f
            when (mode) {
                Mode.TAP -> {
                    val rippleRadius = (14f + 34f * progress) * dp
                    haloPaint.alpha = (85 * (1f - progress)).toInt().coerceIn(0, 255)
                    canvas.drawCircle(x1, y1, rippleRadius, haloPaint)

                    ringPaint.alpha = (230 * (1f - progress * 0.85f)).toInt().coerceIn(0, 255)
                    canvas.drawCircle(x1, y1, rippleRadius, ringPaint)

                    dotPaint.alpha = (245 * alphaFactor).toInt().coerceIn(0, 255)
                    dotBorderPaint.alpha = (255 * alphaFactor).toInt().coerceIn(0, 255)
                    canvas.drawCircle(x1, y1, 8.5f * dp, dotPaint)
                    canvas.drawCircle(x1, y1, 8.5f * dp, dotBorderPaint)
                }
                Mode.SWIPE -> {
                    val moveFraction = (progress / 0.75f).coerceIn(0f, 1f)
                    val cx = x1 + (x2 - x1) * moveFraction
                    val cy = y1 + (y2 - y1) * moveFraction

                    trailPath.reset()
                    trailPath.moveTo(x1, y1)
                    trailPath.lineTo(cx, cy)
                    trailPaint.alpha = (165 * alphaFactor).toInt().coerceIn(0, 255)
                    canvas.drawPath(trailPath, trailPaint)

                    haloPaint.alpha = (95 * alphaFactor).toInt().coerceIn(0, 255)
                    canvas.drawCircle(cx, cy, 18f * dp, haloPaint)

                    dotPaint.alpha = (245 * alphaFactor).toInt().coerceIn(0, 255)
                    dotBorderPaint.alpha = (255 * alphaFactor).toInt().coerceIn(0, 255)
                    canvas.drawCircle(cx, cy, 9f * dp, dotPaint)
                    canvas.drawCircle(cx, cy, 9f * dp, dotBorderPaint)
                }
                Mode.NONE -> Unit
            }
        }
    }
}
