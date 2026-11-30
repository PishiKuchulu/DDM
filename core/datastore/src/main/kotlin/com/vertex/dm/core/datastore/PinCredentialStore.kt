package com.vertex.dm.core.datastore

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/** Salted PIN verifier. Only the derived verifier and salt are persisted, never the PIN. */
@Singleton
class PinCredentialStore @Inject constructor() {
    fun createVerifier(pin: String): PinRecord {
        require(pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH)
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        return PinRecord(
            salt = Base64.encodeToString(salt, Base64.NO_WRAP),
            verifier = derive(pin, salt),
        )
    }

    fun verify(pin: String, record: PinRecord): Boolean = runCatching {
        MessageDigest.isEqual(
            derive(pin, Base64.decode(record.salt, Base64.DEFAULT)).toByteArray(Charsets.UTF_8),
            record.verifier.toByteArray(Charsets.UTF_8),
        )
    }.getOrDefault(false)

    private fun derive(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return try {
            val bytes = SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        const val MIN_PIN_LENGTH = 6
        const val MAX_PIN_LENGTH = 12
        private const val SALT_BYTES = 16
        private const val ITERATIONS = 120_000
        private const val KEY_BITS = 256
        private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    }
}

data class PinRecord(val salt: String, val verifier: String)
