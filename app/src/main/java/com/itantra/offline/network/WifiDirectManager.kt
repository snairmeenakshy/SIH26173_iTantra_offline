package com.itantra.offline.network

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private const val TAG = "WifiDirectManager"

/** Wraps WifiP2pManager. Call [register]/[unregister] from Activity onResume/onPause. */
class WifiDirectManager(private val context: Context) {

    private val scope = CoroutineScope(Dispatchers.IO)

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager

    private var channel: WifiP2pManager.Channel? = null

    private val _peers = MutableStateFlow<List<WifiP2pDevice>>(emptyList())
    val peers: StateFlow<List<WifiP2pDevice>> = _peers

    private val _connectionInfo = MutableStateFlow<WifiP2pInfo?>(null)
    val connectionInfo: StateFlow<WifiP2pInfo?> = _connectionInfo

    private val _thisDevice = MutableStateFlow<WifiP2pDevice?>(null)
    val thisDevice: StateFlow<WifiP2pDevice?> = _thisDevice

    // Event signals → coordinator picks these up
    val groupFormedEvents = Channel<WifiP2pInfo>(Channel.CONFLATED)
    val groupLostEvents = Channel<Unit>(Channel.CONFLATED)
    val errorEvents = Channel<String>(Channel.BUFFERED)

    private var isDiscovering = false

    // ── Lifecycle ──────────────────────────────────────────────────────────────

    fun initialize() {
        channel = manager?.initialize(context, Looper.getMainLooper(), null)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    if (state != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                        scope.launch { errorEvents.send("Wi-Fi Direct disabled") }
                    }
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val info: WifiP2pInfo? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
                    }
                    if (info != null) {
                        _connectionInfo.value = info
                        if (info.groupFormed) {
                            scope.launch { groupFormedEvents.send(info) }
                        } else {
                            scope.launch { groupLostEvents.send(Unit) }
                        }
                    }
                }
                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                    val device: WifiP2pDevice? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE, WifiP2pDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
                    }
                    _thisDevice.value = device
                }
            }
        }
    }

    private val intentFilter = IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
    }

    fun register() {
        context.registerReceiver(receiver, intentFilter)
    }

    fun unregister() {
        try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
    }

    // ── Discovery ──────────────────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        val m = manager ?: return
        val c = channel ?: return
        isDiscovering = true
        m.discoverPeers(c, object : WifiP2pManager.ActionListener {
            override fun onSuccess() { Log.d(TAG, "Discovery started") }
            override fun onFailure(reason: Int) {
                scope.launch { errorEvents.send("Discovery failed: ${reasonStr(reason)}") }
            }
        })
    }

    fun stopDiscovery() {
        val m = manager ?: return
        val c = channel ?: return
        isDiscovering = false
        m.stopPeerDiscovery(c, null)
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        val m = manager ?: return
        val c = channel ?: return
        m.requestPeers(c) { peerList ->
            _peers.value = peerList.deviceList.toList()
        }
    }

    // ── Connect / Disconnect ───────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    fun connect(device: WifiP2pDevice) {
        val m = manager ?: return
        val c = channel ?: return
        val config = WifiP2pConfig().apply { deviceAddress = device.deviceAddress }
        m.connect(c, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() { Log.d(TAG, "Connect initiated to ${device.deviceName}") }
            override fun onFailure(reason: Int) {
                scope.launch { errorEvents.send("Connect failed: ${reasonStr(reason)}") }
            }
        })
    }

    fun disconnect() {
        val m = manager ?: return
        val c = channel ?: return
        m.removeGroup(c, object : WifiP2pManager.ActionListener {
            override fun onSuccess() { Log.d(TAG, "Group removed") }
            override fun onFailure(reason: Int) {
                Log.w(TAG, "Remove group failed: ${reasonStr(reason)}")
            }
        })
    }

    fun requestConnectionInfo() {
        val m = manager ?: return
        val c = channel ?: return
        m.requestConnectionInfo(c) { info ->
            if (info != null) {
                _connectionInfo.value = info
                if (info.groupFormed) {
                    scope.launch { groupFormedEvents.send(info) }
                }
            }
        }
    }

    fun close() {
        stopDiscovery()
        unregister()
        channel?.close()
        channel = null
    }

    private fun reasonStr(r: Int) = when (r) {
        WifiP2pManager.ERROR -> "ERROR"
        WifiP2pManager.P2P_UNSUPPORTED -> "P2P_UNSUPPORTED"
        WifiP2pManager.BUSY -> "BUSY"
        else -> "UNKNOWN($r)"
    }
}
