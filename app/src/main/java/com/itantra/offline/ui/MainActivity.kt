package com.itantra.offline.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pDevice
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.content.Context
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

private const val TAG = "MainActivity"

class MainActivity : ComponentActivity() {

    private lateinit var vadDetector: VadDetector
    private lateinit var sttEngine: DialectAwareSttEngine
    private lateinit var localSttEngine: LocalSttEngine
    private lateinit var speechReconstructor: SpeechReconstructionEngine
    private lateinit var ttsEngine: OfflineTtsEngine
    private lateinit var emergencyAlertController: EmergencyAlertController
    private lateinit var p2pTransportManager: P2PTransportManager

    // ── Runtime permission launcher ───────────────────────────────────────────

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val audioGranted = granted[Manifest.permission.RECORD_AUDIO] == true
        if (audioGranted) vadDetector.startListening(lifecycleScope)

        val locationGranted = granted[Manifest.permission.ACCESS_FINE_LOCATION] == true
                || granted.getOrDefault(
                    if (Build.VERSION.SDK_INT >= 33) "android.permission.NEARBY_WIFI_DEVICES" else Manifest.permission.ACCESS_FINE_LOCATION,
                    false)
        if (!locationGranted) {
            Log.w(TAG, "Location/Nearby permission denied — Wi-Fi Direct discovery will not work")
        }
    }

    // ── onCreate ──────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        vadDetector = VadDetector()
        sttEngine = DialectAwareSttEngine()
        localSttEngine = LocalSttEngine(this)
        speechReconstructor = SpeechReconstructionEngine()
        ttsEngine = OfflineTtsEngine(this)
        emergencyAlertController = EmergencyAlertController(this)
        p2pTransportManager = P2PTransportManager(this)
        p2pTransportManager.initialize()

        requestAllPermissions()

        val prefs = getSharedPreferences("iTantraPrefs", Context.MODE_PRIVATE)

        setContent {
            ITantraTheme {
                // ── Compose state ──────────────────────────────────────────
                var currentLanguage by remember { mutableStateOf(Language.ENGLISH) }
                var targetLanguage by remember { mutableStateOf(Language.ENGLISH) }
                var receivedPacket by remember { mutableStateOf<SpeechPacket?>(null) }
                var recognizedText by remember { mutableStateOf("") }
                var sttStatus by remember { mutableStateOf("Tap and hold to speak") }
                var pendingPriority by remember { mutableStateOf(PriorityLevel.NORMAL) }
                var senderDeviceName by remember { 
                    mutableStateOf(prefs.getString("sender_device_name", android.os.Build.MODEL) ?: android.os.Build.MODEL) 
                }

                // P2P observables
                val connectionState by p2pTransportManager.connectionStateFlow.collectAsState()
                val peers by p2pTransportManager.peersFlow.collectAsState()
                val connectedPeerName by p2pTransportManager.connectedPeerNameFlow.collectAsState()
                val transportType by p2pTransportManager.transportTypeFlow.collectAsState()
                var p2pError by remember { mutableStateOf<String?>(null) }

                // ── Effects ────────────────────────────────────────────────

                // Incoming packet → TTS
                LaunchedEffect(Unit) {
                    p2pTransportManager.incomingPacketFlow.collect { packet ->
                        // Translate on receiver side using the receiver's configured targetLanguage
                        val translated = Language.translate(
                            text = packet.originalText,
                            from = Language.fromIso(packet.originalLanguageIso),
                            to = targetLanguage
                        )
                        val displayPacket = packet.copy(
                            translatedText = translated,
                            targetLanguageIso = targetLanguage.isoCode
                        )
                        receivedPacket = displayPacket

                        if (packet.priority == PriorityLevel.EMERGENCY_SOS || packet.isEmergency) {
                            emergencyAlertController.triggerMaxVolumeAlert(
                                translated.ifEmpty { packet.originalText },
                                ttsEngine,
                                targetLanguage
                            )
                        } else {
                            ttsEngine.speak(
                                translated.ifEmpty { packet.originalText },
                                targetLanguage
                            )
                        }
                    }
                }

                // P2P errors → show in UI
                LaunchedEffect(Unit) {
                    p2pTransportManager.errorFlow.collect { err ->
                        Log.e(TAG, "P2P error: $err")
                        p2pError = err
                    }
                }

                // STT callbacks
                LaunchedEffect(Unit) {
                    localSttEngine.onResult = { finalText ->
                        recognizedText = finalText
                        // Auto-send is disabled. The text is populated in the text field 
                        // and the user must tap the Send button to transmit.
                    }
                    localSttEngine.onPartialResult = { partial -> recognizedText = partial }
                    localSttEngine.onStatusChange = { status -> sttStatus = status }
                    localSttEngine.onError = { errorMsg ->
                        sttStatus = errorMsg
                        Log.e(TAG, "STT Error: $errorMsg")
                    }
                }

                // ── Screen ─────────────────────────────────────────────────
                MainWalkieTalkieScreen(
                    currentLanguage = currentLanguage,
                    onLanguageChange = { currentLanguage = it },
                    targetLanguage = targetLanguage,
                    onTargetLanguageChange = { targetLanguage = it },
                    onSendSpeech = { textToSend, priority ->
                        lifecycleScope.launch {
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
                                senderDeviceId = senderDeviceName.replace(" ", "_"),
                                senderDeviceName = senderDeviceName,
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
                    receivedPacket = receivedPacket,
                    onPlayTts = { text, lang -> ttsEngine.speak(text, lang) },
                    onStartRecording = { lang ->
                        recognizedText = ""
                        localSttEngine.startListening(lang)
                    },
                    onStopRecording = { isEmergency ->
                        pendingPriority = if (isEmergency) PriorityLevel.EMERGENCY_SOS else PriorityLevel.NORMAL
                        localSttEngine.stopListening()
                    },
                    recognizedText = recognizedText,
                    onRecognizedTextChanged = { recognizedText = it },
                    sttStatus = sttStatus,
                    senderDeviceName = senderDeviceName,
                    onSaveDeviceName = { newName -> 
                        senderDeviceName = newName
                        prefs.edit().putString("sender_device_name", newName).apply()
                    },
                    // P2P connection UI parameters
                    connectionState = connectionState,
                    peers = peers,
                    connectedPeerName = connectedPeerName,
                    transportType = transportType,
                    p2pError = p2pError,
                    onStartDiscovery = { p2pTransportManager.startDiscovery() },
                    onStopDiscovery = { p2pTransportManager.stopDiscovery() },
                    onConnectToPeer = { device -> p2pTransportManager.connectToPeer(device) },
                    onDisconnect = { p2pTransportManager.disconnect() },
                    onReconnect = { p2pTransportManager.reconnect() },
                    onTestConnection = {
                        p2pTransportManager.sendTestMessage(
                            senderDeviceId = senderDeviceName.replace(" ", "_"),
                            senderDeviceName = senderDeviceName
                        )
                    },
                    onErrorDismiss = { p2pError = null }
                )
            }
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        p2pTransportManager.registerReceiver()
    }

    override fun onPause() {
        super.onPause()
        p2pTransportManager.unregisterReceiver()
    }

    override fun onDestroy() {
        super.onDestroy()
        vadDetector.stopListening()
        localSttEngine.destroy()
        ttsEngine.release()
        p2pTransportManager.destroy()
    }

    // ── Permissions ───────────────────────────────────────────────────────────

    private fun requestAllPermissions() {
        val required = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.MODIFY_AUDIO_SETTINGS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // API 33+: NEARBY_WIFI_DEVICES replaces fine location for Wi-Fi Direct
                add("android.permission.NEARBY_WIFI_DEVICES")
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            // Bluetooth runtime perms (API 31+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
        }

        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            vadDetector.startListening(lifecycleScope)
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }
}
