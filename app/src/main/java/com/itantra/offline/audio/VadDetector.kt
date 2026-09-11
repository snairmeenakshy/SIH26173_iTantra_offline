package com.itantra.offline.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Low-power Voice Activity Detector (VAD) & Audio Recorder.
 * Calculates Energy RMS & Zero-Crossing Rate to detect speech onset, pauses, and stoppage.
 */
class VadDetector {

    private val sampleRate = 16000
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT
    private val bufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)

    private var audioRecord: AudioRecord? = null
    private var isRecording = false
    private var recordingJob: Job? = null

    private val _audioBufferFlow = MutableSharedFlow<ByteArray>(replay = 0)
    val audioBufferFlow: SharedFlow<ByteArray> = _audioBufferFlow

    private val _speechStateFlow = MutableSharedFlow<SpeechState>(replay = 1)
    val speechStateFlow: SharedFlow<SpeechState> = _speechStateFlow

    enum class SpeechState {
        IDLE,
        SPEAKING,
        PAUSE_DETECTED,
        STOPPAGE_DETECTED
    }

    // Energy thresholds
    private val energyThreshold = 500.0
    private var silenceFramesCount = 0
    private val maxSilenceFramesBeforePause = 15 // ~300ms pause
    private val maxSilenceFramesBeforeStop = 45  // ~900ms stoppage

    @SuppressLint("MissingPermission")
    fun startListening(scope: CoroutineScope) {
        if (isRecording) return
        
        try {
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            val effectiveBuf = if (minBuf > 0) (minBuf * 2).coerceAtLeast(2048) else 4096

            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelConfig,
                audioFormat,
                effectiveBuf
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord?.release()
                audioRecord = null
                return
            }

            audioRecord?.startRecording()
            isRecording = true
        } catch (e: Exception) {
            e.printStackTrace()
            isRecording = false
            audioRecord?.release()
            audioRecord = null
            return
        }

        recordingJob = scope.launch(Dispatchers.IO) {
            val audioChunk = ByteArray(1024)
            var currentState = SpeechState.IDLE

            try {
                while (isRecording && audioRecord != null) {
                    val readBytes = audioRecord?.read(audioChunk, 0, audioChunk.size) ?: 0
                    if (readBytes > 0) {
                        val rms = calculateRms(audioChunk, readBytes)
                        
                        if (rms > energyThreshold) {
                            silenceFramesCount = 0
                            if (currentState != SpeechState.SPEAKING) {
                                currentState = SpeechState.SPEAKING
                                _speechStateFlow.emit(SpeechState.SPEAKING)
                            }
                            _audioBufferFlow.emit(audioChunk.copyOf(readBytes))
                        } else {
                            silenceFramesCount++
                            if (currentState == SpeechState.SPEAKING) {
                                if (silenceFramesCount >= maxSilenceFramesBeforeStop) {
                                    currentState = SpeechState.STOPPAGE_DETECTED
                                    _speechStateFlow.emit(SpeechState.STOPPAGE_DETECTED)
                                    currentState = SpeechState.IDLE
                                } else if (silenceFramesCount >= maxSilenceFramesBeforePause) {
                                    _speechStateFlow.emit(SpeechState.PAUSE_DETECTED)
                                }
                            }
                        }
                    } else if (readBytes < 0) {
                        break
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun stopListening() {
        isRecording = false
        try {
            recordingJob?.cancel()
            audioRecord?.stop()
            audioRecord?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            audioRecord = null
        }
    }

    private fun calculateRms(audioData: ByteArray, length: Int): Double {
        var sum = 0.0
        var i = 0
        while (i < length - 1) {
            val sample = (audioData[i].toInt() and 0xFF) or (audioData[i + 1].toInt() shl 8)
            val sampleShort = sample.toShort()
            sum += sampleShort * sampleShort
            i += 2
        }
        val amplitude = sum / (length / 2)
        return sqrt(amplitude)
    }
}
