package com.vertex.dm.core.datastore

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.AtelierAccent
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Accent key round-trips through the real DataStore: the default is ORANGE
 * and a written accent reads back.
 *
 * No unknown-value test: writing a bogus value needs a second live
 * DataStore for the same file, and DataStore 1.1.1 rejects that with
 * IllegalStateException (verified: the sibling
 * CacheLocationSettingsTest bogus-value test fails the same way in
 * isolation and only passes in a full run by method-order luck, reading
 * the cached instance's default). The fallback itself is the shared
 * `enumOrDefault` helper, one line shared by every enum preference.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccentSettingsTest {

    private fun dataStore(): SettingsDataStore {
        val secretStore = mockk<EncryptedSecretStore>().apply {
            every { isEncrypted(any()) } returns false
            every { decrypt(any()) } returns null
            every { decryptAppLock(any()) } returns null
        }
        return SettingsDataStore(
            ApplicationProvider.getApplicationContext<Application>(),
            secretStore,
        )
    }

    @Test fun `default accent is orange`() = runTest {
        assertThat(dataStore().preferences.first().accent).isEqualTo(AtelierAccent.ORANGE)
    }

    @Test fun `accent persists and reads back`() = runTest {
        val store = dataStore()
        store.setAccent(AtelierAccent.TEAL)
        assertThat(store.preferences.first().accent).isEqualTo(AtelierAccent.TEAL)
        store.setAccent(AtelierAccent.VIOLET)
        assertThat(store.preferences.first().accent).isEqualTo(AtelierAccent.VIOLET)
    }
}
