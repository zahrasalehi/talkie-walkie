package com.talkiwalkie.audio

import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlin.math.sqrt
import kotlin.math.tanh

private const val TAG = "AudioCapture"

// Make-up gain before the soft limiter. When the platform AGC is available it
// normalises the level for us, so we only need a gentle lift; without AGC we push
// harder. Either way this stays well below the old 3.5, which manufactured
// distortion and ate the headroom two simultaneous talkers need to mix cleanly.
private const val DRIVE_WITH_AGC = 1.8f
private const val DRIVE_NO_AGC = 3.0f
private const val SHORT_MAX = 32767f

// Noise gate (RMS of a ~10 ms chunk). Below CLOSE the signal is almost certainly
// room hiss or our own speaker bleeding into the mic, so it is faded out; above
// OPEN it is treated as speech and passed. The gap between the two is hysteresis
// so the gate doesn't chatter on breaths and word gaps.
private const val GATE_OPEN_RMS = 550f
private const val GATE_CLOSE_RMS = 300f
private const val GATE_ATTACK = 0.6f   // open fast so word onsets aren't clipped
private const val GATE_RELEASE = 0.15f // close slow so word tails aren't chopped

// Attenuation applied to the mic while a peer's voice is playing out of our own
// loudspeaker (see VoiceSession). ~-10 dB — soft, not a full mute, so two people
// can still talk at once, but the speaker→mic→back-to-them echo loop is broken.
const val DUCK_GAIN = 0.30f

class AudioCapture {

    // Smoothed gate gain, carried across chunks so attack/release ramps are smooth.
    private var gateGain = 0f
    private var agcActive = false

    /**
     * @param micGain extra gain to apply to every sample, sampled once per chunk.
     *   VoiceSession uses this to duck the mic while receiving (echo suppression).
     */
    fun startCapture(micGain: () -> Float = { 1f }): Flow<ByteArray> = flow {
        gateGain = 0f
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
        val bufferSize = maxOf(minBuffer, CHUNK_BYTES * 4)

        // VOICE_RECOGNITION gives a clean signal with no fixed call-style processing.
        // We then attach the platform's echo canceller / noise suppressor / AGC as
        // explicit effects below — best-effort, but on devices that support them this
        // is what actually cancels the loudspeaker echo and removes the hiss floor.
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            CHANNEL_IN,
            ENCODING,
            bufferSize
        )

        check(record.state == AudioRecord.STATE_INITIALIZED) {
            "AudioRecord failed to initialize"
        }

        val effects = attachEffects(record.audioSessionId)
        record.startRecording()
        try {
            val chunk = ByteArray(CHUNK_BYTES)
            while (currentCoroutineContext().isActive) {
                val read = record.read(chunk, 0, chunk.size)
                if (read > 0) {
                    process(chunk, read, micGain())
                    emit(chunk.copyOf(read))
                }
            }
        } finally {
            effects.forEach { runCatching { it.release() } }
            record.stop()
            record.release()
        }
    }.flowOn(Dispatchers.IO)

    private fun attachEffects(sessionId: Int): List<AudioEffect> {
        val effects = mutableListOf<AudioEffect>()
        runCatching {
            if (AcousticEchoCanceler.isAvailable())
                AcousticEchoCanceler.create(sessionId)?.also { it.enabled = true; effects += it }
        }.onFailure { Log.w(TAG, "AEC unavailable: ${it.message}") }
        runCatching {
            if (NoiseSuppressor.isAvailable())
                NoiseSuppressor.create(sessionId)?.also { it.enabled = true; effects += it }
        }.onFailure { Log.w(TAG, "NS unavailable: ${it.message}") }
        runCatching {
            if (AutomaticGainControl.isAvailable())
                AutomaticGainControl.create(sessionId)?.also {
                    it.enabled = true; effects += it; agcActive = true
                }
        }.onFailure { Log.w(TAG, "AGC unavailable: ${it.message}") }
        Log.d(TAG, "capture effects: AEC/NS=${effects.size} AGC=$agcActive")
        return effects
    }

    /**
     * In-place gate + loudness stage on one chunk:
     *  1. Measure RMS of the raw chunk to drive the noise gate (kills hiss / bleed).
     *  2. Glide the gate gain toward open/closed with hysteresis so speech isn't chopped.
     *  3. Apply gate × external (duck) gain, then a tanh soft-limiter make-up drive,
     *     which lifts quiet speech and smoothly saturates peaks instead of hard-clipping.
     */
    private fun process(data: ByteArray, length: Int, externalGain: Float) {
        var sumSq = 0.0
        val count = length / 2
        var i = 0
        while (i + 1 < length) {
            val s = ((data[i].toInt() and 0xFF) or (data[i + 1].toInt() shl 8)).toShort().toInt()
            sumSq += (s * s).toDouble()
            i += 2
        }
        val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f

        val gateTarget = when {
            rms >= GATE_OPEN_RMS -> 1f
            rms <= GATE_CLOSE_RMS -> 0f
            else -> gateGain // inside the hysteresis band: hold steady
        }
        val rate = if (gateTarget > gateGain) GATE_ATTACK else GATE_RELEASE
        gateGain += (gateTarget - gateGain) * rate

        val gain = gateGain * externalGain
        val drive = if (agcActive) DRIVE_WITH_AGC else DRIVE_NO_AGC

        i = 0
        while (i + 1 < length) {
            val sample = ((data[i].toInt() and 0xFF) or (data[i + 1].toInt() shl 8)).toShort()
            val shaped = (SHORT_MAX * tanh(drive * gain * sample / SHORT_MAX)).toInt()
            data[i] = (shaped and 0xFF).toByte()
            data[i + 1] = ((shaped shr 8) and 0xFF).toByte()
            i += 2
        }
    }
}
