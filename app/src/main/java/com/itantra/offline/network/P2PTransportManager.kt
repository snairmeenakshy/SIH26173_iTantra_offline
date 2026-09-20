package com.itantra.offline.network

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.os.Build
import android.util.Log
import com.itantra.offline.model.Language
import com.itantra.offline.model.SpeechPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "P2PTransportManager"

/**
 * Coordinator for offline P2P communication.
 *
 * State machine:
 *   IDLE → DISCOVERING → PEER_FOUND → CONNECTING → CONNECTED → READY → DISCONNECTED
 *
 * Primary:  Wi-Fi Direct + TCP socket (HELLO/ACK/READY handshake)
 * Fallback: Bluetooth SPP (same JSON protocol over RFCOMM)
 */
class P2PTransportManager(private val context: Context) {

    // ── Public state enums ────────────────────────────────────────────────────

    enum class ConnectionState {
        IDLE, DISCOVERING, PEER_FOUND, CONNECTING, CONNECTED, READY, DISCONNECTED
    }

    enum class TransportType { WIFI_DIRECT, BLUETOOTH_SPP }

    // ── Observables (collected by UI / MainActivity) ──────────────────────────

    private val _connectionState = MutableStateFlow(ConnectionState.IDLE)
    val connectionStateFlow: StateFlow<ConnectionState> = _connectionState

    private val _peers = MutableStateFlow<List<WifiP2pDevice>>(emptyList())
    val peersFlow: StateFlow<List<WifiP2pDevice>> = _peers

    private val _connectedPeerName = MutableStateFlow<String?>(null)
    val connectedPeerNameFlow: StateFlow<String?> = _connectedPeerName

    private val _transportType = MutableStateFlow(TransportType.WIFI_DIRECT)
    val transportTypeFlow: StateFlow<TransportType> = _transportType

    private val _incomingPacketFlow = MutableSharedFlow<SpeechPacket>(replay = 1)
    val incomingPacketFlow: SharedFlow<SpeechPacket> = _incomingPacketFlow

    private val _errorFlow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val errorFlow: SharedFlow<String> = _errorFlow

    // ── Sub-managers ──────────────────────────────────────────────────────────

