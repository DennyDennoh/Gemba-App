package com.example.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic helper for hashing 4-digit PINs and one-time activation/reset codes
 * using salted PBKDF2-HMAC-SHA256. Plaintext PINs and codes are never persisted.
 */
object PinHasher {
    private const val ITERATIONS = 12_000
    private const val KEY_LENGTH_BITS = 256
    private val random = SecureRandom()

    fun generateSaltHex(): String {
        val salt = ByteArray(16)
        random.nextBytes(salt)
        return salt.toHex()
    }

    fun hashSecret(secret: String, saltHex: String): String {
        val spec = PBEKeySpec(
            secret.toCharArray(),
            saltHex.hexToBytes(),
            ITERATIONS,
            KEY_LENGTH_BITS,
        )
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded.toHex()
    }

    fun verifySecret(secret: String, saltHex: String, expectedHashHex: String): Boolean {
        val computed = hashSecret(secret, saltHex).hexToBytes()
        val expected = expectedHashHex.hexToBytes()
        return MessageDigest.isEqual(computed, expected)
    }

    /** Generates a 6-digit human-friendly one-time code for verbal/phone sharing. */
    fun generateOneTimeCode(): String {
        val num = 100_000 + random.nextInt(900_000)
        return num.toString()
    }

    /** Maps a unique staff number to an internal placeholder identity without collecting email. */
    fun toInternalIdentity(staffNumber: String): String {
        return "${staffNumber.trim().lowercase()}@staff.gemba.kengen.internal"
    }

    /** Staff numbers must contain both letters and numbers (3..16 chars). */
    fun isValidStaffNumber(raw: String): Boolean {
        val clean = raw.trim()
        return Regex("^(?=.*[A-Za-z])(?=.*\\d)[A-Za-z0-9]{3,16}$").matches(clean)
    }

    fun normalizeStaffNumber(raw: String): String = raw.trim().uppercase()

    fun isValidPin(raw: String): Boolean = Regex("^\\d{4}$").matches(raw)

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray {
        val len = length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(this[i], 16) shl 4) +
                Character.digit(this[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }
}
