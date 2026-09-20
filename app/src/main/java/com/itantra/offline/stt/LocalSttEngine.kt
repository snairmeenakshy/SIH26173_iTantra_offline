package com.itantra.offline.stt

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.itantra.offline.model.Language
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Recognizer

/**
 * Fully offline Speech-To-Text engine using Vosk.
 * All AudioRecord/Recognizer access is confined to the IO thread.
 * Callbacks are always dispatched to the main thread.
 */
class LocalSttEngine(private val context: Context) {

    var onResult: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onPartialResult: ((String) -> Unit)? = null
    var onStatusChange: ((String) -> Unit)? = null

    private val sampleRate = 16000
    private val scope = CoroutineScope(Dispatchers.IO)

    // Guarded: only accessed from IO thread (inside scope.launch blocks)
    private var recognizer: Recognizer? = null
    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null

    @Volatile private var isListening = false

    fun startListening(language: Language) {
        // Cancel any active session first (fire-and-forget; new job waits for it)
        val prevJob = recordingJob
        scope.launch {
            prevJob?.cancelAndJoin()

            withContext(Dispatchers.Main) { onStatusChange?.invoke("Preparing model…") }

            val supportedLanguage = when (language) {
                Language.HINDI, Language.MALAYALAM -> language
                else -> Language.ENGLISH
            }

            val model = VoskModelManager.getModel(
                context = context,
                language = supportedLanguage,
                onProgress = { downloaded, total ->
                    if (total > 0) {
                        val pct = (downloaded * 100 / total).toInt()
                        scope.launch(Dispatchers.Main) {
                            onStatusChange?.invoke("Downloading model… $pct%")
                        }
                    }
                }
            )

            if (model == null) {
                withContext(Dispatchers.Main) {
                    onError?.invoke("Model unavailable. Check internet for first-time download.")
                    onStatusChange?.invoke("Model download failed")
                }
                return@launch
            }

            try {
                recognizer = Recognizer(model, sampleRate.toFloat())
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError?.invoke("Recognizer init failed: ${e.message}")
                    onStatusChange?.invoke("Error")
                }
                return@launch
            }

            startAudioCapture()
        }.also { recordingJob = it }
    }

    @SuppressLint("MissingPermission")
    private suspend fun startAudioCapture() {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBuf * 2, 4096)

        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            withContext(Dispatchers.Main) {
                onError?.invoke("Microphone unavailable")
            }
            return
        }

        audioRecord = record
        isListening = true
        record.startRecording()

        withContext(Dispatchers.Main) { onStatusChange?.invoke("Listening…") }

        val chunk = ShortArray(bufferSize / 2)
        try {
            while (isListening) {
                val read = record.read(chunk, 0, chunk.size)
                if (read > 0) {
                    val rec = recognizer ?: break
                    if (rec.acceptWaveForm(chunk, read)) {
                        val text = parseResult(rec.result)
                        if (text.isNotBlank()) {
                            withContext(Dispatchers.Main) { onResult?.invoke(text) }
                        }
                    } else {
                        val partial = parsePartial(rec.partialResult)
                        if (partial.isNotBlank()) {
                            withContext(Dispatchers.Main) { onPartialResult?.invoke(partial) }
                        }
                    }
                } else if (read < 0) {
                    break
                }
            }
        } catch (e: Exception) {
            if (isListening) {
                withContext(Dispatchers.Main) { onError?.invoke("Recording error: ${e.message}") }
            }
        } finally {
            // Always clean up AudioRecord on the IO thread where it was used
            try { record.stop() } catch (_: Exception) {}
            try { record.release() } catch (_: Exception) {}
            audioRecord = null
        }
    }

    fun stopListening() {
        isListening = false
        scope.launch {
            // Wait for the recording loop to fully exit before touching the recognizer
            recordingJob?.cancelAndJoin()

            val finalText = try {
                recognizer?.let { parseResult(it.finalResult) } ?: ""
            } catch (_: Exception) { "" }

            try { recognizer?.close() } catch (_: Exception) {}
            recognizer = null

            withContext(Dispatchers.Main) {
                if (finalText.isNotBlank()) onResult?.invoke(finalText)
                onStatusChange?.invoke("Tap and hold to speak")
            }
        }
    }

    fun destroy() {
        isListening = false
        scope.launch {
            recordingJob?.cancelAndJoin()
            try { recognizer?.close() } catch (_: Exception) {}
            recognizer = null
            VoskModelManager.releaseAll()
        }
    }

    private fun parseResult(json: String): String = try {
        JSONObject(json).optString("text", "").trim()
    } catch (_: Exception) { "" }

    private fun parsePartial(json: String): String = try {
        JSONObject(json).optString("partial", "").trim()
    } catch (_: Exception) { "" }
}
