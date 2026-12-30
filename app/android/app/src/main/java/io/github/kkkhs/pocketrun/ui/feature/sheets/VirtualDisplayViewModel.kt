package io.github.kkkhs.pocketrun.ui.feature.sheets

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kkkhs.pocketrun.AdbController
import io.github.kkkhs.pocketrun.PrivilegedBackendController
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class VirtualDisplayFrame(
    val displayId: Int,
    val width: Int,
    val height: Int,
    val frameTimestampNanos: Long,
    val bitmap: Bitmap?,
)

/** Narrow virtual-display streaming and input-injection contract for pure-JVM testing. */
internal interface VirtualDisplayGateway {
    suspend fun captureLiveFrame(displayId: Int): VirtualDisplayFrame
    suspend fun injectAppTap(displayId: Int, x: Int, y: Int): Boolean
    suspend fun injectAppSwipe(
        displayId: Int,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
    ): Boolean
    suspend fun injectAppText(displayId: Int, text: String): Boolean
    suspend fun injectAppKey(displayId: Int, key: String): Boolean
    suspend fun releaseDisplay(): PrivilegedBackendController.DisplayInfo
}

internal class AdbVirtualDisplayGateway(
    private val adb: AdbController,
) : VirtualDisplayGateway {
    override suspend fun captureLiveFrame(displayId: Int): VirtualDisplayFrame {
        val frame = adb.captureLiveFrame(displayId)
        return VirtualDisplayFrame(
            displayId = frame.displayId,
            width = frame.width,
            height = frame.height,
            frameTimestampNanos = frame.frameTimestampNanos,
            bitmap = frame.bitmap,
        )
    }

    override suspend fun injectAppTap(displayId: Int, x: Int, y: Int): Boolean =
        adb.injectAppTap(displayId, x, y)

    override suspend fun injectAppSwipe(
        displayId: Int,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
    ): Boolean = adb.injectAppSwipe(displayId, x1, y1, x2, y2, durationMs)

    override suspend fun injectAppText(displayId: Int, text: String): Boolean =
        adb.injectAppText(displayId, text)

    override suspend fun injectAppKey(displayId: Int, key: String): Boolean =
        adb.injectAppKey(displayId, key)

    override suspend fun releaseDisplay(): PrivilegedBackendController.DisplayInfo =
        adb.releaseDisplay()
}

internal data class VirtualDisplayUiState(
    val liveFrame: VirtualDisplayFrame? = null,
    val busy: Boolean = false,
    val inputOpen: Boolean = false,
    val textToSend: String = "",
    val error: String? = null,
)

internal sealed interface VirtualDisplayEffect {
    data object Released : VirtualDisplayEffect
}

/**
 * ViewModel owning zero-disk RAM bitmap polling and 1:1 touch/swipe/key/text input injection
 * for the live background virtual display sheet.
 */
