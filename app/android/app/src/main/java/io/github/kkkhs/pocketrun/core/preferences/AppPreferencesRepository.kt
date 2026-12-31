package io.github.kkkhs.pocketrun.core.preferences

import android.content.Context
import android.content.SharedPreferences
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Narrow key-value storage backing [AppPreferencesRepository] for pure-JVM unit testing. */
internal interface PreferencesStorage {
    fun getString(key: String, defaultValue: String?): String?
    fun putString(key: String, value: String)
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

internal class SharedPreferencesStorage(
    private val prefs: SharedPreferences,
) : PreferencesStorage {
    override fun getString(key: String, defaultValue: String?): String? =
        prefs.getString(key, defaultValue)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }
}

/**
 * Single source of truth for `pocketrun_chat_prefs` user preferences across control engines,
 * live screen, notifications, and UI screens.
 */
internal class AppPreferencesRepository(
    private val storage: PreferencesStorage,
) {
    constructor(context: Context) : this(
        SharedPreferencesStorage(
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        ),
    )

    private val _approvalMode = MutableStateFlow(
        storage.getString(KEY_CHAT_APPROVAL_MODE, null)?.let(ChatApprovalMode::fromWireName)
            ?: ChatApprovalMode.AUTO_SAFE,
    )
    val approvalMode: StateFlow<ChatApprovalMode> = _approvalMode.asStateFlow()

    private val _themePreference = MutableStateFlow(
        ThemePreference.fromWire(storage.getString(KEY_THEME_PREF, null)),
    )
    val themePreference: StateFlow<ThemePreference> = _themePreference.asStateFlow()

    private val _developerMode = MutableStateFlow(
        storage.getBoolean(KEY_DEVELOPER_MODE, false),
    )
    val developerMode: StateFlow<Boolean> = _developerMode.asStateFlow()

    private val _appControlMode = MutableStateFlow(
        AppControlMode.fromWire(storage.getString(KEY_APP_CONTROL_MODE, null)),
    )
    val appControlMode: StateFlow<AppControlMode> = _appControlMode.asStateFlow()

    private val _showCursorOverlay = MutableStateFlow(
        storage.getBoolean(KEY_SHOW_CURSOR_OVERLAY, true),
    )
    val showCursorOverlay: StateFlow<Boolean> = _showCursorOverlay.asStateFlow()

    private val _showCaptionOverlay = MutableStateFlow(
        storage.getBoolean(KEY_SHOW_CAPTION_OVERLAY, true),
    )
    val showCaptionOverlay: StateFlow<Boolean> = _showCaptionOverlay.asStateFlow()

    private val _liveVoicePlayback = MutableStateFlow(
        storage.getBoolean(KEY_LIVE_VOICE_PLAYBACK, true),
    )
    val liveVoicePlayback: StateFlow<Boolean> = _liveVoicePlayback.asStateFlow()

    fun setApprovalMode(mode: ChatApprovalMode) {
        storage.putString(KEY_CHAT_APPROVAL_MODE, mode.wireName)
        _approvalMode.value = mode
    }

    fun setThemePreference(preference: ThemePreference) {
        storage.putString(KEY_THEME_PREF, preference.wireName)
        _themePreference.value = preference
    }

    fun setDeveloperMode(enabled: Boolean) {
        storage.putBoolean(KEY_DEVELOPER_MODE, enabled)
        _developerMode.value = enabled
    }

    fun setAppControlMode(mode: AppControlMode) {
        storage.putString(KEY_APP_CONTROL_MODE, mode.wire)
        _appControlMode.value = mode
    }

    fun setShowCursorOverlay(enabled: Boolean) {
        storage.putBoolean(KEY_SHOW_CURSOR_OVERLAY, enabled)
        _showCursorOverlay.value = enabled
    }

    fun setShowCaptionOverlay(enabled: Boolean) {
        storage.putBoolean(KEY_SHOW_CAPTION_OVERLAY, enabled)
        _showCaptionOverlay.value = enabled
    }

    fun setLiveVoicePlayback(enabled: Boolean) {
        storage.putBoolean(KEY_LIVE_VOICE_PLAYBACK, enabled)
        _liveVoicePlayback.value = enabled
    }

    fun hasAskedNotificationPermission(): Boolean =
        storage.getBoolean(KEY_ASKED_NOTIFICATION_PERM, false)

    fun markNotificationPermissionAsked() {
        storage.putBoolean(KEY_ASKED_NOTIFICATION_PERM, true)
    }

    companion object {
        const val PREFS_NAME = "pocketrun_chat_prefs"
        const val KEY_CHAT_APPROVAL_MODE = "chat_approval_mode"
        const val KEY_THEME_PREF = "theme_pref"
        const val KEY_DEVELOPER_MODE = "developer_mode"
        const val KEY_APP_CONTROL_MODE = "app_control_mode"
        const val KEY_SHOW_CURSOR_OVERLAY = "show_cursor_overlay"
        const val KEY_SHOW_CAPTION_OVERLAY = "show_caption_overlay"
        const val KEY_LIVE_VOICE_PLAYBACK = "live_voice_playback"
        const val KEY_ASKED_NOTIFICATION_PERM = "asked_notification_perm"
    }
}
