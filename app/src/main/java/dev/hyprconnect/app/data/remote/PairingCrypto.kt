package dev.hyprconnect.app.data.remote

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Commit-then-reveal key check used while pairing. Must match the daemon's
 * `internal/pairing/sas.go`, which documents the exchange.
 *
 * The code is always computed here from the certificate this phone actually
 * saw. A code sent by the other side would prove nothing.
 */
object PairingCrypto {
    const val PROTOCOL_VERSION = 2
    private const val NONCE_SIZE = 32
    private const val COMMIT_LABEL = "hyprconnect/pair/v2/commit"
    private const val SAS_LABEL = "hyprconnect/pair/v2/sas"

    fun newNonce(): ByteArray = ByteArray(NONCE_SIZE).also { SecureRandom().nextBytes(it) }

    fun commitment(nonce: ByteArray): ByteArray = sha256(COMMIT_LABEL.toByteArray(), nonce)

    fun fingerprint(certificate: ByteArray): ByteArray = sha256(certificate)

    fun verificationCode(
        phoneFingerprint: ByteArray,
        desktopFingerprint: ByteArray,
        phoneNonce: ByteArray,
        desktopNonce: ByteArray
    ): String {
        val digest = sha256(
            SAS_LABEL.toByteArray(), phoneFingerprint, desktopFingerprint, phoneNonce, desktopNonce
        )
        val number = BigInteger(1, digest.copyOf(8)).mod(BigInteger.valueOf(1_000_000)).toInt()
        return number.toString().padStart(6, '0')
    }

    fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    /** Decodes a 32-byte hex value, or returns null if it is anything else. */
    fun parseNonce(hex: String?): ByteArray? {
        if (hex == null || hex.length != NONCE_SIZE * 2) return null
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return ByteArray(NONCE_SIZE) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    private fun sha256(vararg parts: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").run {
            parts.forEach(::update)
            digest()
        }
}
