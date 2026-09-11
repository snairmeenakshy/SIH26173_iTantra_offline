package com.itantra.offline.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/**
 * Non-Interruptible High-Volume Emergency Alert Audio Controller.
 * Maxes out system volume, overrides DND/Silent profiles, and plays alert voice broadcasts.
 */
class EmergencyAlertController(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun triggerMaxVolumeAlert(alertText: String, ttsEngine: OfflineTtsEngine, language: com.itantra.offline.model.Language) {
        // 1. Maximize Alarm & Media volume streams
        val maxAlarmVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val maxMusicVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxAlarmVol, 0)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxMusicVol, 0)

        // 2. Request Exclusive Non-Interruptible Audio Focus
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()

            val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(audioAttributes)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .build()

            audioManager.requestAudioFocus(focusRequest)
        }

        // 3. Play SOS Broadcast
        ttsEngine.speak("ALERT: $alertText", language, android.speech.tts.TextToSpeech.QUEUE_FLUSH)
    }
}
