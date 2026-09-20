package com.itantra.offline.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID

private const val TAG = "BluetoothSppManager"
private const val SERVICE_NAME = "iTantra"

// Fixed UUID — must match on both devices
private val SPP_UUID: UUID = UUID.fromString("fa87c0d0-afac-11de-8a39-0800200c9a66")

/**
 * Bluetooth Classic SPP fallback transport.
 * One device acts as server (accepts), the other as client (connects to a specific device).
 * Exposes raw line-delimited I/O; TcpSocketChannel protocol runs on top.
 */
@SuppressLint("MissingPermission")
class BluetoothSppManager(private val adapter: BluetoothAdapter?) {

    private val scope = CoroutineScope(Dispatchers.IO)

    val receivedLines = Channel<String>(Channel.UNLIMITED)
    val errorEvents = Channel<String>(Channel.BUFFERED)
    val connectedEvents = Channel<String>(Channel.BUFFERED) // remote device name

    private var serverSocket: BluetoothServerSocket? = null
    private var socket: BluetoothSocket? = null
    private var acceptJob: Job? = null
    private var readerJob: Job? = null

    val isConnected: Boolean get() = socket?.isConnected == true

    // ── Server (accept incoming) ───────────────────────────────────────────────

    fun startAccepting() {
        acceptJob?.cancel()
        acceptJob = scope.launch {
            try {
                val srv = adapter?.listenUsingInsecureRfcommWithServiceRecord(SERVICE_NAME, SPP_UUID)
                serverSocket = srv
                Log.d(TAG, "Waiting for BT connection…")
                val s = srv?.accept() ?: return@launch
                socket = s
                srv.close()
                serverSocket = null
                val name = s.remoteDevice.name ?: s.remoteDevice.address
                connectedEvents.send(name)
                startReading(s)
            } catch (e: IOException) {
                if (isActive) errorEvents.send("BT accept error: ${e.message}")
            }
        }
    }

    // ── Client (connect to known device) ──────────────────────────────────────

    fun connectTo(device: BluetoothDevice) {
        scope.launch {
            try {
                val s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
                socket = s
                s.connect()
                val name = device.name ?: device.address
                connectedEvents.send(name)
                startReading(s)
            } catch (e: IOException) {
                errorEvents.send("BT connect error: ${e.message}")
            }
        }
    }

    // ── I/O ───────────────────────────────────────────────────────────────────

    private fun startReading(s: BluetoothSocket) {
        readerJob?.cancel()
        readerJob = scope.launch {
            try {
                val reader = s.inputStream.bufferedReader()
                while (isActive) {
                    val line = reader.readLine() ?: break
                    receivedLines.send(line)
                }
            } catch (e: IOException) {
                if (isActive) errorEvents.send("BT read error: ${e.message}")
            }
        }
    }

    fun sendLine(line: String) {
        scope.launch {
            try {
                val s = socket ?: return@launch
                s.outputStream.write((line + "\n").toByteArray(Charsets.UTF_8))
                s.outputStream.flush()
            } catch (e: IOException) {
                errorEvents.send("BT send error: ${e.message}")
            }
        }
    }

    // ── Cleanup ───────────────────────────────────────────────────────────────

    fun close() {
        readerJob?.cancel()
        acceptJob?.cancel()
        try { socket?.close() } catch (_: IOException) {}
        try { serverSocket?.close() } catch (_: IOException) {}
        socket = null
        serverSocket = null
    }

    /** Already-bonded (paired) devices — no discovery needed for known peers. */
    fun pairedDevices(): List<BluetoothDevice> =
        adapter?.bondedDevices?.toList() ?: emptyList()
}
