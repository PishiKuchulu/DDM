package com.vertex.dm.core.datastore

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase C1 credential verification: the PIN itself is never derivable from
 * persisted data; verification is salted and constant-time compared.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PinCredentialStoreTest {

    private val store = PinCredentialStore()

    @Test fun `created verifier round-trips for the correct pin`() {
        val record = store.createVerifier("123456")
        assertTrue(store.verify("123456", record))
    }

    @Test fun `wrong pin is rejected`() {
        val record = store.createVerifier("123456")
        assertFalse(store.verify("1235", record))
        assertFalse(store.verify("0000", record))
        assertFalse(store.verify("", record))
    }

    @Test fun `similar pins are rejected`() {
        val record = store.createVerifier("901234")
        assertFalse(store.verify("9013", record))
        assertFalse(store.verify("9021", record))
    }

    @Test fun `each creation uses a fresh salt`() {
        val a = store.createVerifier("123456")
        val b = store.createVerifier("123456")
        assertNotEquals("salts must be unique per creation", a.salt, b.salt)
        assertNotEquals("verifiers must differ across salts", a.verifier, b.verifier)
        // Both records still verify against the same PIN.
        assertTrue(store.verify("123456", a))
        assertTrue(store.verify("123456", b))
    }

    @Test fun `verifier never contains the pin`() {
        val record = store.createVerifier("135790")
        assertFalse(record.salt.contains("135790"))
        assertFalse(record.verifier.contains("135790"))
    }

    @Test fun `pin length is enforced`() {
        listOf("", "1", "12", "123").forEach { pin ->
            try {
                store.createVerifier(pin)
                throw AssertionError("PIN of length ${pin.length} must be rejected")
            } catch (e: IllegalArgumentException) {
                // expected
            }
        }
        listOf("123456", "123456", "123456789012").forEach { pin ->
            store.createVerifier(pin) // must not throw
        }
        try {
            store.createVerifier("1234567890123")
            throw AssertionError("13-digit PIN must be rejected")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test fun `corrupted record fails closed instead of crashing`() {
        val bogus = PinRecord(salt = "not-base64!!!", verifier = "also-not-base64")
        assertFalse(store.verify("123456", bogus))
        val blank = PinRecord(salt = "", verifier = "")
        assertFalse(store.verify("123456", blank))
    }
}
