package io.github.kkkhs.pocketrun

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Native Android speech-to-text controller for one-tap voice input.
 * Uses on-device/system SpeechRecognizer when available, and provides a standard RecognizerIntent
 * fallback for devices that only expose system voice input via an Activity.
 */
internal class VoiceInputSession(
    private val context: Context,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onPartialText: (String) -> Unit,
    private val onFinalText: (String) -> Unit,
    private val onError: (String) -> Unit,
) {
    private var recognizer: SpeechRecognizer? = null
    private var active = false

    fun start() {
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("当前设备未开启系统语音识别服务，可使用键盘语音输入。")
            return
        }
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (sr == null) {
            onError("无法初始化语音识别，请稍后重试。")
            return
        }
        recognizer = sr
        active = true
        onListeningChanged(true)
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                if (active) {
                    active = false
                    onListeningChanged(false)
                }
            }

            override fun onError(error: Int) {
                active = false
                onListeningChanged(false)
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "麦克风录音异常，请检查权限后重试。"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "请先授予麦克风权限。"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "语音识别需要网络连接，请检查网络。"
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "没有听清，请靠近麦克风再试一次。"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "语音服务正忙，请稍等一秒再点。"
                    SpeechRecognizer.ERROR_CLIENT -> ""
                    else -> "当前设备暂不支持直接语音识别，可使用输入法自带语音。"
                }
                if (msg.isNotEmpty()) onError(msg)
                releaseInternal()
            }

            override fun onResults(results: Bundle?) {
                active = false
                onListeningChanged(false)
                val best = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (best.isNotEmpty()) {
                    onFinalText(best)
                } else {
                    onError("没有识别到有效文字，请再说一次。")
                }
                releaseInternal()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    onPartialText(partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = buildRecognizerIntent(partial = true)
        runCatching { sr.startListening(intent) }.onFailure {
            active = false
            onListeningChanged(false)
            releaseInternal()
            onError("无法启动系统语音识别。")
        }
    }

    fun stop() {
        if (active) {
            active = false
            onListeningChanged(false)
            runCatching { recognizer?.stopListening() }
        }
        releaseInternal()
    }

    fun destroy() {
        active = false
        releaseInternal()
    }

    private fun releaseInternal() {
        val sr = recognizer
        recognizer = null
        if (sr != null) {
            runCatching { sr.cancel() }
            runCatching { sr.destroy() }
        }
    }

    companion object {
        fun isDirectRecognitionAvailable(context: Context): Boolean =
            runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

        fun hasRecognizerActivity(context: Context): Boolean = runCatching {
            val intent = buildRecognizerIntent(partial = false)
            context.packageManager.resolveActivity(intent, 0) != null
        }.getOrDefault(false)

        fun buildRecognizerIntent(partial: Boolean): Intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.CHINA.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.CHINA.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, partial)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "请说出你想让 PocketRun 做的事…")
            }
    }
}
