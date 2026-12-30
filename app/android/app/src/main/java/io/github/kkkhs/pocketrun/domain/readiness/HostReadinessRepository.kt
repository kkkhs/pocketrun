package io.github.kkkhs.pocketrun.domain.readiness

import android.os.Process
import io.github.kkkhs.pocketrun.AccessibilityServiceState
import io.github.kkkhs.pocketrun.engine.control.AppControlMode
import io.github.kkkhs.pocketrun.engine.control.ControlReadiness
import io.github.kkkhs.pocketrun.engine.control.DeviceControlRouter
import io.github.kkkhs.pocketrun.taskhost.AndroidHostReadiness
import io.github.kkkhs.pocketrun.taskhost.AndroidTaskCapabilities
import io.github.kkkhs.pocketrun.taskhost.DisplayEngineKind
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class LinuxReadinessState(
    val ready: Boolean = false,
    val rootfsGeneration: String? = null,
)

/**
 * Domain repository combining [DeviceControlRouter.readinessSnapshot] with Linux runtime readiness
 * into a single reactive [AndroidHostReadiness] stream.
 */
internal class HostReadinessRepository(
    private val controlReadinessProvider: () -> ControlReadiness,
    private val linuxStateProvider: () -> LinuxReadinessState,
    private val linuxPreparer: suspend () -> LinuxReadinessState,
    private val packageUidProvider: () -> Int = { Process.myUid() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Closeable {
    constructor(
        controlRouter: DeviceControlRouter,
        adapter: AndroidTaskCapabilities,
        runWithoutActiveTask: (action: () -> Unit) -> Unit,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(
        controlReadinessProvider = controlRouter::readinessSnapshot,
        linuxStateProvider = {
            val target = adapter.currentLinuxTarget()
            LinuxReadinessState(
                ready = target.verifiedLinuxSession,
                rootfsGeneration = target.rootfsGeneration.takeIf { target.verifiedLinuxSession },
            )
        },
        linuxPreparer = {
            var prepared = LinuxReadinessState()
            runWithoutActiveTask {
                val target = adapter.prepareLinuxEnvironment()
                prepared = LinuxReadinessState(
                    ready = target.verifiedLinuxSession,
                    rootfsGeneration = target.rootfsGeneration.takeIf { target.verifiedLinuxSession },
                )
            }
            prepared
        },
        packageUidProvider = { Process.myUid() },
        ioDispatcher = ioDispatcher,
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val observing = AtomicBoolean(false)

    private val _readiness = MutableStateFlow(
        AndroidHostReadiness(
            packageUid = packageUidProvider(),
            linuxReady = false,
            rootfsGeneration = null,
            displayReady = false,
            displayEpoch = null,
            displayId = null,
        ),
    )
    val readiness: StateFlow<AndroidHostReadiness> = _readiness.asStateFlow()

    fun startObserving(
        controlModeFlow: StateFlow<AppControlMode>,
        accessibilityStateFlow: StateFlow<AccessibilityServiceState>,
    ) {
        if (!observing.compareAndSet(false, true)) return
        scope.launch {
            controlModeFlow.collect { snapshotNow() }
        }
        scope.launch {
            accessibilityStateFlow.collect { snapshotNow() }
        }
    }

    fun snapshotNow(): AndroidHostReadiness {
        val uid = packageUidProvider()
        val linux = runCatching { linuxStateProvider() }.getOrDefault(LinuxReadinessState())
        val control = runCatching { controlReadinessProvider() }.getOrNull()
        val next = if (control != null) {
            val active = control.activeTarget
            val displayReady = active.packageUid == uid && active.isActiveTarget()
            AndroidHostReadiness(
                packageUid = uid,
                linuxReady = linux.ready,
                rootfsGeneration = linux.rootfsGeneration,
                displayReady = displayReady,
                displayEpoch = active.displayEpoch.takeIf { displayReady },
                displayId = active.displayId.takeIf { displayReady },
                activeEngine = if (displayReady) control.activeEngine else DisplayEngineKind.NONE,
                virtualDisplayReady = control.virtualDisplayReady,
                virtualDisplayId = control.virtualDisplayId,
                accessibilityReady = control.accessibilityReady,
            )
        } else {
            AndroidHostReadiness(
                packageUid = uid,
                linuxReady = linux.ready,
                rootfsGeneration = linux.rootfsGeneration,
                displayReady = false,
                displayEpoch = null,
                displayId = null,
                activeEngine = DisplayEngineKind.NONE,
                virtualDisplayReady = false,
                virtualDisplayId = null,
                accessibilityReady = false,
            )
        }
        _readiness.value = next
        return next
    }

    suspend fun refresh(): AndroidHostReadiness = withContext(ioDispatcher) {
        snapshotNow()
    }

    suspend fun prepareLinuxEnvironment(): AndroidHostReadiness = withContext(ioDispatcher) {
        linuxPreparer()
        snapshotNow()
    }

    override fun close() {
        scope.cancel()
    }
}
