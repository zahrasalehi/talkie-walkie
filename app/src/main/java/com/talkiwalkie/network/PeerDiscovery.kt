package com.talkiwalkie.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.talkiwalkie.model.Peer
import java.net.Inet4Address
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.InetAddress
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private const val TAG = "PeerDiscovery"
private const val SERVICE_TYPE = "_talkiwalkie._tcp"
private const val MAX_PEERS = 9   // self + 9 peers = 10 total
private const val ATTR_DISPLAY_NAME = "dn"
private const val ATTR_IPV4 = "ip4"   // TXT fallback for IPv6-resolved hosts

class PeerDiscovery(context: Context) {

    private val nsdManager: NsdManager =
        context.applicationContext.getSystemService(NsdManager::class.java)

    private val _peers = MutableStateFlow<Map<String, Peer>>(emptyMap())
    val peers: StateFlow<Map<String, Peer>> = _peers.asStateFlow()

    private val resolveLock = ReentrantLock()
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    // Service names lost before their resolve completed — skip adding them to peers.
    private val lostPending = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private var registeredName: String? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private var savedPort: Int = 0
    private var savedDeviceName: String = ""
    private var savedDisplayName: String = ""
    private var localIpv4: String? = null

    fun start(localPort: Int, deviceName: String, displayName: String, localIpv4: String? = null) {
        savedPort = localPort
        savedDeviceName = deviceName
        savedDisplayName = displayName
        this.localIpv4 = localIpv4
        register(localPort, deviceName, displayName)
        browse()
    }

    fun updateDisplayName(displayName: String) {
        savedDisplayName = displayName
        registrationListener?.let { runCatching { nsdManager.unregisterService(it) } }
        registrationListener = null
        register(savedPort, savedDeviceName, displayName)
    }

    fun stop() {
        discoveryListener?.let {
            runCatching { nsdManager.stopServiceDiscovery(it) }
        }
        registrationListener?.let {
            runCatching { nsdManager.unregisterService(it) }
        }
        discoveryListener = null
        registrationListener = null
        lostPending.clear()
        _peers.value = emptyMap()
    }

    fun refresh() {
        stop()
        start(savedPort, savedDeviceName, savedDisplayName, localIpv4)
    }

    fun markTalking(peerId: String, talking: Boolean) {
        _peers.update { map ->
            val peer = map[peerId] ?: return@update map
            map + (peerId to peer.copy(isTalking = talking))
        }
    }

    fun peerByAddress(address: InetAddress): Peer? =
        _peers.value.values.firstOrNull { it.address == address }

    // ── Registration ─────────────────────────────────────────────────────────

    private fun register(port: Int, name: String, displayName: String) {
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SERVICE_TYPE
            this.port = port
            setAttribute(ATTR_DISPLAY_NAME, displayName)
            localIpv4?.let { setAttribute(ATTR_IPV4, it) }
        }
        registrationListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {
                registeredName = i.serviceName
                Log.d(TAG, "Registered as \"${i.serviceName}\"")
            }
            override fun onServiceUnregistered(i: NsdServiceInfo) {
                Log.d(TAG, "Unregistered \"${i.serviceName}\"")
            }
            override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) {
                Log.e(TAG, "Registration failed: $code")
            }
            override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {
                Log.e(TAG, "Unregistration failed: $code")
            }
        }
        nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registrationListener)
    }

    // ── Discovery ─────────────────────────────────────────────────────────────

    private fun browse() {
        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) { Log.d(TAG, "Discovery started") }
            override fun onDiscoveryStopped(type: String) { Log.d(TAG, "Discovery stopped") }
            override fun onStartDiscoveryFailed(type: String, code: Int) {
                Log.e(TAG, "Start discovery failed: $code")
            }
            override fun onStopDiscoveryFailed(type: String, code: Int) {
                Log.e(TAG, "Stop discovery failed: $code")
            }

            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceName == registeredName) return
                if (_peers.value.size >= MAX_PEERS) return
                enqueueResolve(info)
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                lostPending.add(info.serviceName)
                _peers.update { it - info.serviceName }
                Log.d(TAG, "Peer lost: ${info.serviceName}")
            }
        }
        nsdManager.discoverServices(
            SERVICE_TYPE,
            NsdManager.PROTOCOL_DNS_SD,
            discoveryListener
        )
    }

    // ── Resolve queue (NSD allows only one active resolution at a time) ───────

    private fun enqueueResolve(info: NsdServiceInfo) {
        resolveLock.withLock {
            resolveQueue.addLast(info)
            if (!resolving) drainQueue()
        }
    }

    private fun drainQueue() {
        val next = resolveQueue.removeFirstOrNull() ?: run {
            resolving = false
            return
        }
        resolving = true
        nsdManager.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) {
                Log.w(TAG, "Resolve failed for \"${info.serviceName}\": $code")
                resolveLock.withLock { drainQueue() }
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                if (lostPending.remove(info.serviceName)) {
                    Log.d(TAG, "Resolve completed for already-lost peer \"${info.serviceName}\" — skipping")
                    resolveLock.withLock { drainQueue() }
                    return
                }
                // Resolve a usable IPv4 address. NSD on Android 12+ often returns an IPv6
                // link-local address; fall back to the ip4 TXT record the peer embeds.
                val host: Inet4Address? = when (val h = info.host) {
                    is Inet4Address -> h
                    else -> {
                        val ip4txt = info.attributes[ATTR_IPV4]
                            ?.let { runCatching { String(it, Charsets.UTF_8) }.getOrNull() }
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                        ip4txt?.let { runCatching { InetAddress.getByName(it) as? Inet4Address }.getOrNull() }
                            .also { if (it == null) Log.w(TAG, "No IPv4 for \"${info.serviceName}\": resolved=$h, ip4txt=$ip4txt") }
                    }
                }
                if (host == null) {
                    resolveLock.withLock { drainQueue() }
                    return
                }
                // Skip if the resolved address is our own (guards against self-discovery race).
                if (localIpv4 != null && host.hostAddress == localIpv4) {
                    Log.d(TAG, "Skipping self: \"${info.serviceName}\"")
                    resolveLock.withLock { drainQueue() }
                    return
                }
                val customName = info.attributes[ATTR_DISPLAY_NAME]
                    ?.let { runCatching { String(it, Charsets.UTF_8) }.getOrNull() }
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                val peer = Peer(
                    id = info.serviceName,
                    displayName = customName ?: formatName(info.serviceName),
                    address = host,
                    port = info.port
                )
                _peers.update { map ->
                    if (map.size < MAX_PEERS) map + (peer.id to peer) else map
                }
                Log.d(TAG, "Resolved: ${peer.displayName} @ ${peer.address}:${peer.port}")
                resolveLock.withLock { drainQueue() }
            }
        })
    }

    private fun formatName(raw: String): String =
        raw.replace('_', ' ').trim()
}
