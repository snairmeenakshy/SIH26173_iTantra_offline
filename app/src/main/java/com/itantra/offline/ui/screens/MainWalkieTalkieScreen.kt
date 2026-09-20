package com.itantra.offline.ui.screens

import android.net.wifi.p2p.WifiP2pDevice
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itantra.offline.model.Language
import com.itantra.offline.model.PriorityLevel
import com.itantra.offline.model.SpeechPacket
import com.itantra.offline.network.P2PTransportManager
import kotlinx.coroutines.launch

// ── Color helpers ─────────────────────────────────────────────────────────────

private fun connectionStateColor(state: P2PTransportManager.ConnectionState): Color = when (state) {
    P2PTransportManager.ConnectionState.IDLE         -> Color(0xFF94A3B8)
    P2PTransportManager.ConnectionState.DISCOVERING  -> Color(0xFFF59E0B)
    P2PTransportManager.ConnectionState.PEER_FOUND   -> Color(0xFF3B82F6)
    P2PTransportManager.ConnectionState.CONNECTING   -> Color(0xFFF59E0B)
    P2PTransportManager.ConnectionState.CONNECTED    -> Color(0xFF10B981)
    P2PTransportManager.ConnectionState.READY        -> Color(0xFF059669)
    P2PTransportManager.ConnectionState.DISCONNECTED -> Color(0xFFEF4444)
}

private fun connectionStateLabel(state: P2PTransportManager.ConnectionState): String = when (state) {
    P2PTransportManager.ConnectionState.IDLE         -> "Idle"
    P2PTransportManager.ConnectionState.DISCOVERING  -> "Discovering…"
    P2PTransportManager.ConnectionState.PEER_FOUND   -> "Peer Found"
    P2PTransportManager.ConnectionState.CONNECTING   -> "Connecting…"
    P2PTransportManager.ConnectionState.CONNECTED    -> "Connected"
    P2PTransportManager.ConnectionState.READY        -> "READY ✓"
    P2PTransportManager.ConnectionState.DISCONNECTED -> "Disconnected"
}

// ── Connection Panel ──────────────────────────────────────────────────────────

@Composable
private fun ConnectionPanel(
    connectionState: P2PTransportManager.ConnectionState,
    peers: List<WifiP2pDevice>,
    connectedPeerName: String?,
    transportType: P2PTransportManager.TransportType,
    p2pError: String?,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onConnectToPeer: (WifiP2pDevice) -> Unit,
    onDisconnect: () -> Unit,
    onReconnect: () -> Unit,
    onTestConnection: () -> Unit,
    onErrorDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(true) }
    val isDiscovering = connectionState == P2PTransportManager.ConnectionState.DISCOVERING
    val isReady = connectionState == P2PTransportManager.ConnectionState.READY
    val isConnected = connectionState == P2PTransportManager.ConnectionState.CONNECTED ||
                      connectionState == P2PTransportManager.ConnectionState.READY

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        elevation = CardDefaults.cardElevation(4.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {

            // ── Header row ────────────────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // State indicator dot
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(connectionStateColor(connectionState), CircleShape)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Connection: ${connectionStateLabel(connectionState)}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                if (isReady && connectedPeerName != null) {
                    Text(
                        text = "📶 ${transportLabel(transportType)}",
                        color = Color(0xFF34D399),
                        fontSize = 12.sp
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = "Toggle",
                    tint = Color(0xFF94A3B8)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column {
                    Spacer(modifier = Modifier.height(10.dp))

                    // Connected peer name
                    if (connectedPeerName != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.PhoneAndroid,
                                contentDescription = null,
                                tint = Color(0xFF34D399),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Peer: $connectedPeerName",
                                color = Color(0xFF34D399),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    // Error banner
                    if (p2pError != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF7F1D1D), RoundedCornerShape(8.dp))
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = p2pError,
                                color = Color(0xFFFCA5A5),
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = onErrorDismiss,
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss",
                                    tint = Color(0xFFFCA5A5), modifier = Modifier.size(16.dp))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    // Action buttons row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Discover / Stop
                        OutlinedButton(
                            onClick = { if (isDiscovering) onStopDiscovery() else onStartDiscovery() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (isDiscovering) Color(0xFFFBBF24) else Color(0xFF60A5FA)
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isDiscovering) Color(0xFFFBBF24) else Color(0xFF60A5FA)
                            )
                        ) {
                            Icon(
                                if (isDiscovering) Icons.Default.Stop else Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isDiscovering) "Stop" else "Discover", fontSize = 12.sp)
                        }

                        // Disconnect / Reconnect
                        if (isConnected) {
                            OutlinedButton(
                                onClick = onDisconnect,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171)),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF87171))
                            ) {
                                Icon(Icons.Default.LinkOff, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Disconnect", fontSize = 12.sp)
                            }
                        } else if (connectionState == P2PTransportManager.ConnectionState.DISCONNECTED) {
                            OutlinedButton(
                                onClick = onReconnect,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF34D399)),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF34D399))
                            ) {
                                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Reconnect", fontSize = 12.sp)
                            }
                        }
                    }

                    // Test connection button — only when READY
                    if (isReady) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = onTestConnection,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D4ED8))
                        ) {
                            Icon(Icons.Default.NetworkCheck, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Connection", fontSize = 13.sp)
                        }
                    }

                    // Nearby peers list
                    if (peers.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            "Nearby iTantra Devices (${peers.size})",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        peers.forEach { device ->
                            PeerRow(
                                device = device,
                                onConnect = { onConnectToPeer(device) }
                            )
                        }
                    } else if (isDiscovering) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Searching for nearby devices…",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PeerRow(device: WifiP2pDevice, onConnect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(Color(0xFF1E293B), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.PhoneAndroid,
            contentDescription = null,
            tint = Color(0xFF60A5FA),
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.deviceName.ifBlank { "Unknown Device" },
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = device.deviceAddress,
                color = Color(0xFF64748B),
                fontSize = 10.sp
            )
        }
        OutlinedButton(
            onClick = onConnect,
            modifier = Modifier.height(32.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF34D399)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF34D399))
        ) {
            Text("Connect", fontSize = 11.sp)
        }
    }
}

