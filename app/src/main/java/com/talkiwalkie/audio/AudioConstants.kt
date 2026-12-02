package com.talkiwalkie.audio

import android.media.AudioFormat

// 48 kHz is the native rate on most Android devices, so playback/capture avoid
// an internal resample. Raw PCM at this rate is ~768 kbps mono — trivial on a LAN.
const val SAMPLE_RATE = 48_000
const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
const val CHANNEL_OUT = AudioFormat.CHANNEL_OUT_MONO
const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

// ~10 ms per chunk → 480 samples → 960 bytes, kept under the ~1472-byte UDP/MTU
// payload limit so packets never fragment.
const val CHUNK_SAMPLES = 480
const val CHUNK_BYTES = CHUNK_SAMPLES * 2
