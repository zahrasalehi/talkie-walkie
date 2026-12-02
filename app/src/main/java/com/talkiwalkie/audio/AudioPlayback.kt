package com.talkiwalkie.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "AudioPlayback"
private const val IDLE_TIMEOUT_MS = 1_000L

class AudioPlayback {

    private val tracks = ConcurrentHashMap<String, AudioTrack>()
    private val lastActivity = ConcurrentHashMap<String, Long>()

    // A real jitter buffer (~80 ms). The old LOW_LATENCY + ~20 ms buffer underran
    // constantly under network jitter — and with two peers each on their own track
    // that doubled into audible crackle. A larger buffer trades a little latency
    // (fine for PTT) for glitch-free playback when several people talk at once.
    private val jitterBuffer = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_OUT, ENCODING)
        .let { if (it == AudioTrack.ERROR_BAD_VALUE) CHUNK_BYTES * 8 else maxOf(it, CHUNK_BYTES * 8) }

    fun write(peerKey: String, data: ByteArray) {
        val track = try {
            tracks.computeIfAbsent(peerKey) { createTrack() }
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack init failed for $peerKey: ${e.message}")
            return  // drop this packet; receiveLoop stays alive
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            tracks.remove(peerKey, track)
            return
        }
        // Start playing on first write so the buffer is primed before audio begins.
        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
        track.write(data, 0, data.size)
        lastActivity[peerKey] = System.currentTimeMillis()
    }

    fun preparePeer(peerKey: String) {
        try {
            tracks.computeIfAbsent(peerKey) { createTrack() }
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack pre-warm failed for $peerKey: ${e.message}")
        }
    }

    fun releasePeer(peerKey: String) {
        tracks.remove(peerKey)?.run { stop(); release() }
        lastActivity.remove(peerKey)
    }

    fun releasePeerIfIdle(peerKey: String) {
        val last = lastActivity[peerKey] ?: return
        if (System.currentTimeMillis() - last >= IDLE_TIMEOUT_MS) {
            tracks.remove(peerKey)?.run { stop(); release() }
            lastActivity.remove(peerKey)
        }
    }

    fun stop() {
        tracks.values.forEach { it.stop(); it.release() }
        tracks.clear()
        lastActivity.clear()
    }

    private fun createTrack(): AudioTrack =
        AudioTrack.Builder()
            .setAudioAttributes(
                // USAGE_MEDIA routes to the loudspeaker on the media-volume stream
                // (loud), instead of the quiet earpiece used by VOICE_COMMUNICATION.
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(CHANNEL_OUT)
                    .setEncoding(ENCODING)
                    .build()
            )
            .setBufferSizeInBytes(jitterBuffer)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
}
