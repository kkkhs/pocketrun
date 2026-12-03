package io.github.kkkhs.pocketrun

import android.content.Context
import java.io.Closeable

/** Process-scoped pure-Kotlin runtime graph owning wireless ADB, VirtualDisplay, and Agent engine. */
internal class PocketRunRuntime(context: Context) : Closeable {
    val adb = AdbController(context)
    val agent = PocketRunController(context)

    override fun close() {
        runCatching { agent.close() }
        runCatching { adb.close() }
    }
}
