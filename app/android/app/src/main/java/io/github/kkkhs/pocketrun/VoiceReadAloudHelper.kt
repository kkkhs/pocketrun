package io.github.kkkhs.pocketrun

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.Closeable
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object VoiceSpeechFormatter {
    private val FENCED_CODE_REGEX = Regex("```[\\s\\S]*?```")
    private val MD_LINK_REGEX = Regex("\\[([^\\]]+)]\\(([^)]+)\\)")
    private val BARE_URL_REGEX = Regex("https?://[^\\s\\u3000\\u3002\\uff0c,;)\\]]+")
    private val INLINE_CODE_REGEX = Regex("`([^`]*)`")
    private val DECOR_REGEX = Regex("[*_~#>|]+")
    private val LIST_PREFIX_REGEX = Regex("(?m)^\\s*[-•+]\\s+")

    fun toSpeakableText(markdown: String, maxChars: Int = 2_400): String {
        val noCode = FENCED_CODE_REGEX.replace(markdown, "（代码示例略）")
        val noLinks = MD_LINK_REGEX.replace(noCode, "$1")
        val noUrls = BARE_URL_REGEX.replace(noLinks, "")
        val noInline = INLINE_CODE_REGEX.replace(noUrls, "$1")
        val noList = LIST_PREFIX_REGEX.replace(noInline, "")
        val noDecor = DECOR_REGEX.replace(noList, " ")
        val lines = noDecor
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() && !it.matches(Regex("^[-:=\\s]+$")) }
        val joined = lines.joinToString("。").replace(Regex("([。！？!?])。+"), "$1").trim()
        return if (joined.length > maxChars) joined.take(maxChars).trimEnd() else joined
    }

    fun splitChunks(text: String, maxChunkChars: Int = 360): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= maxChunkChars) return listOf(clean)
        val out = mutableListOf<String>()
        var cursor = 0
        while (cursor < clean.length) {
            val end = minOf(cursor + maxChunkChars, clean.length)
            if (end == clean.length) {
                out += clean.substring(cursor).trim()
                break
            }
            var split = -1
            for (i in end downTo cursor + maxChunkChars / 2) {
                val c = clean[i - 1]
                if (c == '。' || c == '！' || c == '？' || c == '.' || c == '!' || c == '?' || c == '；' || c == '\n') {
                    split = i
                    break
                }
            }
            val cut = if (split > cursor) split else end
            val piece = clean.substring(cursor, cut).trim()
            if (piece.isNotEmpty()) out += piece
            cursor = cut
        }
        return out
    }
}

/**
 * Pure-Android native TextToSpeech controller shared across Chat and Today's Inbox.
 * Zero external dependencies; lazily initializes on first user tap so cold-start stays instant.
 */
internal class VoiceReadAloudController(private val context: Context) : Closeable {
    private val lock = Any()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var initializing = false
    private var disposed = false
    private var pendingSpeak: Pair<String, String>? = null
    private var lastUtteranceId: String? = null

    private val _speakingItemId = MutableStateFlow<String?>(null)
    val speakingItemId: StateFlow<String?> = _speakingItemId.asStateFlow()

    fun toggleSpeak(
        itemId: String,
        markdownText: String,
        onUnavailable: (String) -> Unit = {},
    ) {
        synchronized(lock) {
            if (disposed) return
            if (_speakingItemId.value == itemId) {
                stopLocked()
                return
            }
            val speakable = VoiceSpeechFormatter.toSpeakableText(markdownText)
            if (speakable.isBlank()) {
                onUnavailable("没有可朗读的文本内容")
                return
            }
            if (ready && tts != null) {
                speakNowLocked(itemId, speakable, onUnavailable)
                return
            }
            pendingSpeak = itemId to speakable
            _speakingItemId.value = itemId
            if (!initializing) {
                initializing = true
                runCatching {
                    tts = TextToSpeech(context.applicationContext) { status ->
                        synchronized(lock) {
                            initializing = false
                            if (disposed) {
                                runCatching { tts?.shutdown() }
                                tts = null
                                return@synchronized
                            }
                            if (status == TextToSpeech.SUCCESS) {
                                ready = true
                                configureEngineLocked()
                                val pending = pendingSpeak
                                pendingSpeak = null
                                if (pending != null) {
                                    speakNowLocked(pending.first, pending.second, onUnavailable)
                                }
                            } else {
                                ready = false
                                pendingSpeak = null
                                _speakingItemId.value = null
                                onUnavailable("当前设备未启用系统语音朗读引擎")
                            }
                        }
                    }
                }.onFailure {
                    initializing = false
                    pendingSpeak = null
                    _speakingItemId.value = null
                    onUnavailable("当前设备暂不支持系统语音朗读")
                }
            }
        }
    }

    fun stop() {
        synchronized(lock) { stopLocked() }
    }

    override fun close() {
        synchronized(lock) {
            disposed = true
            pendingSpeak = null
            _speakingItemId.value = null
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            tts = null
            ready = false
        }
    }

    private fun configureEngineLocked() {
        val engine = tts ?: return
        val zhResult = engine.setLanguage(Locale.CHINA)
        if (zhResult == TextToSpeech.LANG_MISSING_DATA || zhResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.getDefault())
        }
        engine.setSpeechRate(1.05f)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                synchronized(lock) {
                    if (utteranceId != null && utteranceId == lastUtteranceId) {
                        _speakingItemId.value = null
                    }
                }
            }

            @Deprecated("Deprecated in Android API 21")
            override fun onError(utteranceId: String?) {
                synchronized(lock) {
                    if (utteranceId == lastUtteranceId) _speakingItemId.value = null
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                synchronized(lock) {
                    if (utteranceId == lastUtteranceId) _speakingItemId.value = null
                }
            }
        })
    }

    private fun speakNowLocked(itemId: String, text: String, onUnavailable: (String) -> Unit) {
        val engine = tts ?: return
        val chunks = VoiceSpeechFormatter.splitChunks(text)
        if (chunks.isEmpty()) {
            _speakingItemId.value = null
            return
        }
        _speakingItemId.value = itemId
        val prefix = "utt_${System.nanoTime()}_"
        lastUtteranceId = "$prefix${chunks.lastIndex}"
        chunks.forEachIndexed { idx, chunk ->
            val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val code = engine.speak(chunk, mode, Bundle(), "$prefix$idx")
            if (code == TextToSpeech.ERROR) {
                _speakingItemId.value = null
                onUnavailable("朗读启动失败，请检查系统 TTS 语音包")
                return
            }
        }
    }

    private fun stopLocked() {
        pendingSpeak = null
        lastUtteranceId = null
        _speakingItemId.value = null
        runCatching { tts?.stop() }
    }
}
