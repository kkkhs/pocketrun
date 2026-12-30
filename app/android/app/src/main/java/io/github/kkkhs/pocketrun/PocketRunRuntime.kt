package io.github.kkkhs.pocketrun

import android.content.Context
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import java.io.Closeable

/** Process-scoped pure-Kotlin runtime graph owning dual-engine display control, Agent engine, and Live Screen. */
internal class PocketRunRuntime(context: Context) : Closeable {
    private val prefs = context.getSharedPreferences("pocketrun_chat_prefs", Context.MODE_PRIVATE)
    val adb = AdbController(
        context = context,
        controlModeProvider = { AppControlMode.fromWire(prefs.getString("app_control_mode", null)) },
        showCursorProvider = { prefs.getBoolean("show_cursor_overlay", true) },
    )
    val agent = PocketRunController(context)
    val liveScreen = LiveVoiceScreenController(context, agent)

    override fun close() {
        runCatching { liveScreen.close() }
        runCatching { agent.close() }
        runCatching { adb.close() }
    }
}
