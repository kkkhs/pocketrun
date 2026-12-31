package io.github.kkkhs.pocketrun.core.preferences

import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.di.AppForegroundTracker
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.taskhost.ChatApprovalMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPreferencesRepositoryTest {
    private class InMemoryPreferencesStorage : PreferencesStorage {
        val strings = mutableMapOf<String, String>()
        val booleans = mutableMapOf<String, Boolean>()

        override fun getString(key: String, defaultValue: String?): String? = strings[key] ?: defaultValue
        override fun putString(key: String, value: String) {
            strings[key] = value
        }

        override fun getBoolean(key: String, defaultValue: Boolean): Boolean = booleans[key] ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) {
            booleans[key] = value
        }
    }

    @Test
    fun defaultsMatchProductionBaselineAndPersistAcrossReinstantiation() {
        val storage = InMemoryPreferencesStorage()
        val repo = AppPreferencesRepository(storage)

        assertEquals(ChatApprovalMode.AUTO_SAFE, repo.approvalMode.value)
        assertEquals(ThemePreference.SYSTEM, repo.themePreference.value)
        assertFalse(repo.developerMode.value)
        assertEquals(AppControlMode.AUTO, repo.appControlMode.value)
        assertTrue(repo.showCursorOverlay.value)
        assertTrue(repo.showCaptionOverlay.value)
        assertTrue(repo.liveVoicePlayback.value)
        assertFalse(repo.hasAskedNotificationPermission())

        repo.setApprovalMode(ChatApprovalMode.TURBO)
        repo.setThemePreference(ThemePreference.DARK)
        repo.setDeveloperMode(true)
        repo.setAppControlMode(AppControlMode.ACCESSIBILITY)
        repo.setShowCursorOverlay(false)
        repo.setShowCaptionOverlay(false)
        repo.setLiveVoicePlayback(false)
        repo.markNotificationPermissionAsked()

        assertEquals(ChatApprovalMode.TURBO, repo.approvalMode.value)
        assertEquals(ThemePreference.DARK, repo.themePreference.value)
        assertTrue(repo.developerMode.value)
        assertEquals(AppControlMode.ACCESSIBILITY, repo.appControlMode.value)
        assertFalse(repo.showCursorOverlay.value)
        assertFalse(repo.showCaptionOverlay.value)
        assertFalse(repo.liveVoicePlayback.value)
        assertTrue(repo.hasAskedNotificationPermission())

        // Re-reading from the same backing store restores all persisted values.
        val restored = AppPreferencesRepository(storage)
        assertEquals(ChatApprovalMode.TURBO, restored.approvalMode.value)
        assertEquals(ThemePreference.DARK, restored.themePreference.value)
        assertTrue(restored.developerMode.value)
        assertEquals(AppControlMode.ACCESSIBILITY, restored.appControlMode.value)
        assertFalse(restored.showCursorOverlay.value)
        assertFalse(restored.showCaptionOverlay.value)
        assertFalse(restored.liveVoicePlayback.value)
        assertTrue(restored.hasAskedNotificationPermission())
    }

    @Test
    fun unknownWireValuesFallBackSafelyToDefaults() {
        val storage = InMemoryPreferencesStorage().apply {
            strings[AppPreferencesRepository.KEY_CHAT_APPROVAL_MODE] = "unknown_mode"
            strings[AppPreferencesRepository.KEY_THEME_PREF] = "neon"
            strings[AppPreferencesRepository.KEY_APP_CONTROL_MODE] = "invalid_engine"
        }

        val repo = AppPreferencesRepository(storage)
        assertEquals(ChatApprovalMode.ASK_SENSITIVE, repo.approvalMode.value)
        assertEquals(ThemePreference.SYSTEM, repo.themePreference.value)
        assertEquals(AppControlMode.AUTO, repo.appControlMode.value)
    }

    @Test
    fun foregroundTrackerCountsStartedActivitiesAndClampsAtZero() {
        val tracker = AppForegroundTracker()
        assertFalse(tracker.inForeground.value)
        assertEquals(0, tracker.currentStartedCount)

        // MainActivity starts -> foreground
        tracker.onActivityStartedEvent()
        assertTrue(tracker.inForeground.value)
        assertEquals(1, tracker.currentStartedCount)

        // QuickPromptActivity starts while MainActivity still visible -> count 2
        tracker.onActivityStartedEvent()
        assertTrue(tracker.inForeground.value)
        assertEquals(2, tracker.currentStartedCount)

        // MainActivity stops -> QuickPromptActivity keeps app in foreground
        tracker.onActivityStoppedEvent()
        assertTrue(tracker.inForeground.value)
        assertEquals(1, tracker.currentStartedCount)

        // QuickPromptActivity stops -> app moves to background
        tracker.onActivityStoppedEvent()
        assertFalse(tracker.inForeground.value)
        assertEquals(0, tracker.currentStartedCount)

        // Extra stop events never underflow below zero
        tracker.onActivityStoppedEvent()
        assertFalse(tracker.inForeground.value)
        assertEquals(0, tracker.currentStartedCount)
    }
}
