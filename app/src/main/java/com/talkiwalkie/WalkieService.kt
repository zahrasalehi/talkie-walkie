package com.talkiwalkie

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Binder
import java.net.Inet4Address
import java.net.NetworkInterface
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.talkiwalkie.network.PeerDiscovery
import com.talkiwalkie.network.VoiceSession
import com.talkiwalkie.ui.LobbyUiState
import com.talkiwalkie.ui.MicMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import java.net.InetAddress

private const val UDP_PORT = 54321

class WalkieService : Service() {

    inner class WalkieBinder : Binder() {
        val service get() = this@WalkieService
    }

    companion object {
        const val CHANNEL_ID = "talki_bg"
        const val NOTIF_ID = 1
        const val ACTION_STOP = "com.talkiwalkie.STOP_BG"
    }

    private val binder = WalkieBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var discovery: PeerDiscovery
    private lateinit var voiceSession: VoiceSession
    private lateinit var multicastLock: WifiManager.MulticastLock
    private lateinit var prefs: android.content.SharedPreferences

    private val _uiState = MutableStateFlow(LobbyUiState())
    val uiState: StateFlow<LobbyUiState> = _uiState.asStateFlow()

    private var isForeground = false
    private var audioFocusRequest: AudioFocusRequest? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            // Phone call or other high-priority audio interrupted — force-stop mic
            voiceSession.stopTransmitting()
            _uiState.update { it.copy(micMode = MicMode.PTT, isTransmitting = false) }
            abandonAudioFocus()
        }
    }

    override fun onCreate() {
        super.onCreate()

        prefs = getSharedPreferences("talki_prefs", Context.MODE_PRIVATE)
        val displayName = prefs.getString("display_name", null) ?: Build.MODEL
        val deviceName = Build.MODEL.replace(Regex("[^A-Za-z0-9_-]"), "_").take(63)

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wm.createMulticastLock("talkiwalkie").apply {
            setReferenceCounted(true)
            acquire()
        }

        discovery = PeerDiscovery(this)
        voiceSession = VoiceSession(UDP_PORT, ::onPeerTalking)

        _uiState.update {
            it.copy(ssid = readSsid(), myDisplayName = displayName)
        }

        discovery.start(UDP_PORT, deviceName, displayName, getLocalIpv4Address())
        voiceSession.start()

        var previousPeers = emptyMap<String, com.talkiwalkie.model.Peer>()
        discovery.peers
            .onEach { map ->
                val addedIds = map.keys - previousPeers.keys
                val removedIds = previousPeers.keys - map.keys
                addedIds.forEach { id ->
                    map[id]?.address?.hostAddress?.let { voiceSession.preparePeer(it) }
                }
                removedIds.forEach { id ->
                    previousPeers[id]?.address?.hostAddress?.let { voiceSession.releasePeer(it) }
                }
                previousPeers = map
                _uiState.update { it.copy(peers = map.values.toList()) }
            }
            .launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            goBackground()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        if (!isForeground) stopSelf()
        return true // allow onRebind for when the activity comes back
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        abandonAudioFocus()
        voiceSession.stop()
        discovery.stop()
        if (multicastLock.isHeld) multicastLock.release()
        scope.cancel()
    }

    // ── Background mode ────────────────────────────────────────────────────────

    fun goForeground() {
        isForeground = true
        createChannel()

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, WalkieService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.bg_notif_title))
            .setContentText(getString(R.string.bg_notif_text))
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.bg_notif_stop), stopIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        _uiState.update { it.copy(isBackgroundActive = true) }
    }

    fun goBackground() {
        isForeground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        _uiState.update { it.copy(isBackgroundActive = false) }
    }

    // ── PTT ────────────────────────────────────────────────────────────────────

    fun onPttDown() {
        val state = _uiState.value
        if (state.peers.isEmpty() || state.micMode == MicMode.LOCKED) return
        if (!requestAudioFocus()) return
        _uiState.update { it.copy(isTransmitting = true) }
        voiceSession.startTransmitting { _uiState.value.peers }
    }

    fun onPttUp() {
        if (_uiState.value.micMode == MicMode.LOCKED) return
        voiceSession.stopTransmitting()
        _uiState.update { it.copy(isTransmitting = false) }
        abandonAudioFocus()
    }

    fun toggleMicLock() {
        val state = _uiState.value
        if (state.peers.isEmpty()) return
        if (state.micMode == MicMode.LOCKED) {
            voiceSession.stopTransmitting()
            _uiState.update { it.copy(micMode = MicMode.PTT, isTransmitting = false) }
            abandonAudioFocus()
        } else {
            // Focus was already granted by onPttDown(); just upgrade to locked mode
            voiceSession.startTransmitting { _uiState.value.peers }
            _uiState.update { it.copy(micMode = MicMode.LOCKED, isTransmitting = true) }
        }
    }

    fun setMyName(name: String) {
        val trimmed = name.trim().take(63).ifBlank { return }
        prefs.edit().putString("display_name", trimmed).apply()
        _uiState.update { it.copy(myDisplayName = trimmed) }
        discovery.updateDisplayName(trimmed)
    }

    fun refreshDiscovery() {
        discovery.refresh()
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private fun requestAudioFocus(): Boolean {
        val am = getSystemService(AudioManager::class.java) ?: return false
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
        audioFocusRequest = request
        return am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        val req = audioFocusRequest ?: return
        audioFocusRequest = null
        getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(req)
    }

    private fun onPeerTalking(address: InetAddress, talking: Boolean) {
        val peer = discovery.peerByAddress(address) ?: return
        discovery.markTalking(peer.id, talking)
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, getString(R.string.bg_channel_name), NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun getLocalIpv4Address(): String? = try {
        NetworkInterface.getNetworkInterfaces()
            ?.asSequence()
            ?.flatMap { it.inetAddresses.asSequence() }
            ?.filterIsInstance<Inet4Address>()
            ?.firstOrNull { !it.isLoopbackAddress }
            ?.hostAddress
    } catch (_: Exception) { null }

    @Suppress("DEPRECATION")
    private fun readSsid(): String = try {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cm = getSystemService(ConnectivityManager::class.java)
            (cm.getNetworkCapabilities(cm.activeNetwork)?.transportInfo as? WifiInfo)?.ssid
        } else {
            (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .connectionInfo?.ssid
        }
        val ssid = raw?.trim('"') ?: ""
        if (ssid.isEmpty() || ssid == "<unknown ssid>") "WiFi" else ssid
    } catch (e: Exception) {
        "WiFi"
    }
}
