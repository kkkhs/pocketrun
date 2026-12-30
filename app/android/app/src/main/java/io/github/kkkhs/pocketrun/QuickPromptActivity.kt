package io.github.kkkhs.pocketrun

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.kkkhs.pocketrun.di.PocketRunViewModelFactory
import io.github.kkkhs.pocketrun.ui.feature.quickprompt.QuickPromptOverlay

/**
 * Floating translucent quick-ask popup Activity that hovers over any foreground app.
 * Triggered by:
 * - System Quick Settings Tile (控制中心快捷磁贴)
 * - Home Screen 4x1 Widget
 * - Launcher long-press Shortcut (快速提问)
 * - Android Share Sheet (ACTION_SEND text or image from WeChat / Browser / Notes)
 */
class QuickPromptActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as MainApplication).container
        val viewModelFactory = PocketRunViewModelFactory(container)
        val sharedText = extractSharedText(intent)
        val sharedImageUriString = extractSharedImageUri(intent)?.toString()
        setContent {
            QuickPromptOverlay(
                viewModelFactory = viewModelFactory,
                activity = this,
                initialText = sharedText,
                initialImageUriString = sharedImageUriString,
                onDismiss = { finish() },
                onExpandFullApp = {
                    startActivity(
                        Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        },
                    )
                    finish()
                },
            )
        }
    }

    private fun extractSharedText(intent: Intent?): String {
        if (intent == null) return ""
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
                if (text.isNotEmpty()) "请帮我处理这段内容：\n$text" else ""
            }
            else -> intent.getStringExtra(EXTRA_PREFILL).orEmpty()
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedImageUri(intent: Intent?): Uri? {
        if (intent == null || intent.action != Intent.ACTION_SEND) return null
        val type = intent.type.orEmpty()
        if (!type.startsWith("image/")) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
    }

    companion object {
        const val EXTRA_PREFILL = "quick_prefill"
    }
}
