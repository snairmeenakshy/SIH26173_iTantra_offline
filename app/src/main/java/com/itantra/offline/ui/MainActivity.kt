package com.itantra.offline.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.itantra.offline.audio.VadDetector
import com.itantra.offline.model.Language
import com.itantra.offline.model.PriorityLevel
import com.itantra.offline.model.SpeechPacket
import com.itantra.offline.network.P2PTransportManager
import com.itantra.offline.stt.DialectAwareSttEngine
import com.itantra.offline.stt.LocalSttEngine
import com.itantra.offline.stt.SpeechReconstructionEngine
import com.itantra.offline.tts.EmergencyAlertController
import com.itantra.offline.tts.OfflineTtsEngine
import com.itantra.offline.ui.screens.MainWalkieTalkieScreen
import com.itantra.offline.ui.theme.ITantraTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var vadDetector: VadDetector
    private lateinit var sttEngine: DialectAwareSttEngine
    private lateinit var localSttEngine: LocalSttEngine
    private lateinit var speechReconstructor: SpeechReconstructionEngine
    private lateinit var ttsEngine: OfflineTtsEngine
    private lateinit var emergencyAlertController: EmergencyAlertController
    private lateinit var p2pTransportManager: P2PTransportManager

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val recordAudioGranted = permissions[Manifest.permission.RECORD_AUDIO] ?: false
        if (recordAudioGranted) {
            vadDetector.startListening(lifecycleScope)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize offline core engines
        vadDetector = VadDetector()
        sttEngine = DialectAwareSttEngine()
        localSttEngine = LocalSttEngine(this)
        speechReconstructor = SpeechReconstructionEngine()
        ttsEngine = OfflineTtsEngine(this)
        emergencyAlertController = EmergencyAlertController(this)
        p2pTransportManager = P2PTransportManager()

        checkPermissionsAndStart()

        setContent {
            ITantraTheme {
                var currentLanguage by remember { mutableStateOf(Language.ENGLISH) }
                var targetLanguage by remember { mutableStateOf(Language.ENGLISH) }
                var receivedPacket by remember { mutableStateOf<SpeechPacket?>(null) }

                LaunchedEffect(Unit) {
                    p2pTransportManager.incomingPacketFlow.collect { packet ->
                        receivedPacket = packet
                        if (packet.priority == PriorityLevel.EMERGENCY_SOS) {
                            emergencyAlertController.triggerMaxVolumeAlert(
                                packet.translatedText.ifEmpty { packet.originalText },
                                ttsEngine,
                                Language.fromIso(packet.targetLanguageIso)
                            )
                        } else {
                            ttsEngine.speak(
                                packet.translatedText.ifEmpty { packet.originalText },
                                Language.fromIso(packet.targetLanguageIso)
                            )
                        }
                    }
                }

                var pendingPriority by remember { mutableStateOf(PriorityLevel.NORMAL) }

                LaunchedEffect(Unit) {
                    localSttEngine.onResult = { recognizedText ->
                        lifecycleScope.launch {
                            val recResult = speechReconstructor.reconstructDegradedSpeech(
                                rawFragment = recognizedText,
                                targetLanguage = targetLanguage
                            )

                            val translatedText = Language.translate(
                                text = recResult.reconstructedText,
                                from = currentLanguage,
                                to = targetLanguage
                            )

                            val packet = SpeechPacket(
                                senderDeviceId = "Pixel8_ID",
                                senderDeviceName = "Sender's Phone (Google Pixel 8)",
                                targetLanguageIso = targetLanguage.isoCode,
                                originalLanguageIso = currentLanguage.isoCode,
                                originalText = recognizedText,
                                translatedText = translatedText,
                                priority = if (recResult.isEmergencyAlert) PriorityLevel.EMERGENCY_SOS else pendingPriority,
                                isEmergency = recResult.isEmergencyAlert,
                                isSpeechDegraded = recResult.originalFragment != recResult.reconstructedText,
                                reconstructionConfidence = recResult.confidenceScore
                            )
                            p2pTransportManager.sendSpeechPacket(packet)
                        }
                    }
                    localSttEngine.onError = { errorMsg ->
                        println("STT Error: $errorMsg")
                    }
                }

                MainWalkieTalkieScreen(
                    currentLanguage = currentLanguage,
                    onLanguageChange = { newLang -> currentLanguage = newLang },
                    targetLanguage = targetLanguage,
                    onTargetLanguageChange = { newTarget -> targetLanguage = newTarget },
                    onSendSpeech = { textToSend, priority ->
                        lifecycleScope.launch {
                            // Run speech reconstruction check if degraded/emergency
                            val recResult = speechReconstructor.reconstructDegradedSpeech(
                                rawFragment = textToSend,
                                targetLanguage = targetLanguage
                            )

                            val translatedText = Language.translate(
                                text = recResult.reconstructedText,
                                from = currentLanguage,
                                to = targetLanguage
                            )

                            val packet = SpeechPacket(
                                senderDeviceId = "Pixel8_ID",
                                senderDeviceName = "Sender's Phone (Google Pixel 8)",
                                targetLanguageIso = targetLanguage.isoCode,
                                originalLanguageIso = currentLanguage.isoCode,
                                originalText = textToSend,
                                translatedText = translatedText,
                                priority = if (recResult.isEmergencyAlert) PriorityLevel.EMERGENCY_SOS else priority,
                                isEmergency = recResult.isEmergencyAlert,
                                isSpeechDegraded = recResult.originalFragment != recResult.reconstructedText,
                                reconstructionConfidence = recResult.confidenceScore
                            )
                            p2pTransportManager.sendSpeechPacket(packet)
                        }
                    },
                        }
                    },
                    receivedPacket = receivedPacket,
                    onPlayTts = { text, lang ->
                        ttsEngine.speak(text, lang)
                    },
                    onStartRecording = { lang ->
                        localSttEngine.startListening(lang)
                    },
                    onStopRecording = { isEmergency ->
                        pendingPriority = if (isEmergency) PriorityLevel.EMERGENCY_SOS else PriorityLevel.NORMAL
                        localSttEngine.stopListening()
                    }
                )
            }
        }
    }

    private fun checkPermissionsAndStart() {
        val permissionsToRequest = arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.MODIFY_AUDIO_SETTINGS
        )

        val missingPermissions = permissionsToRequest.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missingPermissions.isEmpty()) {
            vadDetector.startListening(lifecycleScope)
        } else {
            permissionLauncher.launch(missingPermissions.toTypedArray())
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        vadDetector.stopListening()
        localSttEngine.destroy()
        ttsEngine.release()
    }
}
