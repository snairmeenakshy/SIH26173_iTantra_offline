package com.itantra.offline.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import com.itantra.offline.model.Language
import java.util.Locale

/**
 * Offline Text-To-Speech (TTS) Engine supporting 10 Indian Languages & English.
 */
class OfflineTtsEngine(private val context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context, this)
    private var isInitialized = false

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isInitialized = true
            tts?.language = Locale.ENGLISH
        }
    }

    fun speak(text: String, language: Language, queueMode: Int = TextToSpeech.QUEUE_FLUSH) {
        if (!isInitialized) return

        val locale = language.locale
        val result = tts?.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Fallback to English if exact voice data missing on standard device
            tts?.language = Locale.ENGLISH
        }

        tts?.speak(text, queueMode, null, "Utterance_${System.currentTimeMillis()}")
    }

    fun stop() {
        tts?.stop()
    }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
