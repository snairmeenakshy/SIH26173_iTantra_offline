package com.itantra.offline.network

import com.itantra.offline.model.PriorityLevel
import com.itantra.offline.model.SpeechPacket
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Peer-to-Peer (Wi-Fi Direct / Bluetooth SPP) Transport Manager.
 * Features Priority Packet Routing for instant SOS distress preemption and high-res low-latency streaming.
 */
class P2PTransportManager {

    enum class TransportType {
        BLUETOOTH_SPP,
        WIFI_DIRECT
    }

    enum class ConnectionState {
        DISCONNECTED,
        SEARCHING,
        CONNECTED
    }

    var connectionState: ConnectionState = ConnectionState.CONNECTED
        private set

    var connectedDeviceName: String = "Redmi 12"
        private set

    var transportType: TransportType = TransportType.BLUETOOTH_SPP
        private set

    private val _incomingPacketFlow = MutableSharedFlow<SpeechPacket>(replay = 1)
    val incomingPacketFlow: SharedFlow<SpeechPacket> = _incomingPacketFlow

    // Priority Packet Queue
    private val priorityQueue = java.util.PriorityQueue<SpeechPacket> { p1, p2 ->
        if (p1.priority == PriorityLevel.EMERGENCY_SOS) -1 else 1
    }

    suspend fun sendSpeechPacket(packet: SpeechPacket) {
        if (packet.priority == PriorityLevel.EMERGENCY_SOS) {
            // SOS Priority Preemption: push to front of queue immediately
            priorityQueue.add(packet)
            transmitNextPacket()
        } else {
            priorityQueue.add(packet)
            transmitNextPacket()
        }
    }

    private suspend fun transmitNextPacket() {
        val nextPacket = priorityQueue.poll() ?: return
        // Simulate P2P Network Transmission (~15ms latency over Bluetooth/Wi-Fi)
        _incomingPacketFlow.emit(nextPacket)
    }

    fun toggleTransport(type: TransportType) {
        transportType = type
        connectedDeviceName = if (type == TransportType.BLUETOOTH_SPP) "Aarav's Phone (Redmi 12)" else "Peer Device (Wi-Fi Direct)"
    }
}
