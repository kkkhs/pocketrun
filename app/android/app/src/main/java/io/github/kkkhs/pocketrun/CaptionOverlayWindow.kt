package io.github.kkkhs.pocketrun

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

internal data class CaptionOverlayState(
    val visible: Boolean = false,
    val stageLabel: String = "准备就绪",
    val captionText: String = "",
    val dotColor: Int = Color.parseColor("#3B82F6"),
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val isBusy: Boolean = false,
    val approvalNonce: String? = null,
    val approvalSummary: String? = null,
)

internal interface CaptionOverlayCallbacks {
    fun onMicOrInterruptTap()
    fun onSubmitText(text: String)
    fun onAskCurrentScreen()
    fun onApprove(nonce: String, approved: Boolean)
    fun onStopSession()
}

/**
 * Zero-permission draggable floating caption & control bar rendered on TYPE_ACCESSIBILITY_OVERLAY.
 * Supports:
 * - Compact live bar (status dot + stage + 2-line caption + Mic/Interrupt + Type + Ask Screen + Stop)
 * - 1-tap edge-docked mini pill so it never blocks underlying apps
 * - Inline sensitive-action approval ("允许执行 / 拒绝") directly over the active app
 * - Dynamic focusable toggle ONLY while typing in the inline input bar
 * - Clean self-hiding during screenshot capture
 */
