package com.itantra.offline.network

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

private const val TAG = "TcpSocketChannel"
const val TCP_PORT = 49152
private const val CONNECT_TIMEOUT_MS = 10_000L
private const val HANDSHAKE_TIMEOUT_MS = 8_000L
private const val SOCKET_SO_TIMEOUT_MS = 30_000

/**
 * Persistent TCP channel with 4-byte big-endian length-prefix framing.
 * Protocol: HELLO → ACK → READY handshake before any payload frames.
 *
 * Wire format per message:
 *   [4 bytes big-endian int: length of UTF-8 payload][UTF-8 payload bytes]
 *
 * Payload is a JSON string (see [MessageProtocol]).
 */
class TcpSocketChannel {

    private val scope = CoroutineScope(Dispatchers.IO)

    val receivedLines = Channel<String>(Channel.UNLIMITED)
    val handshakeComplete = Channel<Boolean>(Channel.CONFLATED)
    val errorEvents = Channel<String>(Channel.BUFFERED)

    private var serverSocket: ServerSocket? = null
    private var socket: Socket? = null
    private var readerJob: Job? = null
    private var serverAcceptJob: Job? = null

    val isReady: Boolean get() = _isReady
    @Volatile private var _isReady = false

    // ── Server (Group Owner) ──────────────────────────────────────────────────

    fun startServer(onClientConnected: (socket: Socket) -> Unit = {}) {
        close() // Ensure any existing listening socket is closed
        serverAcceptJob = scope.launch {
            try {
                val srv = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(TCP_PORT))
                }.also { serverSocket = it }
                Log.d(TAG, "TCP server listening on :$TCP_PORT")
                val client = srv.accept()
                socket = client
                srv.close()
                serverSocket = null
                client.soTimeout = SOCKET_SO_TIMEOUT_MS
                onClientConnected(client)
                performServerHandshake(client)
            } catch (e: IOException) {
                if (isActive) errorEvents.send("TCP server error: ${e.message}")
            }
        }
    }

    // ── Client (Non-Group-Owner) ───────────────────────────────────────────────

    fun connectToServer(host: String) {
        close() // Close any existing client socket
        scope.launch {
            var s: Socket? = null
            var lastError: String? = null
            
            // Retry loop for connecting (up to 5 attempts, wait 1s between)
            for (attempt in 1..5) {
                if (!isActive) return@launch
                try {
                    s = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                        val sock = Socket()
                        sock.connect(InetSocketAddress(host, TCP_PORT), CONNECT_TIMEOUT_MS.toInt())
                        sock
                    }
                    if (s != null) break // Success
                } catch (e: IOException) {
                    lastError = e.message
                    Log.w(TAG, "TCP connect attempt $attempt failed: ${e.message}")
                    kotlinx.coroutines.delay(1000)
                }
            }

            if (s == null) {
                errorEvents.send("TCP connect timeout/error to $host. Last error: $lastError")
                return@launch
            }
            socket = s
            s.soTimeout = SOCKET_SO_TIMEOUT_MS
            performClientHandshake(s)
        }
    }

    // ── Handshake ─────────────────────────────────────────────────────────────

    private suspend fun performServerHandshake(s: Socket) {
        val ok = withTimeoutOrNull(HANDSHAKE_TIMEOUT_MS) {
            try {
                writeLine(s, "HELLO")
                val reply = readLine(s) ?: return@withTimeoutOrNull false
                if (reply.trim() != "ACK") return@withTimeoutOrNull false
                writeLine(s, "READY")
                true
            } catch (e: IOException) {
                Log.w(TAG, "Server handshake IO error: ${e.message}")
                false
            }
        } ?: false

        _isReady = ok
        handshakeComplete.send(ok)
        if (ok) {
            Log.d(TAG, "Server handshake complete — READY")
            startReading(s)
        } else {
            errorEvents.send("TCP handshake failed (server)")
        }
    }

    private suspend fun performClientHandshake(s: Socket) {
        val ok = withTimeoutOrNull(HANDSHAKE_TIMEOUT_MS) {
            try {
                val hello = readLine(s) ?: return@withTimeoutOrNull false
                if (hello.trim() != "HELLO") return@withTimeoutOrNull false
                writeLine(s, "ACK")
                val ready = readLine(s) ?: return@withTimeoutOrNull false
                ready.trim() == "READY"
            } catch (e: IOException) {
                Log.w(TAG, "Client handshake IO error: ${e.message}")
                false
            }
        } ?: false

        _isReady = ok
        handshakeComplete.send(ok)
        if (ok) {
            Log.d(TAG, "Client handshake complete — READY")
            startReading(s)
        } else {
            errorEvents.send("TCP handshake failed (client)")
        }
    }

    // ── Framed I/O ────────────────────────────────────────────────────────────

    /** Write a length-prefixed UTF-8 string. */
    private fun writeLine(s: Socket, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val out = s.getOutputStream()
        // 4-byte big-endian length prefix
        out.write((bytes.size shr 24) and 0xFF)
        out.write((bytes.size shr 16) and 0xFF)
        out.write((bytes.size shr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
        out.flush()
    }

    /** Read a length-prefixed UTF-8 string. Returns null on EOF. */
    private fun readLine(s: Socket): String? {
        val inp = s.getInputStream()
        val lenBuf = ByteArray(4)
        var read = 0
        while (read < 4) {
            val r = inp.read(lenBuf, read, 4 - read)
            if (r < 0) return null
            read += r
        }
        val len = ((lenBuf[0].toInt() and 0xFF) shl 24) or
                  ((lenBuf[1].toInt() and 0xFF) shl 16) or
                  ((lenBuf[2].toInt() and 0xFF) shl 8) or
                  (lenBuf[3].toInt() and 0xFF)
        if (len <= 0 || len > 1_048_576) return null // sanity: max 1 MB
        val data = ByteArray(len)
        var got = 0
        while (got < len) {
            val r = inp.read(data, got, len - got)
            if (r < 0) return null
            got += r
        }
        return String(data, Charsets.UTF_8)
    }

    private fun startReading(s: Socket) {
        readerJob?.cancel()
        readerJob = scope.launch {
            try {
                while (isActive) {
                    val line = try { readLine(s) } catch (_: SocketTimeoutException) { continue }
                    if (line == null) {
                        errorEvents.send("TCP connection closed by peer")
                        _isReady = false
                        break
                    }
                    receivedLines.send(line)
                }
            } catch (e: IOException) {
                if (isActive) {
                    _isReady = false
                    errorEvents.send("TCP read error: ${e.message}")
                }
            }
        }
    }

    // ── Send ──────────────────────────────────────────────────────────────────

    fun send(text: String) {
        scope.launch {
            val s = socket ?: run {
                errorEvents.send("TCP not connected")
                return@launch
            }
            try {
                writeLine(s, text)
            } catch (e: IOException) {
                _isReady = false
                errorEvents.send("TCP send error: ${e.message}")
            }
        }
    }

    // ── Cleanup ───────────────────────────────────────────────────────────────

    fun close() {
        _isReady = false
        readerJob?.cancel()
        serverAcceptJob?.cancel()
        try { socket?.close() } catch (_: IOException) {}
        try { serverSocket?.close() } catch (_: IOException) {}
        socket = null
        serverSocket = null
    }
}