    val wifiDirect = WifiDirectManager(context)

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }
    private val btManager: BluetoothSppManager by lazy {
        BluetoothSppManager(bluetoothAdapter)
    }

    private val tcp = TcpSocketChannel()

    private val scope = CoroutineScope(Dispatchers.IO)

    // Duplicate-message guard
    private val seenMessageIds = LinkedHashSet<String>(64)

    private var eventListenerJob: Job? = null

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    fun initialize() {
        wifiDirect.initialize()
        startEventListeners()
    }

    /** Call from Activity.onResume() */
    fun registerReceiver() = wifiDirect.register()

    /** Call from Activity.onPause() */
    fun unregisterReceiver() = wifiDirect.unregister()

    private fun startEventListeners() {
        eventListenerJob?.cancel()
        eventListenerJob = scope.launch {
            // Wi-Fi Direct peer list updates
            launch {
                wifiDirect.peers.collect { devices ->
                    _peers.value = devices
                    if (devices.isNotEmpty() &&
                        _connectionState.value == ConnectionState.DISCOVERING) {
                        _connectionState.value = ConnectionState.PEER_FOUND
                    }
                }
            }
            // Wi-Fi Direct group formed → establish TCP
            launch {
                for (info in wifiDirect.groupFormedEvents) {
                    _connectionState.value = ConnectionState.CONNECTING
                    handleGroupFormed(info)
                }
            }
            // Wi-Fi Direct group lost
            launch {
                for (unit in wifiDirect.groupLostEvents) {
                    onDisconnected()
                }
            }
            // Wi-Fi Direct errors
            launch {
                for (err in wifiDirect.errorEvents) {
                    _errorFlow.emit(err)
                }
            }
            // TCP socket incoming messages
            launch {
                for (line in tcp.receivedLines) {
                    handleIncomingLine(line)
                }
            }
            // TCP handshake result
            launch {
                for (ok in tcp.handshakeComplete) {
                    if (ok) {
                        _connectionState.value = ConnectionState.READY
                        Log.d(TAG, "Connection READY (Wi-Fi Direct)")
                    } else {
                        _errorFlow.emit("TCP handshake failed")
                        _connectionState.value = ConnectionState.DISCONNECTED
                    }
                }
            }
            // TCP errors
            launch {
                for (err in tcp.errorEvents) {
                    _errorFlow.emit(err)
                    if (_connectionState.value == ConnectionState.READY ||
                        _connectionState.value == ConnectionState.CONNECTED) {
                        onDisconnected()
                    }
                }
            }
            // Bluetooth connected
            launch {
                for (name in btManager.connectedEvents) {
                    _connectedPeerName.value = name
                    _transportType.value = TransportType.BLUETOOTH_SPP
                    _connectionState.value = ConnectionState.READY
                    Log.d(TAG, "BT connected to $name")
                }
            }
            // Bluetooth received lines
            launch {
                for (line in btManager.receivedLines) {
                    handleIncomingLine(line)
                }
            }
            // Bluetooth errors
            launch {
                for (err in btManager.errorEvents) {
                    _errorFlow.emit(err)
                }
            }
        }
    }

    // ── Discovery ─────────────────────────────────────────────────────────────

    fun startDiscovery() {
        _connectionState.value = ConnectionState.DISCOVERING
        wifiDirect.startDiscovery()
    }

    fun stopDiscovery() {
        wifiDirect.stopDiscovery()
        if (_connectionState.value == ConnectionState.DISCOVERING ||
            _connectionState.value == ConnectionState.PEER_FOUND) {
            _connectionState.value = ConnectionState.IDLE
        }
    }

    // ── Connect / Disconnect ──────────────────────────────────────────────────

    fun connectToPeer(device: WifiP2pDevice) {
        _connectionState.value = ConnectionState.CONNECTING
        wifiDirect.connect(device)
    }

    fun disconnect() {
        tcp.close()
        wifiDirect.disconnect()
        onDisconnected()
    }

    fun reconnect() {
        disconnect()
        scope.launch {
            delay(1000)
            startDiscovery()
        }
    }

    private fun onDisconnected() {
        _connectionState.value = ConnectionState.DISCONNECTED
        _connectedPeerName.value = null
        tcp.close()
    }

    // ── Wi-Fi Direct group formed → TCP ───────────────────────────────────────

    private fun handleGroupFormed(info: WifiP2pInfo) {
        val goAddress = info.groupOwnerAddress?.hostAddress

        // Identify peer name from discovered peer list (may be empty if GO)
        val peerName = _peers.value.firstOrNull()?.deviceName ?: "Peer"
        _connectedPeerName.value = peerName
        _transportType.value = TransportType.WIFI_DIRECT
        _connectionState.value = ConnectionState.CONNECTED

        if (info.isGroupOwner) {
            Log.d(TAG, "I am Group Owner — starting TCP server")
            tcp.startServer()
        } else {
            val host = goAddress ?: run {
                scope.launch { _errorFlow.emit("Group owner address unknown") }
                return
            }
            Log.d(TAG, "I am client — connecting to GO at $host")
            scope.launch {
                // Small delay to let GO's server socket open first
                delay(500)
                tcp.connectToServer(host)
            }
        }
    }

    // ── Incoming packet handling ───────────────────────────────────────────────

    private fun handleIncomingLine(line: String) {
        val packet = MessageProtocol.decode(line) ?: run {
            Log.w(TAG, "Dropped unparseable frame: ${line.take(80)}")
            return
        }
        // Dedup
        if (seenMessageIds.contains(packet.packetId)) {
            Log.d(TAG, "Duplicate dropped: ${packet.packetId}")
            return
        }
        if (seenMessageIds.size >= 200) {
            val oldest = seenMessageIds.iterator()
            oldest.next()
            oldest.remove()
        }
        seenMessageIds.add(packet.packetId)

        scope.launch { _incomingPacketFlow.emit(packet) }
    }

    // ── Sending ───────────────────────────────────────────────────────────────

    suspend fun sendSpeechPacket(packet: SpeechPacket) {
        val json = MessageProtocol.encode(packet)
        when (_transportType.value) {
            TransportType.WIFI_DIRECT -> {
                if (!tcp.isReady) {
                    _errorFlow.emit("Not connected (Wi-Fi Direct not ready)")
                    return
                }
                tcp.send(json)
            }
            TransportType.BLUETOOTH_SPP -> {
                if (!btManager.isConnected) {
                    _errorFlow.emit("Not connected (Bluetooth not ready)")
                    return
                }
                btManager.sendLine(json)
            }
        }
        Log.d(TAG, "Sent packet ${packet.packetId} via ${_transportType.value}")
    }

    fun sendTestMessage(senderDeviceId: String, senderDeviceName: String) {
        val packet = MessageProtocol.testPacket(senderDeviceId, senderDeviceName)
        scope.launch { sendSpeechPacket(packet) }
    }

    // ── Bluetooth fallback helpers ─────────────────────────────────────────────

    /** Pair the phone via Settings first; this connects by address to an already-paired device. */
    fun connectViaBluetooth(device: BluetoothDevice) {
        _transportType.value = TransportType.BLUETOOTH_SPP
        _connectionState.value = ConnectionState.CONNECTING
        btManager.connectTo(device)
    }

    /** Start listening for an incoming Bluetooth connection. */
    fun listenViaBluetooth() {
        _transportType.value = TransportType.BLUETOOTH_SPP
        btManager.startAccepting()
    }

    fun pairedBluetoothDevices(): List<BluetoothDevice> = btManager.pairedDevices()

    // ── Cleanup ───────────────────────────────────────────────────────────────

    fun destroy() {
        eventListenerJob?.cancel()
        tcp.close()
        btManager.close()
        wifiDirect.close()
    }
}