internal class CaptionOverlayWindow(private val serviceContext: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = serviceContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = serviceContext.resources.displayMetrics.density

    private var rootView: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var attached = false
    private var docked = false
    private var inputOpen = false
    @Volatile private var hiddenForCapture = false

    private var callbacks: CaptionOverlayCallbacks? = null
    private var lastState = CaptionOverlayState()

    // View refs
    private var dockPill: LinearLayout? = null
    private var dockDot: View? = null
    private var dockText: TextView? = null

    private var expandedCard: LinearLayout? = null
    private var statusDot: View? = null
    private var stageText: TextView? = null
    private var captionText: TextView? = null
    private var approvalBox: LinearLayout? = null
    private var approvalSummaryText: TextView? = null
    private var micButton: TextView? = null
    private var askScreenButton: TextView? = null
    private var inputRow: LinearLayout? = null
    private var inputField: EditText? = null

    fun setCallbacks(cb: CaptionOverlayCallbacks?) {
        callbacks = cb
    }

    fun update(state: CaptionOverlayState) {
        lastState = state
        mainHandler.post {
            if (!state.visible) {
                dismissInternal()
                return@post
            }
            ensureAttached()
            renderState(state)
        }
    }

    fun setHiddenForCapture(hidden: Boolean) {
        hiddenForCapture = hidden
        mainHandler.post {
            rootView?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        }
    }

    fun dismiss() {
        lastState = CaptionOverlayState(visible = false)
        mainHandler.post { dismissInternal() }
    }

    private fun dismissInternal() {
        inputOpen = false
        val existing = rootView ?: return
        if (attached) {
            runCatching { windowManager.removeViewImmediate(existing) }
            attached = false
        }
        rootView = null
        params = null
    }

    private fun ensureAttached() {
        if (attached && rootView != null) return
        val dm = serviceContext.resources.displayMetrics
        val cardWidth = (dm.widthPixels - dp(28)).coerceAtMost(dp(380))

        val container = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (hiddenForCapture) View.INVISIBLE else View.VISIBLE
        }

        // --- Docked compact edge pill ---
        val dDot = View(serviceContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(6) }
            background = circleBg(Color.parseColor("#3B82F6"))
        }
        val dText = TextView(serviceContext).apply {
            text = "看屏中"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val dPill = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.parseColor("#E6111827"), Color.parseColor("#40FFFFFF"))
            setPadding(dp(12), dp(8), dp(14), dp(8))
            addView(dDot)
            addView(dText)
            visibility = View.GONE
            setOnClickListener {
                docked = false
                renderState(lastState)
            }
        }
        dockPill = dPill
        dockDot = dDot
        dockText = dText
        container.addView(dPill)

        // --- Expanded live floating caption card ---
        val card = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
            background = roundedBg(Color.parseColor("#F50F172A"), dp(20).toFloat(), Color.parseColor("#3DFFFFFF"))
            setPadding(dp(14), dp(11), dp(14), dp(11))
            elevation = dp(10).toFloat()
        }

        // Header row (drag handle + status + collapse + stop)
        val header = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val sDot = View(serviceContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(8) }
            background = circleBg(Color.parseColor("#3B82F6"))
        }
        val sText = TextView(serviceContext).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            text = "PocketRun 实时看屏"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val dockBtn = makeChip("收起", Color.parseColor("#24FFFFFF"), Color.parseColor("#E2E8F0")).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(6) }
            setOnClickListener {
                setInputOpen(false)
                docked = true
                // Nudge below typical app-bar back arrow when docking if sitting near top-left
                val lp = params
                val rv = rootView
                if (lp != null && rv != null && lp.y < dp(120)) {
                    lp.y = dp(128)
                    runCatching { windowManager.updateViewLayout(rv, lp) }
                }
                renderState(lastState)
            }
        }
        val stopBtn = makeChip("停止", Color.parseColor("#38EF4444"), Color.parseColor("#FCA5A5")).apply {
            setOnClickListener {
                setInputOpen(false)
                callbacks?.onStopSession()
            }
        }
        header.addView(sDot)
        header.addView(sText)
        header.addView(dockBtn)
        header.addView(stopBtn)
        card.addView(header)

        // Caption body (2-3 lines live subtitle / progress / reply)
        val cText = TextView(serviceContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(7) }
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        card.addView(cText)

        // Inline Approval Box (visible only on WAITING_APPROVAL)
        val appSummary = TextView(serviceContext).apply {
            setTextColor(Color.parseColor("#FEF3C7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val appButtons = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }
        val rejectBtn = makeChip("拒绝", Color.parseColor("#2EFFFFFF"), Color.WHITE).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener {
                lastState.approvalNonce?.let { callbacks?.onApprove(it, false) }
            }
        }
        val allowBtn = makeChip("允许执行", Color.parseColor("#2563EB"), Color.WHITE).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
            setOnClickListener {
                lastState.approvalNonce?.let { callbacks?.onApprove(it, true) }
            }
        }
        appButtons.addView(rejectBtn)
        appButtons.addView(allowBtn)

        val appBox = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
            background = roundedBg(Color.parseColor("#26F59E0B"), dp(12).toFloat(), Color.parseColor("#66F59E0B"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            visibility = View.GONE
            addView(appSummary)
            addView(appButtons)
        }
        card.addView(appBox)

        // Action row (Mic / Ask this screen / Type)
        val actionsRow = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(9) }
        }
        val mBtn = makeChip("说话", Color.parseColor("#2563EB"), Color.WHITE).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(8) }
            setOnClickListener {
                setInputOpen(false)
                callbacks?.onMicOrInterruptTap()
            }
        }
        val askBtn = makeChip("看当前屏", Color.parseColor("#24FFFFFF"), Color.parseColor("#F1F5F9")).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(8) }
            setOnClickListener {
                setInputOpen(false)
                callbacks?.onAskCurrentScreen()
            }
        }
        val typeBtn = makeChip("打字", Color.parseColor("#24FFFFFF"), Color.parseColor("#F1F5F9")).apply {
            setOnClickListener {
                setInputOpen(!inputOpen)
            }
        }
        actionsRow.addView(mBtn)
        actionsRow.addView(askBtn)
        actionsRow.addView(typeBtn)
        card.addView(actionsRow)

        // Inline Text Input Row (hidden until user taps 打字)
        val edit = EditText(serviceContext).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            hint = "输入想让 AI 在当前屏幕做的事…"
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            background = roundedBg(Color.parseColor("#1E293B"), dp(12).toFloat(), Color.parseColor("#475569"))
            setPadding(dp(11), dp(8), dp(11), dp(8))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    submitInputText()
                    true
                } else {
                    false
                }
            }
        }
        val sendBtn = makeChip("发送", Color.parseColor("#2563EB"), Color.WHITE).apply {
            setOnClickListener { submitInputText() }
        }
        val inRow = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
            visibility = View.GONE
            addView(edit)
            addView(sendBtn)
        }
        card.addView(inRow)

        expandedCard = card
        statusDot = sDot
        stageText = sText
        captionText = cText
        approvalBox = appBox
        approvalSummaryText = appSummary
        micButton = mBtn
        askScreenButton = askBtn
        inputRow = inRow
        inputField = edit

        container.addView(card)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(14)
            y = dp(76)
        }

        attachDragBehavior(header, container, lp)
        attachDragBehavior(dPill, container, lp)

        runCatching {
            windowManager.addView(container, lp)
            rootView = container
            params = lp
            attached = true
        }
    }

    private fun renderState(state: CaptionOverlayState) {
        val dPill = dockPill ?: return
        val card = expandedCard ?: return
        val hasApproval = !state.approvalNonce.isNullOrBlank()
        // Auto-expand when user approval is needed so the user never misses a confirmation prompt
        if (hasApproval && docked) docked = false

        dPill.visibility = if (docked) View.VISIBLE else View.GONE
        card.visibility = if (docked) View.GONE else View.VISIBLE

        dockDot?.background = circleBg(state.dotColor)
        dockText?.text = when {
            state.isListening -> "聆听中"
            state.isSpeaking -> "播报中"
            state.isBusy -> "看屏中"
            else -> "看屏"
        }

        statusDot?.background = circleBg(state.dotColor)
        stageText?.text = state.stageLabel

        val caption = state.captionText.trim()
        captionText?.visibility = if (caption.isNotEmpty()) View.VISIBLE else View.GONE
        captionText?.text = caption

        approvalBox?.visibility = if (hasApproval) View.VISIBLE else View.GONE
        if (hasApproval) {
            approvalSummaryText?.text = "需要确认：${state.approvalSummary.orEmpty()}"
        }

        micButton?.apply {
            text = when {
                state.isListening -> "结束说话"
                state.isSpeaking -> "打断说话"
                state.isBusy -> "处理中…"
                else -> "说话"
            }
            background = pillBg(
                when {
                    state.isListening -> Color.parseColor("#EF4444")
                    state.isSpeaking -> Color.parseColor("#F59E0B")
                    else -> Color.parseColor("#2563EB")
                },
                null,
            )
            isEnabled = !state.isBusy || state.isSpeaking || state.isListening
        }
        askScreenButton?.isEnabled = !state.isBusy
        askScreenButton?.alpha = if (state.isBusy) 0.5f else 1f
    }

    private fun setInputOpen(open: Boolean) {
        inputOpen = open
        inputRow?.visibility = if (open) View.VISIBLE else View.GONE
        val lp = params ?: return
        val rv = rootView ?: return
        if (open) {
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            runCatching { windowManager.updateViewLayout(rv, lp) }
            inputField?.requestFocus()
            mainHandler.postDelayed({
                val imm = serviceContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                @Suppress("DEPRECATION")
                val showFlags = InputMethodManager.SHOW_IMPLICIT
                inputField?.let { imm?.showSoftInput(it, showFlags) }
            }, 80)
        } else {
            val imm = serviceContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            inputField?.windowToken?.let { imm?.hideSoftInputFromWindow(it, 0) }
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            runCatching { windowManager.updateViewLayout(rv, lp) }
        }
    }

    private fun submitInputText() {
        val text = inputField?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        inputField?.setText("")
        setInputOpen(false)
        callbacks?.onSubmitText(text)
    }

    private fun attachDragBehavior(handle: View, root: View, lp: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        var dragging = false
        val slop = dp(6)
        handle.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragging = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val dm = serviceContext.resources.displayMetrics
                        val maxX = (dm.widthPixels - root.width).coerceAtLeast(0)
                        val maxY = (dm.heightPixels - root.height - dp(48)).coerceAtLeast(dp(40))
                        lp.x = (startX + dx).coerceIn(0, maxX)
                        lp.y = (startY + dy).coerceIn(dp(36), maxY)
                        runCatching { windowManager.updateViewLayout(root, lp) }
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        dragging = false
                        true
                    } else {
                        v.performClick()
                        false
                    }
                }
                else -> false
            }
        }
    }

    private fun makeChip(label: String, bgColor: Int, fgColor: Int): TextView =
        TextView(serviceContext).apply {
            text = label
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            background = pillBg(bgColor, null)
            setPadding(dp(11), dp(6), dp(11), dp(6))
        }

    private fun circleBg(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun pillBg(bg: Int, stroke: Int?) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(99).toFloat()
        setColor(bg)
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun roundedBg(bg: Int, radius: Float, stroke: Int?) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(bg)
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)
}
