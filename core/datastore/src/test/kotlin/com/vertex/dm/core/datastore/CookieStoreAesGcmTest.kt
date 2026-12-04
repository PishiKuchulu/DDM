package com.vertex.dm.core.datastore

import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * AUD-600: the cookie pipeline against REAL AES-GCM encryption.
 *
 * Correction to the spec's premise: EncryptedSecretStore is a concrete
 * Keystore-backed class, not an interface, so no alternate implementation
 * can be substituted for it. The closest achievable variant is a MockK
 * stand-in whose encrypt/decrypt delegate to a real (non-Keystore) AES-GCM
 * implementation defined here: the CookieStore pipeline is then proven
 * end-to-end through genuine encrypt-then-decrypt round-trips, and the
 * Keystore-backed store itself stays covered by the instrumented
 * EncryptedSecretStoreInstrumentedTest (unverifiable here: no device).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CookieStoreAesGcmTest {

    /** Real AES-256-GCM: random 12-byte IV, Base64(IV || ciphertext). */
    private class RealAesGcm {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        fun encrypt(plaintext: String): String {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val out = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            return Base64.getEncoder().encodeToString(iv + out)
        }

        fun decrypt(stored: String): String? = runCatching {
            val raw = Base64.getDecoder().decode(stored)
            val iv = raw.copyOfRange(0, 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.doFinal(raw, 12, raw.size - 12).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    private val aes = RealAesGcm()
    private val payload = MutableStateFlow<String?>(null)

    private fun cookieStore(): CookieStore {
        val secretStore = mockk<EncryptedSecretStore>().apply {
            every { encrypt(any()) } answers { aes.encrypt(firstArg()) }
            every { decrypt(any()) } answers { aes.decrypt(firstArg()) }
            every { isEncrypted(any()) } returns true
        }
        val settings = mockk<SettingsDataStore>().apply {
            every { cookiePayload() } returns payload
            io.mockk.coEvery { setCookiePayload(any()) } answers {
                payload.value = firstArg()
            }
        }
        return CookieStore(settings, secretStore)
    }

    private fun netscape(domain: String, name: String, value: String) =
        listOf(domain, "TRUE", "/", "FALSE", "2000000000", name, value).joinToString("\t")

    @Test fun `cookie import round trips through real aes-gcm`() = runTest {
        val store = cookieStore()
        assertThat(store.importNetscape(netscape("example.com", "session", "abc123"))).isEqualTo(1)
        // The persisted payload is ciphertext, never the cookie in clear.
        assertThat(payload.value).isNotNull()
        assertThat(payload.value!!).doesNotContain("abc123")
        assertThat(payload.value!!).doesNotContain("session")
        assertThat(store.cookieHeaderFor("https://example.com/file.zip")).isEqualTo("session=abc123")
        assertThat(store.count()).isEqualTo(1)
    }

    @Test fun `same plaintext encrypts differently each time`() = runTest {
        val store = cookieStore()
        store.importNetscape(netscape("example.com", "a", "1"))
        val first = payload.value!!
        store.importNetscape(netscape("other.com", "b", "2"))
        val second = payload.value!!
        assertThat(second).isNotEqualTo(first)
        assertThat(store.cookieHeaderFor("https://example.com/")).isEqualTo("a=1")
        assertThat(store.cookieHeaderFor("https://other.com/")).isEqualTo("b=2")
    }

    @Test fun `tampered ciphertext yields no cookies`() = runTest {
        val store = cookieStore()
        store.importNetscape(netscape("example.com", "session", "abc123"))
        val tampered = payload.value!!.dropLast(4) + "AAAA"
        payload.value = tampered
        assertThat(store.count()).isEqualTo(0)
        assertThat(store.cookieHeaderFor("https://example.com/")).isNull()
    }
}
