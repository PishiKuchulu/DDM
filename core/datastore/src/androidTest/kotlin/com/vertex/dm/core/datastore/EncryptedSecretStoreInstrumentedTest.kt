package com.vertex.dm.core.datastore

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EncryptedSecretStoreInstrumentedTest {

    private val store = EncryptedSecretStore()

    @Test
    fun proxy_secret_is_encrypted_and_round_trips() {
        val secret = "test-proxy-password-123"

        val encrypted = store.encrypt(secret)

        assertThat(encrypted).startsWith("enc:v1:")
        assertThat(encrypted).doesNotContain(secret)
        assertThat(store.isEncrypted(encrypted)).isTrue()
        assertThat(store.decrypt(encrypted)).isEqualTo(secret)
    }

    @Test
    fun same_proxy_secret_uses_a_fresh_iv() {
        val secret = "test-proxy-password-123"

        val first = store.encrypt(secret)
        val second = store.encrypt(secret)

        assertThat(first).isNotEqualTo(second)
        assertThat(store.decrypt(first)).isEqualTo(secret)
        assertThat(store.decrypt(second)).isEqualTo(secret)
    }

    @Test
    fun tampered_ciphertext_fails_closed() {
        val encrypted = store.encrypt("test-proxy-password-123")
        val last = encrypted.last()
        val replacement = if (last == 'A') 'B' else 'A'
        val tampered = encrypted.dropLast(1) + replacement

        assertThat(store.decrypt(tampered)).isNull()
    }
}
