package io.github.kkkhs.pocketrun

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.kkkhs.pocketrun.taskhost.ChatPhase

/**
 * Android Control Center / Quick Settings Tile for 1-tap floating popup wakeup from ANY app.
 * Also displays live agent progress / phone-twin readiness right in the system shade.
 */
class PocketRunTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, QuickPromptActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                401,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val app = application as? MainApplication
        val container = app?.container
        val chat = container?.chatCoordinator?.chatRuntime?.value
        val displayReady = container?.readinessRepository?.readiness?.value?.displayReady == true
        val liveActive = container?.liveScreen?.state?.value?.active == true
        val a11yReady = container?.accessibilityBridge?.state?.value?.connected == true

        val isRunning = chat?.phase in setOf(ChatPhase.STREAMING, ChatPhase.TOOL_EXECUTING, ChatPhase.WAITING_APPROVAL)
        tile.label = "PocketRun"
        tile.state = when {
            liveActive || isRunning || displayReady || a11yReady -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                liveActive -> "实时看屏中"
                chat?.phase == ChatPhase.WAITING_APPROVAL -> "等待确认"
                isRunning -> "运行中 · 第 ${(chat?.activeTools?.size ?: 0) + 1} 步"
                a11yReady -> "看屏已就绪"
                displayReady -> "分身已就绪"
                else -> "快捷唤醒"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestRefresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, PocketRunTileService::class.java))
            }
        }
    }
}
