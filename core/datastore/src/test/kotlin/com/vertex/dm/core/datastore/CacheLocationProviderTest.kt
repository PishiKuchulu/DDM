package com.vertex.dm.core.datastore

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.cache.CacheLocationMode
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-577: the provider must return the stored CUSTOM setting on the first
 * read from a background thread, not the INTERNAL default the async
 * collector had not delivered yet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacheLocationProviderTest {

    private fun store(): SettingsDataStore {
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

    @Test fun `setting returns stored custom value on first background read`() = runTest {
        val dataStore = store()
        dataStore.setCacheLocationMode(CacheLocationMode.CUSTOM)
        dataStore.setCacheLocationCustomPath("/storage/TEST-1234/cache")
        val provider = CacheLocationProvider(
            dataStore,
            ApplicationProvider.getApplicationContext<Application>(),
        )
        val setting = withContext(Dispatchers.IO) { provider.setting() }
        assertThat(setting.mode).isEqualTo(CacheLocationMode.CUSTOM)
        assertThat(setting.customPath).isEqualTo("/storage/TEST-1234/cache")
    }

    /**
     * The "vertex_settings" DataStore file is shared across test classes in
     * one JVM run: without this reset, the CUSTOM written here leaks into
     * CacheLocationSettingsTest's "defaults are internal" test (observed
     * 2026-12-03: expected INTERNAL, got CUSTOM, in the full-module run
     * only — the class passes in isolation).
     */
    @org.junit.After fun resetCacheLocation() {
        kotlinx.coroutines.runBlocking {
            store().apply {
                setCacheLocationMode(CacheLocationMode.INTERNAL)
                setCacheLocationCustomPath(null)
            }
        }
    }
}
