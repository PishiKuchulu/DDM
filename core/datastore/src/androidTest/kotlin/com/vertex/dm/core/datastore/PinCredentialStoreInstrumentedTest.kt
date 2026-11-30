package com.vertex.dm.core.datastore

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinCredentialStoreInstrumentedTest {
    private val store = PinCredentialStore()

    @Test fun verifierDoesNotContainPlaintextAndVerifiesCorrectPin() {
        val record = store.createVerifier("482600")
        assertFalse(record.verifier.contains("482600"))
        assertTrue(store.verify("482600", record))
        assertFalse(store.verify("4827", record))
    }

    @Test fun samePinGetsDifferentSaltAndVerifier() {
        val a = store.createVerifier("482600")
        val b = store.createVerifier("482600")
        assertNotEquals(a.salt, b.salt)
        assertNotEquals(a.verifier, b.verifier)
    }
}
