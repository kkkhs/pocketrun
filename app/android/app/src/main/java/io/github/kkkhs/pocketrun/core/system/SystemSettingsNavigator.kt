package io.github.kkkhs.pocketrun.core.system

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import io.github.kkkhs.pocketrun.ClipboardSuggestion
import io.github.kkkhs.pocketrun.MainActivity
import io.github.kkkhs.pocketrun.core.preferences.AppPreferencesRepository
import java.net.URI
import java.security.MessageDigest

/**
 * Android system navigation, clipboard, share-sheet, split-screen exit, and permission helper
 * decoupled from domain controllers.
 */
internal class SystemSettingsNavigator(
    private val context: Context,
) {
    @Volatile
    private var lastHandledClipHash: String = ""

    fun openAccessibilitySettings(): Boolean {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
    }

    fun openWirelessDebuggingSettings(): Boolean {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        val highlightArgs = Bundle().apply {
            putString(EXTRA_FRAGMENT_ARG_KEY, KEY_WIRELESS_DEBUGGING)
        }
        val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(EXTRA_FRAGMENT_ARG_KEY, KEY_WIRELESS_DEBUGGING)
            .putExtra(EXTRA_SHOW_FRAGMENT_ARGUMENTS, highlightArgs)
            .addFlags(flags)
        val fallbackIntent = Intent(Settings.ACTION_SETTINGS).addFlags(flags)
        return runCatching {
            context.startActivity(devIntent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(fallbackIntent)
                true
            }.getOrDefault(false)
        }
    }

    fun exitSplitScreenIfNeeded(activity: Activity?): Boolean {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !activity.isInMultiWindowMode) {
            return false
        }
        activity.runOnUiThread {
            runCatching {
                val homeIntent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val selfIntent = Intent(activity, MainActivity::class.java).apply {
                    action = Intent.ACTION_MAIN
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                    )
                }
                activity.startActivities(arrayOf(homeIntent, selfIntent))
            }
        }
        return true
    }

    fun copyToClipboard(text: String): Boolean = runCatching {
        val clipped = text.take(32_768)
        lastHandledClipHash = clipDigest(clipped.trim())
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("PocketRun", clipped))
        true
    }.getOrDefault(false)

    fun shareText(activity: Activity?, text: String): Boolean = runCatching {
        val clean = text.trim().take(32_768)
        if (clean.isEmpty()) return false
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, clean)
        }
        val chooser = Intent.createChooser(sendIntent, "分享内容").apply {
            if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (activity != null) activity.startActivity(chooser) else context.startActivity(chooser)
        true
    }.getOrDefault(false)

    fun peekClipboardSuggestion(): ClipboardSuggestion? = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        if (!clipboard.hasPrimaryClip()) return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        // Skip our own copied replies so copying an assistant message never suggests summarizing itself.
        if (clip.description?.label?.toString() == "PocketRun") return null
        val raw = clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        if (raw.length < 14 || raw.length > 1_800) return null
        val digest = clipDigest(raw)
        if (digest == lastHandledClipHash) return null
        val isSingleUrl = raw.startsWith("https://") && !raw.any { it.isWhitespace() } && raw.length <= 512
        if (isSingleUrl) {
            val host = runCatching { URI(raw).host?.removePrefix("www.") }.getOrNull().orEmpty()
            val label = if (host.isNotBlank()) "总结刚复制的链接（$host）" else "总结刚复制的网页链接"
            ClipboardSuggestion(
                hash = digest,
                isUrl = true,
                label = label,
                prompt = "请使用 web_fetch 读取并总结这个网页的核心要点：\n$raw",
            )
        } else if (raw.length >= 24) {
            ClipboardSuggestion(
                hash = digest,
                isUrl = false,
                label = "处理刚复制的内容（${raw.length}字）",
                prompt = "请帮我提炼、整理或总结这段刚复制的内容：\n$raw",
            )
        } else {
            null
        }
    }.getOrNull()

    fun dismissClipboardSuggestion(hash: String) {
        if (hash.isNotBlank()) lastHandledClipHash = hash
    }

    fun requestChatNotificationPermissionOnce(
        activity: Activity?,
        preferences: AppPreferencesRepository,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (preferences.hasAskedNotificationPermission()) return
        if (activity == null) return
        preferences.markNotificationPermissionAsked()
        activity.runOnUiThread {
            runCatching {
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQ_CHAT_NOTIFICATIONS,
                )
            }
        }
    }

    private fun clipDigest(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val REQ_CHAT_NOTIFICATIONS = 10043
        private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
        private const val EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
        private const val KEY_WIRELESS_DEBUGGING = "toggle_adb_wireless"
    }
}