internal class VirtualDisplayViewModel(
    private val gateway: VirtualDisplayGateway,
    private val readinessRefresher: suspend () -> Unit,
    private val activePollIntervalMs: Long = 350L,
    private val idlePollIntervalMs: Long = 700L,
    private val postTapRefreshDelayMs: Long = 140L,
    private val postActionRefreshDelayMs: Long = 160L,
) : ViewModel() {
    private val _uiState = MutableStateFlow(VirtualDisplayUiState())
    val uiState: StateFlow<VirtualDisplayUiState> = _uiState.asStateFlow()

    private val _effects = Channel<VirtualDisplayEffect>(Channel.BUFFERED)
    val effects: Flow<VirtualDisplayEffect> = _effects.receiveAsFlow()

    private var streamJob: Job? = null
    private var boundDisplayId: Int? = null
    @Volatile private var agentActive: Boolean = false

    fun bindDisplay(displayId: Int, isAgentActive: Boolean) {
        agentActive = isAgentActive
        if (boundDisplayId == displayId && streamJob?.isActive == true) {
            return
        }
        boundDisplayId = displayId
        restartStreaming(displayId)
    }

    fun stopStreaming() {
        streamJob?.cancel()
        streamJob = null
    }

    fun resetSession() {
        stopStreaming()
        boundDisplayId = null
        _uiState.value = VirtualDisplayUiState()
    }

    fun onTap(displayId: Int, x: Float, y: Float, boxWidth: Int, boxHeight: Int) {
        val mapped = mapTouchToVirtual(x, y, boxWidth, boxHeight) ?: return
        viewModelScope.launch {
            runCatching {
                gateway.injectAppTap(displayId, mapped.first, mapped.second)
                delay(postTapRefreshDelayMs)
                refreshFrame(displayId, silent = true)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update { it.copy(error = err.message) }
            }
        }
    }

    fun onSwipe(
        displayId: Int,
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        boxWidth: Int,
        boxHeight: Int,
        elapsedMs: Long,
    ) {
        if (boxWidth <= 0 || boxHeight <= 0) return
        val dist = hypot((endX - startX).toDouble(), (endY - startY).toDouble())
        if (dist < MIN_SWIPE_DISTANCE_PX) return
        val start = mapTouchToVirtual(startX, startY, boxWidth, boxHeight) ?: return
        val end = mapTouchToVirtual(endX, endY, boxWidth, boxHeight) ?: return
        val dur = elapsedMs.toInt().coerceIn(140, 900)
        viewModelScope.launch {
            runCatching {
                gateway.injectAppSwipe(displayId, start.first, start.second, end.first, end.second, dur)
                delay(postActionRefreshDelayMs)
                refreshFrame(displayId, silent = true)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update { it.copy(error = err.message) }
            }
        }
    }

    fun onKeyPress(displayId: Int, key: String) {
        viewModelScope.launch {
            runCatching {
                gateway.injectAppKey(displayId, key)
                delay(postActionRefreshDelayMs)
                refreshFrame(displayId, silent = true)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update { it.copy(error = err.message) }
            }
        }
    }

    fun onToggleInput() {
        _uiState.update { it.copy(inputOpen = !it.inputOpen) }
    }

    fun onTextChanged(raw: String) {
        _uiState.update { it.copy(textToSend = raw.take(MAX_TEXT_LENGTH)) }
    }

    fun onSendText(displayId: Int) {
        val content = _uiState.value.textToSend.trim()
        if (_uiState.value.busy || content.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null) }
            try {
                gateway.injectAppText(displayId, content)
                _uiState.update { it.copy(textToSend = "", inputOpen = false) }
                delay(postActionRefreshDelayMs)
                refreshFrame(displayId, silent = true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                _uiState.update { it.copy(error = e.message ?: "输入失败。") }
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    fun onManualRefresh(displayId: Int) {
        restartStreaming(displayId)
        viewModelScope.launch {
            refreshFrame(displayId, silent = false)
        }
    }

    fun onReleaseDisplay() {
        if (_uiState.value.busy) return
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null) }
            runCatching {
                gateway.releaseDisplay()
                readinessRefresher()
                stopStreaming()
                _effects.send(VirtualDisplayEffect.Released)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update { it.copy(error = err.message ?: "关闭分身失败。", busy = false) }
            }
        }
    }

    private fun restartStreaming(displayId: Int) {
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            while (true) {
                val state = _uiState.value
                if (!state.inputOpen && !state.busy) {
                    runCatching { gateway.captureLiveFrame(displayId) }
                        .onSuccess { frame -> _uiState.update { it.copy(liveFrame = frame) } }
                }
                delay(if (agentActive) activePollIntervalMs else idlePollIntervalMs)
            }
        }
    }

    private suspend fun refreshFrame(displayId: Int, silent: Boolean) {
        if (!silent) {
            _uiState.update { it.copy(busy = true, error = null) }
        }
        try {
            val frame = gateway.captureLiveFrame(displayId)
            _uiState.update { it.copy(liveFrame = frame) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Throwable) {
            if (!silent) {
                _uiState.update { it.copy(error = e.message ?: "无法刷新画面。") }
            }
        } finally {
            if (!silent) {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    override fun onCleared() {
        stopStreaming()
        super.onCleared()
    }

    companion object {
        const val VIRTUAL_WIDTH = 720
        const val VIRTUAL_HEIGHT = 1280
        private const val MIN_SWIPE_DISTANCE_PX = 18.0
        private const val MAX_TEXT_LENGTH = 256

        fun mapTouchToVirtual(x: Float, y: Float, boxWidth: Int, boxHeight: Int): Pair<Int, Int>? {
            if (boxWidth <= 0 || boxHeight <= 0) return null
            val vx = ((x / boxWidth) * VIRTUAL_WIDTH.toFloat()).roundToInt().coerceIn(0, VIRTUAL_WIDTH - 1)
            val vy = ((y / boxHeight) * VIRTUAL_HEIGHT.toFloat()).roundToInt().coerceIn(0, VIRTUAL_HEIGHT - 1)
            return vx to vy
        }
    }
}
