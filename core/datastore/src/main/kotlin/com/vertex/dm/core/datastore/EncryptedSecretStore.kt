package com.vertex.dm.core.datastore

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Small Android Keystore-backed secret store for values that must survive app
 * restarts but must never be persisted as plaintext.
 *
 * The key is non-exportable and intentionally not user-authentication-bound: a
 * download manager must be able to authenticate to a proxy from a background
 * service without showing a biometric/PIN prompt. If the Keystore key is lost
 * (for example after an uninstall/restore boundary), the encrypted value is
 * treated as unavailable rather than falling back to plaintext.
 */
@Singleton
class EncryptedSecretStore @Inject constructor(
) {

    fun encrypt(plaintext: String): String = encryptWithAlias(plaintext, PROXY_KEY_ALIAS)

    fun encryptAppLock(plaintext: String): String = encryptWithAlias(plaintext, APP_LOCK_KEY_ALIAS)

    fun decryptAppLock(stored: String): String? = decryptWithAlias(stored, APP_LOCK_KEY_ALIAS)

    private fun encryptWithAlias(plaintext: String, alias: String): String {
        require(plaintext.isNotEmpty()) { "Secret must not be empty" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val key = getOrCreateKey(alias)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val payload = ByteBuffer.allocate(IV_SIZE + ciphertext.size)
            .put(cipher.iv)
            .put(ciphertext)
            .array()
        return PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    fun decrypt(stored: String): String? = decryptWithAlias(stored, PROXY_KEY_ALIAS)

    private fun decryptWithAlias(stored: String, alias: String): String? {
        if (!stored.startsWith(PREFIX)) return null
        return runCatching {
            val key = getExistingKey(alias) ?: return@runCatching null
            val payload = Base64.decode(stored.removePrefix(PREFIX), Base64.DEFAULT)
            require(payload.size > IV_SIZE) { "Invalid encrypted secret payload" }
            val iv = payload.copyOfRange(0, IV_SIZE)
            val ciphertext = payload.copyOfRange(IV_SIZE, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

    private fun getExistingKey(alias: String): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(alias, null) as? SecretKey
    }

    @Synchronized
    private fun getOrCreateKey(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val PROXY_KEY_ALIAS = "vertex.proxy.credentials.v1"
        const val APP_LOCK_KEY_ALIAS = "vertex.app_lock.credentials.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val IV_SIZE = 12
        const val PREFIX = "enc:v1:"
    }
}
