package com.talkiwalkie.network

import android.util.Log
import com.talkiwalkie.audio.AudioCapture
import com.talkiwalkie.audio.AudioPlayback
import com.talkiwalkie.audio.CHUNK_BYTES
import com.talkiwalkie.audio.DUCK_GAIN
import com.talkiwalkie.model.Peer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

private const val TAG = "VoiceSession"
private const val TALKING_TIMEOUT_MS = 600L
private const val PLAYBACK_IDLE_MS = 1_000L

// While we've received peer audio within this window, that audio is (or just was)
// playing out of our loudspeaker, so we duck our own mic to avoid echoing it back.
private const val DUCK_WINDOW_MS = 250L

class VoiceSession(
    val port: Int,
    private val onPeerTalking: (address: InetAddress, talking: Boolean) -> Unit
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val playback = AudioPlayback()
    private var socket: DatagramSocket? = null
    private var captureJob: Job? = null

    private val talkingTimers = mutableMapOf<String, Job>()
    private val timerLock = Mutex()

    // Wall-clock time of the last inbound voice packet, used for mic ducking.
    @Volatile private var lastInboundAtMs = 0L

    fun start() {
        socket = DatagramSocket(port)
        scope.launch { receiveLoop() }
        Log.d(TAG, "VoiceSession started on UDP :$port")
    }

    fun stop() {
        stopTransmitting()
        socket?.close()  // unblocks sock.receive() so the loop can exit cleanly
        socket = null
        scope.cancel()
        playback.stop()
    }

    fun startTransmitting(getPeers: () -> List<Peer>) {
        if (captureJob?.isActive == true) return
        captureJob = scope.launch {
            val micGain = {
                val receiving = System.currentTimeMillis() - lastInboundAtMs < DUCK_WINDOW_MS
                if (receiving) DUCK_GAIN else 1f
            }
            AudioCapture().startCapture(micGain).collect { chunk ->
                sendToAll(chunk, getPeers())
            }
        }
    }

    fun stopTransmitting() {
        captureJob?.cancel()
        captureJob = null
    }

    fun preparePeer(peerKey: String) = playback.preparePeer(peerKey)

    fun releasePeer(peerKey: String) = playback.releasePeer(peerKey)

    // ── Receive ───────────────────────────────────────────────────────────────

    private suspend fun receiveLoop() {
        // Room for the plaintext chunk plus the 12-byte IV and 16-byte GCM tag.
        val buf = ByteArray(CHUNK_BYTES + 64)
        val packet = DatagramPacket(buf, buf.size)
        val sock = socket ?: return
        try {
            while (!sock.isClosed) {
                packet.length = buf.size  // reset before each receive (also covers early continues)
                sock.receive(packet)
                val sender = packet.address
                val key = sender.hostAddress ?: continue
                val data = AudioCrypto.decrypt(packet.data, packet.length) ?: continue
                lastInboundAtMs = System.currentTimeMillis()
                playback.write(key, data)
                notifyTalking(sender, key)
            }
        } catch (e: Exception) {
            if (socket?.isClosed == false) Log.e(TAG, "receiveLoop: ${e.message}")
        }
    }

    // ── Send ──────────────────────────────────────────────────────────────────

    private fun sendToAll(data: ByteArray, peers: List<Peer>) {
        val sock = socket ?: return
        // Encrypt once per chunk; every peer receives the same authenticated packet.
        val payload = AudioCrypto.encrypt(data, data.size)
        for (peer in peers) {
            runCatching {
                sock.send(DatagramPacket(payload, payload.size, peer.address, peer.port))
            }.onFailure { Log.w(TAG, "Send to ${peer.displayName}: ${it.message}") }
        }
    }

    // ── Talking indicator ─────────────────────────────────────────────────────

    private suspend fun notifyTalking(address: InetAddress, key: String) {
        onPeerTalking(address, true)
        timerLock.withLock {
            talkingTimers[key]?.cancel()
            talkingTimers[key] = scope.launch {
                delay(TALKING_TIMEOUT_MS)
                onPeerTalking(address, false)
                // withLock here is a cancellation point: if notifyTalking cancels this job
                // while waiting on the lock, the remove never runs.
                timerLock.withLock { talkingTimers.remove(key) }
                delay(PLAYBACK_IDLE_MS)
                playback.releasePeerIfIdle(key)
            }
        }
    }
}
