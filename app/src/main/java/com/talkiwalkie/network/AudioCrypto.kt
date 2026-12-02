package com.talkiwalkie.network

import android.util.Log
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val TAG = "AudioCrypto"

/**
 * Per-packet AES-256-GCM for the UDP voice stream.
 *
 * Each datagram is encrypted independently, so a lost or reordered packet only costs
 * that one ~10 ms chunk — there is no cross-packet cipher state to corrupt. Wire format:
 *
 *     [ 12-byte random IV ][ ciphertext ][ 16-byte GCM auth tag ]
 *
 * GCM also authenticates every packet, so foreign or corrupted datagrams fail to decrypt
 * and are simply dropped.
 *
 * The key below is shared by all installs of the app (it is not a per-user secret). This
 * protects voice from passive eavesdroppers on the local Wi-Fi, but not from someone who
 * has the app itself. Deriving the key from a channel code instead would upgrade this to
 * real per-channel privacy without changing the wire format.
 */
object AudioCrypto {

    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private val KEY = byteArrayOf(
        0x53.toByte(), 0x68.toByte(), 0x39.toByte(), 0x72.toByte(),
        0x97.toByte(), 0xa7.toByte(), 0x0c.toByte(), 0xa2.toByte(),
        0x9d.toByte(), 0x91.toByte(), 0xe9.toByte(), 0x62.toByte(),
        0x11.toByte(), 0x85.toByte(), 0xae.toByte(), 0xd7.toByte(),
        0x81.toByte(), 0xf4.toByte(), 0x7c.toByte(), 0x5d.toByte(),
        0x1a.toByte(), 0xeb.toByte(), 0x08.toByte(), 0x47.toByte(),
        0x72.toByte(), 0xa3.toByte(), 0xba.toByte(), 0x9a.toByte(),
        0x4f.toByte(), 0x41.toByte(), 0x6a.toByte(), 0x5a.toByte()
    )

    private val keySpec = SecretKeySpec(KEY, "AES")
    private val rng = SecureRandom()

    /** Encrypts the first [length] bytes of [plain] into a self-contained packet. */
    fun encrypt(plain: ByteArray, length: Int): ByteArray {
        val iv = ByteArray(IV_LEN).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, iv))
        val ct = cipher.doFinal(plain, 0, length)
        return ByteArray(IV_LEN + ct.size).also {
            System.arraycopy(iv, 0, it, 0, IV_LEN)
            System.arraycopy(ct, 0, it, IV_LEN, ct.size)
        }
    }

    /** Decrypts the first [length] bytes of [packet], or returns null if it isn't valid. */
    fun decrypt(packet: ByteArray, length: Int): ByteArray? {
        if (length <= IV_LEN) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, packet, 0, IV_LEN))
            cipher.doFinal(packet, IV_LEN, length - IV_LEN)
        } catch (e: Exception) {
            Log.w(TAG, "decrypt failed: ${e.message}")
            null
        }
    }
}
