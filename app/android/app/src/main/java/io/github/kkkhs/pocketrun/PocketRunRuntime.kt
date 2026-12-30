package io.github.kkkhs.pocketrun

import io.github.kkkhs.pocketrun.di.AppContainer
import java.io.Closeable

/**
 * Thin compatibility facade forwarding legacy UI references to [AppContainer].
 * Removed in Phase 4 once Compose screens migrate to ViewModels.
 */
internal class PocketRunRuntime(
    internal val container: AppContainer,
) : Closeable {
    val adb: AdbController
        get() = container.adb

    val agent: PocketRunController
        get() = container.agent

    val liveScreen: LiveVoiceScreenController
        get() = container.liveScreen

    override fun close() {
        container.close()
    }
}
