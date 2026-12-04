package com.vertex.dm.core.datastore

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-517: fresh-install defaults for the settings the 1.12.5 wave touched.
 * A device-protected storage context gives this class a pristine DataStore
 * file, so the assertions read true defaults instead of whatever other
 * test classes in this module wrote to the shared file.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsDataStoreDefaultsTest {

    private fun freshStore(): SettingsDataStore {
        val secretStore = mockk<EncryptedSecretStore>().apply {
            every { isEncrypted(any()) } returns false
            every { decrypt(any()) } returns null
            every { decryptAppLock(any()) } returns null
        }
        val context = ApplicationProvider.getApplicationContext<Application>()
            .createDeviceProtectedStorageContext()
        return SettingsDataStore(context, secretStore)
    }

    @Test fun `dynamic color defaults to true`() = runTest {
        assertThat(freshStore().preferences.first().useDynamicColor).isTrue()
    }

    @Test fun `torrent dht defaults to true and upload limit to zero`() = runTest {
        val prefs = freshStore().preferences.first()
        assertThat(prefs.torrentDhtEnabled).isTrue()
        assertThat(prefs.torrentUploadLimitBps).isEqualTo(0L)
    }
}
