package io.github.kkkhs.pocketrun

import android.app.Application
import android.content.Context
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class VoiceHelpersTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun buildRecognizerIntentConfiguresChineseLocaleAndExtras() {
        val partialIntent = VoiceInputSession.buildRecognizerIntent(partial = true)
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, partialIntent.action)
        assertEquals(
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            partialIntent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL),
        )
        assertEquals(
            Locale.CHINA.toLanguageTag(),
            partialIntent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE),
        )
        assertEquals(
            Locale.CHINA.toLanguageTag(),
            partialIntent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE),
        )
        assertTrue(partialIntent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        assertEquals(1, partialIntent.getIntExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 0))
        assertTrue(partialIntent.getStringExtra(RecognizerIntent.EXTRA_PROMPT).orEmpty().isNotBlank())

        val nonPartialIntent = VoiceInputSession.buildRecognizerIntent(partial = false)
        assertFalse(nonPartialIntent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }

    @Test
    fun voiceInputSessionReportsErrorWhenNoSystemRecognizerAvailable() {
        assertFalse(VoiceInputSession.isDirectRecognitionAvailable(context))
        val errors = mutableListOf<String>()
        val listeningEvents = mutableListOf<Boolean>()
        val session = VoiceInputSession(
            context = context,
            onListeningChanged = { listeningEvents += it },
            onPartialText = {},
            onFinalText = {},
            onError = { errors += it },
        )

        session.start()
        assertEquals(1, errors.size)
        assertTrue(errors.single().contains("语音识别"))
        assertTrue(listeningEvents.isEmpty())
        session.destroy()
    }

    @Test
    fun voiceReadAloudControllerLazilyInitializesMultiChunkSpeaksAndResetsOnFinalDone() {
        val controller = VoiceReadAloudController(context)
        try {
            assertNull(controller.speakingItemId.value)
            assertNull("TTS must not initialize before first user tap", reflectField<TextToSpeech>(controller, "tts"))

            val emptyUnavailable = mutableListOf<String>()
            controller.toggleSpeak("empty-2", "   ") { emptyUnavailable += it }
            assertEquals(1, emptyUnavailable.size)
            assertNull(controller.speakingItemId.value)

            val longMarkdown = buildString {
                repeat(16) { idx ->
                    append("第 ${idx + 1} 段要点说明：今天需要完成架构测试闭环验证，并确保每个模块都可离线运行。")
                }
            }
            val expectedChunks = VoiceSpeechFormatter.splitChunks(VoiceSpeechFormatter.toSpeakableText(longMarkdown))
            assertTrue("Expected multi-chunk payload (> 1 chunk)", expectedChunks.size > 1)

            val speakUnavailable = mutableListOf<String>()
            controller.toggleSpeak("msg-1", longMarkdown) { speakUnavailable += it }
            assertEquals("msg-1", controller.speakingItemId.value)

            val tts = reflectField<TextToSpeech>(controller, "tts")
            assertNotNull("TTS should initialize lazily on first valid speak", tts)
            val shadowTts = shadowOf(tts!!)
            shadowTts.onInitListener?.onInit(TextToSpeech.SUCCESS)

            val lastUtteranceId = reflectField<String>(controller, "lastUtteranceId")
            assertNotNull("Expected lastUtteranceId after multi-chunk speak", lastUtteranceId)
            val prefix = lastUtteranceId!!.substringBeforeLast("_") + "_"
            val listener = reflectField<UtteranceProgressListener>(tts, "mUtteranceProgressListener")
                ?: shadowTts.utteranceProgressListener
            assertNotNull("Expected UtteranceProgressListener registered on TTS", listener)

            // Non-final chunk completion must keep speakingItemId active
            listener!!.onDone("${prefix}0")
            assertEquals("msg-1", controller.speakingItemId.value)

            // Final chunk completion resets speakingItemId to null
            listener.onDone(lastUtteranceId)
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(controller.speakingItemId.value)
            assertTrue(speakUnavailable.isEmpty())
        } finally {
            controller.close()
        }
    }

    @Test
    fun voiceReadAloudControllerTogglesStopOnSecondTapAndHandlesInitFailure() {
        val controller = VoiceReadAloudController(context)
        try {
            controller.toggleSpeak("msg-toggle", "你好，这是第一段测试朗读内容。")
            assertEquals("msg-toggle", controller.speakingItemId.value)

            val tts = reflectField<TextToSpeech>(controller, "tts")!!
            val shadowTts = shadowOf(tts)
            shadowTts.onInitListener?.onInit(TextToSpeech.SUCCESS)
            assertEquals("msg-toggle", controller.speakingItemId.value)

            // Tapping the same item again immediately stops playback and clears state
            controller.toggleSpeak("msg-toggle", "你好，这是第一段测试朗读内容。")
            assertNull(controller.speakingItemId.value)
            assertTrue(shadowTts.isStopped)
        } finally {
            controller.close()
        }

        // Separate controller verifying TextToSpeech.ERROR callback invokes onUnavailable and resets state
        val failingController = VoiceReadAloudController(context)
        try {
            val errors = mutableListOf<String>()
            failingController.toggleSpeak("msg-fail", "测试引擎不可用回调。") { errors += it }
            assertEquals("msg-fail", failingController.speakingItemId.value)

            val tts = reflectField<TextToSpeech>(failingController, "tts")!!
            shadowOf(tts).onInitListener?.onInit(TextToSpeech.ERROR)

            assertNull(failingController.speakingItemId.value)
            assertEquals(1, errors.size)
            assertTrue(errors.single().contains("朗读"))
        } finally {
            failingController.close()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> reflectField(target: Any, fieldName: String): T? {
        var current: Class<*>? = target.javaClass
        while (current != null) {
            try {
                val field = current.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.get(target) as? T
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }
}
