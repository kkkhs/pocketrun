package io.github.kkkhs.pocketrun.engine.control

import io.github.kkkhs.pocketrun.taskhost.DemoObservation
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.TaskHostDisplayPort
import io.github.kkkhs.pocketrun.taskhost.ToolResult
import java.io.Closeable

/**
 * Shared TaskHostDisplayPort template encapsulating lifecycle locking, closed-state guards,
 * lastKnownTarget tracking, death listener dispatch, expected target verification,
 * and injectable post-action settle delays.
 */
internal open class BaseDisplayControlPort(
    protected val backend: DeviceControlBackend,
    private val sleeper: SettleSleeper = SettleSleeper.THREAD_SLEEP,
) : TaskHostDisplayPort, Closeable {
    private val lock = Any()
    private var closed = false
    private var lastKnown: DisplayTarget? = null
    private var deathListener: ((DisplayTarget) -> Unit)? = null
    private val deathRegistration: Closeable = backend.subscribeDeath { target ->
        val listener = synchronized(lock) {
            if (closed) {
                null
            } else {
                if (target.isActiveTarget()) lastKnown = target
                deathListener
            }
        }
        listener?.invoke(target)
    }

    override fun snapshot(): DisplayTarget {
        check(synchronized(lock) { !closed }) {
            "Display control port (${backend.engineKind.wireName}) is closed."
        }
        val current = backend.currentSnapshot()
        if (current.isActiveTarget()) {
            synchronized(lock) {
                if (!closed) lastKnown = current
            }
        }
        return current
    }

    override fun lastKnownTarget(): DisplayTarget? = synchronized(lock) { lastKnown }

    protected fun requireExpectedTarget(expected: DisplayTarget) {
        check(expected.engineKind == backend.engineKind && expected.isActiveTarget()) {
            "Display target does not match ${backend.engineKind.wireName} backend or is not active."
        }
        val current = snapshot()
        check(current == expected) {
            "Display target (${backend.engineKind.wireName}) is not ready or has changed."
        }
    }

    override fun observe(expected: DisplayTarget): ToolResult {
        requireExpectedTarget(expected)
        return backend.observeLegacyDemo(expected)
    }

    override fun observeDemo(expected: DisplayTarget): DemoObservation {
        requireExpectedTarget(expected)
        val observed = backend.observeDemo(expected)
        requireExpectedTarget(expected)
        return observed
    }

    override fun demoTap(expected: DisplayTarget, x: Int, y: Int): ToolResult {
        requireExpectedTarget(expected)
        return backend.demoTap(expected, x, y)
    }

    override fun demoText(expected: DisplayTarget, text: String): ToolResult {
        requireExpectedTarget(expected)
        return backend.demoText(expected, text)
    }

    override fun openApp(expected: DisplayTarget, packageName: String): ToolResult {
        requireExpectedTarget(expected)
        val output = backend.openApp(expected, packageName)
        return DisplayToolResultEncoder.encodeOpenApp(backend.sourceTag, expected, output)
    }

    override fun observeScreen(expected: DisplayTarget): ToolResult {
        requireExpectedTarget(expected)
        val output = backend.observeScreen(expected)
        return DisplayToolResultEncoder.encodeObserveScreen(backend.sourceTag, expected, output)
    }

    override fun appTap(expected: DisplayTarget, x: Int, y: Int): ToolResult {
        requireExpectedTarget(expected)
        val directUri = backend.tap(expected, x, y)
        sleeper.sleepMillis(backend.settleProfile.tapMs)
        val previewUri = directUri ?: backend.captureActionPreview(expected)
        return DisplayToolResultEncoder.encodeAppTap(backend.sourceTag, expected, previewUri)
    }

    override fun appSwipe(expected: DisplayTarget, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): ToolResult {
        requireExpectedTarget(expected)
        val directUri = backend.swipe(expected, x1, y1, x2, y2, durationMs)
        sleeper.sleepMillis(backend.settleProfile.swipeMs)
        val previewUri = directUri ?: backend.captureActionPreview(expected)
        return DisplayToolResultEncoder.encodeAppSwipe(backend.sourceTag, expected, previewUri)
    }

    override fun appInputText(expected: DisplayTarget, text: String): ToolResult {
        requireExpectedTarget(expected)
        val directUri = backend.inputText(expected, text)
        sleeper.sleepMillis(backend.settleProfile.inputTextMs)
        val previewUri = directUri ?: backend.captureActionPreview(expected)
        return DisplayToolResultEncoder.encodeAppInputText(backend.sourceTag, expected, previewUri)
    }

    override fun appPressKey(expected: DisplayTarget, key: String): ToolResult {
        requireExpectedTarget(expected)
        val directUri = backend.pressKey(expected, key)
        sleeper.sleepMillis(backend.settleProfile.pressKeyMs)
        val previewUri = directUri ?: backend.captureActionPreview(expected)
        return DisplayToolResultEncoder.encodeAppPressKey(backend.sourceTag, expected, key, previewUri)
    }

    override fun invalidate(expected: DisplayTarget) {
        backend.invalidate(expected)
    }

    override fun setDeathListener(listener: ((DisplayTarget) -> Unit)?) {
        synchronized(lock) {
            check(!closed || listener == null) {
                "Display control port (${backend.engineKind.wireName}) is closed."
            }
            deathListener = listener
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            deathListener = null
        }
        var failure: Throwable? = null
        try {
            deathRegistration.close()
        } catch (error: Throwable) {
            failure = error
        }
        try {
            backend.close()
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        failure?.let { throw it }
    }
}