private fun transportLabel(t: P2PTransportManager.TransportType) = when (t) {
    P2PTransportManager.TransportType.WIFI_DIRECT  -> "Wi-Fi Direct"
    P2PTransportManager.TransportType.BLUETOOTH_SPP -> "Bluetooth"
}

// ── Main screen ───────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainWalkieTalkieScreen(
    currentLanguage: Language,
    onLanguageChange: (Language) -> Unit,
    targetLanguage: Language = Language.ENGLISH,
    onTargetLanguageChange: (Language) -> Unit = {},
    onSendSpeech: (String, PriorityLevel) -> Unit,
    receivedPacket: SpeechPacket?,
    onPlayTts: (String, Language) -> Unit,
    onStartRecording: (Language) -> Unit = {},
    onStopRecording: (Boolean) -> Unit = {},
    recognizedText: String = "",
    onRecognizedTextChanged: (String) -> Unit = {},
    sttStatus: String = "Tap and hold to speak",
    senderDeviceName: String = android.os.Build.MODEL,
    onSaveDeviceName: (String) -> Unit = {},
    // P2P parameters
    connectionState: P2PTransportManager.ConnectionState = P2PTransportManager.ConnectionState.IDLE,
    peers: List<WifiP2pDevice> = emptyList(),
    connectedPeerName: String? = null,
    transportType: P2PTransportManager.TransportType = P2PTransportManager.TransportType.WIFI_DIRECT,
    p2pError: String? = null,
    onStartDiscovery: () -> Unit = {},
    onStopDiscovery: () -> Unit = {},
    onConnectToPeer: (WifiP2pDevice) -> Unit = {},
    onDisconnect: () -> Unit = {},
    onReconnect: () -> Unit = {},
    onTestConnection: () -> Unit = {},
    onErrorDismiss: () -> Unit = {}
) {
    var isSenderView by remember { mutableStateOf(true) }
    var selectedDialect by remember { mutableStateOf(currentLanguage.dialects.first()) }
    var showLanguageDropdown by remember { mutableStateOf(false) }
    var showTargetLanguageDropdown by remember { mutableStateOf(false) }
    var showDialectDropdown by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var isEmergencyMode by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "iTantra",
                            fontWeight = FontWeight.Bold,
                            fontSize = 24.sp,
                            color = Color(0xFF0F172A)
                        )
                        Text(
                            text = "Talk. Translate. Together.",
                            fontSize = 12.sp,
                            color = Color(0xFF64748B)
                        )
                    }
                },
                actions = {
                    FilterChip(
                        selected = isSenderView,
                        onClick = { isSenderView = !isSenderView },
                        label = { Text(if (isSenderView) "Sender View" else "Receiver View") }
                    )
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color(0xFF475569))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFFF8FAFC))
            )
        },
        containerColor = Color(0xFFF8FAFC)
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            if (showSettingsDialog) {
                var newDeviceName by remember { mutableStateOf(senderDeviceName) }
                AlertDialog(
                    onDismissRequest = { showSettingsDialog = false },
                    title = { Text("Settings") },
                    text = {
                        Column {
                            Text("Sender Device Name", fontSize = 14.sp, color = Color.Gray)
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = newDeviceName,
                                onValueChange = { newDeviceName = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { 
                            onSaveDeviceName(newDeviceName)
                            showSettingsDialog = false 
                        }) {
                            Text("Save")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSettingsDialog = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            // ── Connection Panel (always visible at top) ───────────────────
            ConnectionPanel(
                connectionState = connectionState,
                peers = peers,
                connectedPeerName = connectedPeerName,
                transportType = transportType,
                p2pError = p2pError,
                onStartDiscovery = onStartDiscovery,
                onStopDiscovery = onStopDiscovery,
                onConnectToPeer = onConnectToPeer,
                onDisconnect = onDisconnect,
                onReconnect = onReconnect,
                onTestConnection = onTestConnection,
                onErrorDismiss = onErrorDismiss
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (isSenderView) {
                // ── SENDER VIEW ───────────────────────────────────────────

                Text("Speak in", fontSize = 14.sp, color = Color(0xFF64748B))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clickable { showLanguageDropdown = true }
                        .padding(vertical = 4.dp, horizontal = 12.dp)
                ) {
                    Text(
                        text = currentLanguage.displayName,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0F172A)
                    )
                    Text(text = " ▾", fontSize = 18.sp, color = Color(0xFF0F172A))
                }

                DropdownMenu(
                    expanded = showLanguageDropdown,
                    onDismissRequest = { showLanguageDropdown = false }
                ) {
                    Language.entries.forEach { lang ->
                        DropdownMenuItem(
                            text = { Text("${lang.displayName} (${lang.nativeName})") },
                            onClick = {
                                onLanguageChange(lang)
                                selectedDialect = lang.dialects.first()
                                showLanguageDropdown = false
                            }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = { showDialectDropdown = true },
                        label = { Text("Dialect: $selectedDialect") }
                    )
                    AssistChip(
                        onClick = { showTargetLanguageDropdown = true },
                        label = { Text("Target: ${targetLanguage.displayName}") }
                    )
                }

                DropdownMenu(
                    expanded = showDialectDropdown,
                    onDismissRequest = { showDialectDropdown = false }
                ) {
                    currentLanguage.dialects.forEach { dialect ->
                        DropdownMenuItem(
                            text = { Text(dialect) },
                            onClick = {
                                selectedDialect = dialect
                                showDialectDropdown = false
                            }
                        )
                    }
                }

                DropdownMenu(
                    expanded = showTargetLanguageDropdown,
                    onDismissRequest = { showTargetLanguageDropdown = false }
                ) {
                    Language.entries.forEach { lang ->
                        DropdownMenuItem(
                            text = { Text("${lang.displayName} (${lang.nativeName})") },
                            onClick = {
                                onTargetLanguageChange(lang)
                                showTargetLanguageDropdown = false
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // ── PTT Button ────────────────────────────────────────────
                Box(
                    modifier = Modifier
                        .size(170.dp)
                        .background(
                            color = if (isRecording) Color(0xFF90CAF9) else Color(0xFFE3F2FD),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .background(
                                color = if (isEmergencyMode) Color(0xFFD32F2F) else Color(0xFF1976D2),
                                shape = CircleShape
                            )
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        try {
                                            isRecording = true
                                            onStartRecording(currentLanguage)
                                            val released = tryAwaitRelease()
                                            isRecording = false
                                            if (released) onStopRecording(isEmergencyMode)
                                        } catch (e: Exception) {
                                            isRecording = false
                                            onStopRecording(isEmergencyMode)
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Hold to speak",
                            tint = Color.White,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Editable Send Bar for Transcribed Text
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFFEBF5FF)
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = recognizedText,
                            onValueChange = onRecognizedTextChanged,
                            placeholder = { Text("Speak or type to translate...") },
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent
                            ),
                            maxLines = 3
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                if (recognizedText.isNotBlank()) {
                                    val priority = if (isEmergencyMode) PriorityLevel.EMERGENCY_SOS else PriorityLevel.NORMAL
                                    onSendSpeech(recognizedText, priority)
                                    onRecognizedTextChanged("") // Clear after sending
                                }
                            },
                            modifier = Modifier
                                .background(Color(0xFF1E88E5), CircleShape)
                                .size(44.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = sttStatus,
                    fontSize = 14.sp,
                    color = if (sttStatus.contains("failed", ignoreCase = true) ||
                                sttStatus.contains("Error", ignoreCase = true))
                             Color(0xFFD32F2F) else Color(0xFF64748B)
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Emergency toggle
                Button(
                    onClick = { isEmergencyMode = !isEmergencyMode },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isEmergencyMode) Color(0xFFD32F2F) else Color(0xFFFFF1F2)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = "SOS",
                        tint = if (isEmergencyMode) Color.White else Color(0xFFE11D48)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isEmergencyMode) "EMERGENCY SOS ACTIVE (Max Vol Override)"
                               else "Activate Emergency Push-to-Talk (ePTT)",
                        color = if (isEmergencyMode) Color.White else Color(0xFFE11D48),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }

            } else {
                // ── RECEIVER VIEW ─────────────────────────────────────────

                Spacer(modifier = Modifier.height(8.dp))

                val displayOriginalLang = Language.fromIso(
                    receivedPacket?.originalLanguageIso ?: currentLanguage.isoCode)
                val displayTargetLang = Language.fromIso(
                    receivedPacket?.targetLanguageIso ?: targetLanguage.isoCode)

                if (receivedPacket == null) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Waiting for incoming messages...",
                            fontSize = 16.sp,
                            color = Color(0xFF94A3B8)
                        )
                    }
                } else {
                    val displayOriginalText = receivedPacket.originalText
                    val displayTranslatedText = receivedPacket.translatedText.ifEmpty {
                        Language.translate(displayOriginalText, currentLanguage, targetLanguage)
                    }

                // Emergency badge
                if (receivedPacket?.isEmergency == true) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFD32F2F)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, null, tint = Color.White,
                                modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("⚠ EMERGENCY SOS", color = Color.White,
                                fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Received (${displayOriginalLang.displayName})",
                                fontSize = 13.sp, color = Color(0xFF64748B)
                            )
                            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFC8E6C9)) {
                                Text(
                                    text = displayTargetLang.displayName,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF2E7D32),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = displayOriginalText,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Translated (${displayTargetLang.displayName})",
                            fontSize = 13.sp, color = Color(0xFF64748B)
                        )
                        Text(
                            text = displayTranslatedText,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A)
                        )
                    }
                }

                    Spacer(modifier = Modifier.weight(1f))

                    // Play button
                    Box(
                        modifier = Modifier
                            .size(150.dp)
                            .background(color = Color(0xFFC8E6C9), shape = CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        IconButton(
                            onClick = { onPlayTts(displayTranslatedText, displayTargetLang) },
                            modifier = Modifier
                                .size(100.dp)
                                .background(Color(0xFF2E7D32), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Tap to hear",
                                tint = Color.White,
                                modifier = Modifier.size(46.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Tap to hear", fontSize = 14.sp, color = Color(0xFF64748B))

                    Spacer(modifier = Modifier.weight(1f))
                }

                // Diagnostics card (receiver sender info)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(2.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Last Received Packet", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(4.dp))
                        if (receivedPacket != null) {
                            Text("From: ${receivedPacket.senderDeviceName}", fontSize = 12.sp,
                                color = Color(0xFF475569))
                            Text("Priority: ${receivedPacket.priority.name}", fontSize = 12.sp,
                                color = Color(0xFF475569))
                            Text("ID: ${receivedPacket.packetId.take(8)}…", fontSize = 11.sp,
                                color = Color(0xFF94A3B8))
                        } else {
                            Text("No packet received yet.", fontSize = 12.sp,
                                color = Color(0xFF94A3B8))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
