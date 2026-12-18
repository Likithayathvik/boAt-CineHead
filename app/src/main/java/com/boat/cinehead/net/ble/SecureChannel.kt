package com.boat.cinehead.net.ble

import android.util.Base64
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * App-level encryption of the BLE link, used instead of Android's Bluetooth pairing (some projector
 * firmware - E1 - advertises its public address flagged as random, so standard pairing always
 * fails its DHKey check). Shared with CineAgent (CineAgent/.../net/SecureChannel.kt - keep both
 * copies identical apart from the package line).
 *
 * Handshake, once per connection, in plain JSON lines:
 *   phone -> {"cmd":"HELLO","id":..,"pub":<P-256 public key, X.509, base64>,"nonce":<16 bytes>}
 *   agent -> {"id":..,"status":"SUCCESS","pub":..,"nonce":..}
 * Both sides compute ECDH, then HKDF-SHA256 (salt = phone nonce || agent nonce, info = label,
 * Key #1 and both public keys) -> one AES-256-GCM key per direction. From then on every line is
 *   {"enc":<base64(seq 8 bytes || ciphertext+tag)>}
 * where seq counts up from 1 per direction and doubles as the GCM nonce; a receiver accepts only
 * a seq higher than the last one, so nothing can be replayed. Fresh keys every connection.
 *
 * Like Bluetooth "Just Works" pairing this has no PIN, so it stops eavesdroppers and replays but
 * not an active man-in-the-middle; mixing in Key #1 means only genuine CineHead/CineAgent builds
 * derive the keys. Keys and plaintext are never logged.
 */
class SecureChannel private constructor(private val sendKey: SecretKeySpec, private val receiveKey: SecretKeySpec) {

    enum class Role { PHONE, AGENT }

    private var sendSeq = 0L
    private var lastReceivedSeq = 0L

    /** Encrypts one message; the result is the line to send (without its '\n'). */
    @Synchronized
    fun seal(plaintext: String): String {
        sendSeq++
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, sendKey, GCMParameterSpec(TAG_BITS, iv(sendSeq)))
        val plainBytes = plaintext.toByteArray(Charsets.UTF_8)
        val sealed = try { cipher.doFinal(plainBytes) } finally { plainBytes.fill(0) }
        val payload = ByteBuffer.allocate(8 + sealed.size).putLong(sendSeq).put(sealed).array()
        return JSONObject().put(FIELD, b64(payload)).toString()
    }

    /** Decrypts the "enc" value of a received line; null if it is forged, corrupt or replayed. */
    @Synchronized
    fun open(encoded: String): String? {
        val payload = runCatching { unb64(encoded) }.getOrNull() ?: return null
        if (payload.size < 8 + TAG_BITS / 8) return null
        val seq = ByteBuffer.wrap(payload, 0, 8).long
        if (seq <= lastReceivedSeq) return null
        val plain = runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, receiveKey, GCMParameterSpec(TAG_BITS, iv(seq)))
            cipher.doFinal(payload, 8, payload.size - 8)
        }.getOrNull() ?: return null
        lastReceivedSeq = seq
        // The plaintext may hold a Wi-Fi password or session key: wipe this copy at once. (The
        // returned String can't be wiped - the JVM keeps strings immutable - so callers just
        // drop it quickly.)
        return try { String(plain, Charsets.UTF_8) } finally { plain.fill(0) }
    }

    private fun iv(seq: Long): ByteArray = ByteBuffer.allocate(12).putInt(0).putLong(seq).array()

    /** One side's half of the handshake: its key pair and nonce. */
    class Handshake {
        val keyPair: KeyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), random)
        }.generateKeyPair()
        val nonce: ByteArray = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val publicKey: String get() = b64(keyPair.public.encoded)
        val nonceText: String get() = b64(nonce)
    }

    companion object {
        /** The JSON field that marks an encrypted line. */
        const val FIELD = "enc"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val NONCE_BYTES = 16
        private const val LABEL = "CineHead-BLE-v1"
        private val random = SecureRandom()

        /**
         * Completes the handshake for [role]: [mine] is this side's half, the peer's public key and
         * nonce come from its message. [sharedKey] is Key #1. Null if the peer's key is invalid.
         */
        fun establish(role: Role, mine: Handshake, peerPublicKey: String, peerNonce: String, sharedKey: String): SecureChannel? =
            runCatching {
                val peerKeyBytes = unb64(peerPublicKey)
                val peerNonceBytes = unb64(peerNonce)
                require(peerNonceBytes.size == NONCE_BYTES)
                val peerKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerKeyBytes))
                val secret = KeyAgreement.getInstance("ECDH").run {
                    init(mine.keyPair.private)
                    doPhase(peerKey, true)
                    generateSecret()
                }
                val phoneKey = if (role == Role.PHONE) mine.keyPair.public.encoded else peerKeyBytes
                val agentKey = if (role == Role.AGENT) mine.keyPair.public.encoded else peerKeyBytes
                val phoneNonce = if (role == Role.PHONE) mine.nonce else peerNonceBytes
                val agentNonce = if (role == Role.AGENT) mine.nonce else peerNonceBytes
                val info = (LABEL + "|" + sharedKey + "|").toByteArray(Charsets.UTF_8) + phoneKey + agentKey
                val okm = hkdf(secret, phoneNonce + agentNonce, info, 64)
                val phoneToAgent = SecretKeySpec(okm.copyOfRange(0, 32), "AES")
                val agentToPhone = SecretKeySpec(okm.copyOfRange(32, 64), "AES")
                if (role == Role.PHONE) SecureChannel(phoneToAgent, agentToPhone) else SecureChannel(agentToPhone, phoneToAgent)
            }.getOrNull()

        /** HKDF-SHA256 (RFC 5869). */
        private fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
            val prk = Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(salt, "HmacSHA256"))
                doFinal(ikm)
            }
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(prk, "HmacSHA256")) }
            val out = ByteArray(length)
            var previous = ByteArray(0)
            var offset = 0
            var counter = 1
            while (offset < length) {
                mac.update(previous)
                mac.update(info)
                mac.update(counter.toByte())
                previous = mac.doFinal()
                val n = minOf(previous.size, length - offset)
                System.arraycopy(previous, 0, out, offset, n)
                offset += n
                counter++
            }
            return out
        }

        private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
        private fun unb64(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)
    }
}
