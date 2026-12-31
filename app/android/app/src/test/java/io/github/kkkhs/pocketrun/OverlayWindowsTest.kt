package io.github.kkkhs.pocketrun

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OverlayWindowsTest {
    private lateinit var recorder: RecordingWindowManager
    private lateinit var windowContext: Context

    @Before
    fun setUp() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val realWm = base.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        recorder = RecordingWindowManager(realWm)
        windowContext = object : ContextWrapper(base) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.WINDOW_SERVICE) recorder.proxy else super.getSystemService(name)
        }
    }

    @Test
    fun captionOverlayUsesAccessibilityOverlayTypeAndTogglesCaptureVisibility() {
        val overlay = CaptionOverlayWindow(windowContext)
        overlay.update(
            CaptionOverlayState(
                visible = true,
                stageLabel = "正在看屏",
                captionText = "准备识别当前页面",
            ),
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, recorder.activeViews.size)
        val entry = recorder.activeViews.single()
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, entry.params.type)
        assertTrue(
            "Default overlay must be non-focusable",
            (entry.params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0,
        )
        assertEquals(View.VISIBLE, entry.view.visibility)

        overlay.setHiddenForCapture(true)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.INVISIBLE, entry.view.visibility)

        overlay.setHiddenForCapture(false)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, entry.view.visibility)

        overlay.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(recorder.activeViews.isEmpty())
        assertEquals(1, recorder.removedViews.size)
    }

    @Test
    fun captionOverlayTogglesFocusableFlagForInlineTypingAndSubmitsText() {
        val submitted = mutableListOf<String>()
        val overlay = CaptionOverlayWindow(windowContext)
        overlay.setCallbacks(
            object : CaptionOverlayCallbacks {
                override fun onMicOrInterruptTap() = Unit
                override fun onSubmitText(text: String) {
                    submitted += text
                }
                override fun onAskCurrentScreen() = Unit
                override fun onApprove(nonce: String, approved: Boolean) = Unit
                override fun onStopSession() = Unit
            },
        )
        overlay.update(CaptionOverlayState(visible = true, stageLabel = "实时看屏"))
        shadowOf(Looper.getMainLooper()).idle()

        val entry = recorder.activeViews.single()
        val typeButton = findTextView(entry.view, "打字")
        assertNotNull("Expected 打字 button", typeButton)
        typeButton!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            "Opening inline input must clear FLAG_NOT_FOCUSABLE",
            0,
            entry.params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        )

        val editText = findFirstView<EditText>(entry.view)
        assertNotNull("Expected inline EditText", editText)
        editText!!.setText("帮我总结当前屏幕")

        val sendButton = findTextView(entry.view, "发送")
        assertNotNull("Expected 发送 button", sendButton)
        sendButton!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("帮我总结当前屏幕"), submitted)
        assertEquals("", editText.text.toString())
        assertTrue(
            "Closing inline input must restore FLAG_NOT_FOCUSABLE",
            (entry.params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0,
        )

        overlay.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun captionOverlayApprovalAndActionCallbacksAndDockPillWork() {
        val approvals = mutableListOf<Pair<String, Boolean>>()
        var micTaps = 0
        var askScreenTaps = 0
        var stopTaps = 0

        val overlay = CaptionOverlayWindow(windowContext)
        overlay.setCallbacks(
            object : CaptionOverlayCallbacks {
                override fun onMicOrInterruptTap() {
                    micTaps++
                }
                override fun onSubmitText(text: String) = Unit
                override fun onAskCurrentScreen() {
                    askScreenTaps++
                }
                override fun onApprove(nonce: String, approved: Boolean) {
                    approvals += nonce to approved
                }
                override fun onStopSession() {
                    stopTaps++
                }
            },
        )
        overlay.update(CaptionOverlayState(visible = true, stageLabel = "已就绪"))
        shadowOf(Looper.getMainLooper()).idle()

        val root = recorder.activeViews.single().view as ViewGroup
        val dockPill = root.getChildAt(0)
        val expandedCard = root.getChildAt(1)
        assertEquals(View.GONE, dockPill.visibility)
        assertEquals(View.VISIBLE, expandedCard.visibility)

        // Collapse to mini pill
        findTextView(root, "收起")!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, dockPill.visibility)
        assertEquals(View.GONE, expandedCard.visibility)

        // Incoming approval auto-expands the card so user never misses it
        overlay.update(
            CaptionOverlayState(
                visible = true,
                stageLabel = "等待确认",
                approvalNonce = "nonce-77",
                approvalSummary = "点击转账按钮",
            ),
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, dockPill.visibility)
        assertEquals(View.VISIBLE, expandedCard.visibility)
        assertNotNull(findTextView(root, "需要确认：点击转账按钮"))

        findTextView(root, "允许执行")!!.performClick()
        findTextView(root, "拒绝")!!.performClick()
        findTextView(root, "说话")!!.performClick()
        findTextView(root, "看当前屏")!!.performClick()
        findTextView(root, "停止")!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("nonce-77" to true, "nonce-77" to false), approvals)
        assertEquals(1, micTaps)
        assertEquals(1, askScreenTaps)
        assertEquals(1, stopTaps)

        // Manual re-collapse and tap mini pill to expand
        overlay.update(CaptionOverlayState(visible = true, stageLabel = "待命"))
        shadowOf(Looper.getMainLooper()).idle()
        findTextView(root, "收起")!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, dockPill.visibility)
        dockPill.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, dockPill.visibility)
        assertEquals(View.VISIBLE, expandedCard.visibility)

        overlay.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(recorder.activeViews.isEmpty())
    }

    @Test
    fun cursorOverlayUsesAccessibilityOverlayTypeHidesForCaptureAndDismissesCleanly() {
        val cursor = CursorOverlayWindow(windowContext)
        cursor.showTap(180f, 360f)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, recorder.activeViews.size)
        val entry = recorder.activeViews.single()
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, entry.params.type)
        assertTrue((entry.params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
        assertTrue((entry.params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0)
        assertEquals(View.VISIBLE, entry.view.visibility)

        // Subsequent swipe reuses the same attached overlay view
        cursor.showSwipe(100f, 200f, 320f, 640f, 350)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, recorder.activeViews.size)

        cursor.setHiddenForCapture(true)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.INVISIBLE, entry.view.visibility)

        cursor.setHiddenForCapture(false)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, entry.view.visibility)

        cursor.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(recorder.activeViews.isEmpty())
        assertEquals(1, recorder.removedViews.size)
    }

    private fun findTextView(root: View, text: String): TextView? {
        if (root is TextView && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findTextView(root.getChildAt(i), text)
                if (found != null) return found
            }
        }
        return null
    }

    private inline fun <reified T : View> findFirstView(root: View): T? {
        val queue = ArrayDeque<View>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current is T) return current
            if (current is ViewGroup) {
                for (i in 0 until current.childCount) {
                    queue.add(current.getChildAt(i))
                }
            }
        }
        return null
    }

    private data class AttachedWindow(
        val view: View,
        var params: WindowManager.LayoutParams,
    )

    private class RecordingWindowManager(delegate: WindowManager) {
        val activeViews = mutableListOf<AttachedWindow>()
        val removedViews = mutableListOf<View>()

        val proxy: WindowManager = Proxy.newProxyInstance(
            WindowManager::class.java.classLoader,
            arrayOf(WindowManager::class.java),
        ) { _, method, args ->
            when (method.name) {
                "addView" -> {
                    val view = args[0] as View
                    val lp = args[1] as WindowManager.LayoutParams
                    activeViews += AttachedWindow(view, lp)
                    null
                }
                "updateViewLayout" -> {
                    val view = args[0] as View
                    val lp = args[1] as WindowManager.LayoutParams
                    activeViews.firstOrNull { it.view === view }?.params = lp
                    null
                }
                "removeView", "removeViewImmediate" -> {
                    val view = args[0] as View
                    activeViews.removeAll { it.view === view }
                    removedViews += view
                    null
                }
                else -> if (args == null) method.invoke(delegate) else method.invoke(delegate, *args)
            }
        } as WindowManager
    }
}
