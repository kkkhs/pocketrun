package io.github.kkkhs.pocketrun.engine.control

import android.os.Process
import io.github.kkkhs.pocketrun.taskhost.DemoObservation
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import io.github.kkkhs.pocketrun.taskhost.DisplayTarget
import io.github.kkkhs.pocketrun.taskhost.TaskHostDisplayPort
import io.github.kkkhs.pocketrun.taskhost.ToolResult
import java.io.Closeable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Dual-engine [TaskHostDisplayPort] router unifying:
 * 1) Privileged Wireless ADB background VirtualDisplay ([DisplayEngineKind.VIRTUAL_DISPLAY])
 * 2) Zero-ADB AccessibilityService live main-screen control ([DisplayEngineKind.ACCESSIBILITY])
 *
 * Supports AUTO / ACCESSIBILITY / VIRTUAL_DISPLAY mode selection at snapshot time, while strictly
 * routing in-flight operations by the explicit [DisplayTarget.engineKind] bound at task start so
 * mid-task mode switches can never cross-route between engines.
 */
internal class DeviceControlRouter private constructor(
    private val virtualPort: TaskHostDisplayPort,
    private val accessibilityPort: TaskHostDisplayPort,
    private val modeProvider: () -> AppControlMode,
    private val packageUidProvider: () -> Int,
) : TaskHostDisplayPort, Closeable {
    constructor(
        virtualPort: TaskHostDisplayPort,
        accessibilityPort: TaskHostDisplayPort,
        modeFlow: StateFlow<AppControlMode>,
        packageUidProvider: () -> Int = { Process.myUid() },
    ) : this(
        virtualPort = virtualPort,
        accessibilityPort = accessibilityPort,
        modeProvider = { modeFlow.value },
        packageUidProvider = packageUidProvider,
    )

    private val lock = Any()
    private var deathListener: ((DisplayTarget) -> Unit)? = null
    private var closed = false

    private val _deathEvents = MutableSharedFlow<DisplayTarget>(extraBufferCapacity = 16)
    val deathEvents: SharedFlow<DisplayTarget> = _deathEvents.asSharedFlow()

    init {
        virtualPort.setDeathListener { target -> forwardDeath(target) }
        accessibilityPort.setDeathListener { target -> forwardDeath(target) }
    }

    fun readinessSnapshot(): ControlReadiness {
        if (synchronized(lock) { closed }) {
            val inactive = unavailable()
            return ControlReadiness(
                activeEngine = DisplayEngineKind.NONE,
                activeTarget = inactive,
                virtualDisplayReady = false,
                virtualDisplayId = null,
                virtualDisplayEpoch = null,
                accessibilityReady = false,
                accessibilityEpoch = null,
            )
        }
        val vSnap = runCatching { virtualPort.snapshot() }.getOrNull()
        val aSnap = runCatching { accessibilityPort.snapshot() }.getOrNull()
        val vReady = vSnap != null &&
            vSnap.engineKind == DisplayEngineKind.VIRTUAL_DISPLAY &&
            vSnap.isActiveTarget()
        val aReady = aSnap != null &&
            aSnap.engineKind == DisplayEngineKind.ACCESSIBILITY &&
            aSnap.isActiveTarget()
        val activeTarget = selectActiveTarget(vSnap, aSnap, vReady, aReady)
        val activeEngine = if (activeTarget.isActiveTarget()) activeTarget.engineKind else DisplayEngineKind.NONE
        return ControlReadiness(
            activeEngine = activeEngine,
            activeTarget = activeTarget,
            virtualDisplayReady = vReady,
            virtualDisplayId = vSnap?.displayId?.takeIf { vReady && it > 0 },
            virtualDisplayEpoch = vSnap?.displayEpoch?.takeIf { vReady && it > 0L },
            accessibilityReady = aReady,
            accessibilityEpoch = aSnap?.displayEpoch?.takeIf { aReady && it > 0L },
        )
    }

    fun activeEngineName(): String = readinessSnapshot().activeEngine.wireName

    override fun snapshot(): DisplayTarget {
        check(synchronized(lock) { !closed }) { "Device control router is closed." }
        return readinessSnapshot().activeTarget
    }

    override fun lastKnownTarget(): DisplayTarget? = when (modeProvider()) {
        AppControlMode.VIRTUAL_DISPLAY -> virtualPort.lastKnownTarget()
        AppControlMode.ACCESSIBILITY -> accessibilityPort.lastKnownTarget()
        AppControlMode.AUTO -> virtualPort.lastKnownTarget() ?: accessibilityPort.lastKnownTarget()
    }

    override fun observe(expected: DisplayTarget): ToolResult =
        portFor(expected).observe(expected)

    override fun observeDemo(expected: DisplayTarget): DemoObservation =
        portFor(expected).observeDemo(expected)

    override fun demoTap(expected: DisplayTarget, x: Int, y: Int): ToolResult =
        portFor(expected).demoTap(expected, x, y)

    override fun demoText(expected: DisplayTarget, text: String): ToolResult =
        portFor(expected).demoText(expected, text)

    override fun openApp(expected: DisplayTarget, packageName: String): ToolResult =
        portFor(expected).openApp(expected, packageName)

    override fun observeScreen(expected: DisplayTarget): ToolResult =
        portFor(expected).observeScreen(expected)

    override fun appTap(expected: DisplayTarget, x: Int, y: Int): ToolResult =
        portFor(expected).appTap(expected, x, y)

    override fun appSwipe(
        expected: DisplayTarget,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
    ): ToolResult = portFor(expected).appSwipe(expected, x1, y1, x2, y2, durationMs)

    override fun appInputText(expected: DisplayTarget, text: String): ToolResult =
        portFor(expected).appInputText(expected, text)

    override fun appPressKey(expected: DisplayTarget, key: String): ToolResult =
        portFor(expected).appPressKey(expected, key)

    override fun invalidate(expected: DisplayTarget) =
        portFor(expected).invalidate(expected)

    override fun setDeathListener(listener: ((DisplayTarget) -> Unit)?) {
        synchronized(lock) {
            check(!closed || listener == null) { "Device control router is closed." }
            deathListener = listener
        }
    }

    override fun close() {
        val oldTargets: List<DisplayTarget>
        val previousListener: ((DisplayTarget) -> Unit)?
        synchronized(lock) {
            if (closed) return
            oldTargets = listOf(virtualPort, accessibilityPort)
                .mapNotNull { port ->
                    (runCatching { port.snapshot() }.getOrNull()?.takeIf { it.isActiveTarget() }
                        ?: runCatching { port.lastKnownTarget() }.getOrNull())
                        ?.takeIf { it.isActiveTarget() }
                }
                .distinct()
            previousListener = deathListener
            closed = true
            deathListener = null
        }
        var closeFailure: Throwable? = null
        try {
            runCatching { virtualPort.setDeathListener(null) }
            runCatching { accessibilityPort.setDeathListener(null) }
            try {
                (virtualPort as? Closeable)?.close()
            } catch (error: Throwable) {
                closeFailure = error
            }
            try {
                (accessibilityPort as? Closeable)?.close()
            } catch (error: Throwable) {
                if (closeFailure == null) closeFailure = error else closeFailure.addSuppressed(error)
            }
        } finally {
            for (target in oldTargets) {
                _deathEvents.tryEmit(target)
                runCatching { previousListener?.invoke(target) }
            }
        }
        closeFailure?.let { throw it }
    }

    private fun portFor(expected: DisplayTarget): TaskHostDisplayPort {
        check(synchronized(lock) { !closed }) { "Device control router is closed." }
        return when (expected.engineKind) {
            DisplayEngineKind.VIRTUAL_DISPLAY -> virtualPort
            DisplayEngineKind.ACCESSIBILITY -> accessibilityPort
            DisplayEngineKind.NONE -> throw IllegalStateException("Display target has no bound control engine.")
        }
    }

    private fun selectActiveTarget(
        vSnap: DisplayTarget?,
        aSnap: DisplayTarget?,
        vReady: Boolean,
        aReady: Boolean,
    ): DisplayTarget = when (modeProvider()) {
        AppControlMode.VIRTUAL_DISPLAY -> if (vReady) checkNotNull(vSnap) else unavailable()
        AppControlMode.ACCESSIBILITY -> if (aReady) checkNotNull(aSnap) else unavailable()
        AppControlMode.AUTO -> when {
            vReady -> checkNotNull(vSnap)
            aReady -> checkNotNull(aSnap)
            else -> unavailable()
        }
    }

    private fun forwardDeath(target: DisplayTarget) {
        val listener = synchronized(lock) {
            if (closed) return
            deathListener
        }
        _deathEvents.tryEmit(target)
        listener?.invoke(target)
    }

    private fun unavailable(): DisplayTarget = DisplayTarget(
        displayEpoch = 0L,
        displayId = -1,
        packageUid = packageUidProvider(),
        backendReady = false,
        engineKind = DisplayEngineKind.NONE,
    )

    companion object {
        internal fun withModeProvider(
            virtualPort: TaskHostDisplayPort,
            accessibilityPort: TaskHostDisplayPort,
            modeProvider: () -> AppControlMode,
            packageUidProvider: () -> Int = { Process.myUid() },
        ): DeviceControlRouter = DeviceControlRouter(
            virtualPort = virtualPort,
            accessibilityPort = accessibilityPort,
            modeProvider = modeProvider,
            packageUidProvider = packageUidProvider,
        )
    }
}
