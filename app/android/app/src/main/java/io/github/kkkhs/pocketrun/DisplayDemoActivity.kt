package io.github.kkkhs.pocketrun

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

class DisplayDemoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val displayId = display?.displayId ?: -1
        if (displayId <= 0) {
            finishAndRemoveTask()
            return
        }
        val d = resources.displayMetrics.density
        val pad = (28 * d).toInt()

        val badge = TextView(this).apply {
            text = "运行中"
            textSize = 12f
            setTextColor(Color.rgb(96, 165, 250))
            setPadding((14 * d).toInt(), (5 * d).toInt(), (14 * d).toInt(), (5 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.argb(42, 59, 130, 246))
                cornerRadius = 999f
            }
        }

        val title = label("PocketRun 手机分身", 24f, Color.WHITE, bold = true).apply {
            setPadding(0, (18 * d).toInt(), 0, (8 * d).toInt())
        }
        val subtitle = label("后台独立空间已就绪\n等待 AI 打开目标应用", 14.5f, Color.rgb(148, 163, 184), bold = false).apply {
            setLineSpacing(6 * d, 1f)
            setPadding(0, 0, 0, (28 * d).toInt())
        }

        // Preserve stable framework IDs & hint contract for automated lab & CompleteTask verification
        // while keeping the standby canvas visually calm and consumer-friendly.
        val result = label("input: ", 12f, Color.rgb(100, 116, 139), bold = false).apply {
            id = RESULT_VIEW_ID
            contentDescription = "演示输入结果"
            alpha = 0.45f
            setPadding(0, (6 * d).toInt(), 0, 0)
        }
        val input = EditText(this).apply {
            id = INPUT_VIEW_ID
            contentDescription = "演示输入框"
            hint = "PocketRun_Ditto_5"
            setSingleLine(true)
            textSize = 12.5f
            alpha = 0.45f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            showSoftInputOnFocus = false
            setTextColor(Color.rgb(203, 213, 225))
            setHintTextColor(Color.rgb(100, 116, 139))
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.argb(26, 148, 163, 184))
                cornerRadius = 12 * d
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    result.text = "input: ${s ?: ""}"
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(badge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(title)
            addView(subtitle)
        }

        val bottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(result)
        }

        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad, pad, (24 * d).toInt())
                setBackgroundColor(Color.rgb(12, 18, 32))
                addView(View(this@DisplayDemoActivity), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(hero, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(View(this@DisplayDemoActivity), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.2f))
                addView(bottomDock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        )
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(color)
        if (bold) paint.isFakeBoldText = true
    }

    companion object {
        const val INPUT_VIEW_ID = android.R.id.edit
        const val RESULT_VIEW_ID = android.R.id.text1
    }
}
