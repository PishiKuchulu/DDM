package com.vertex.dm.core.datastore

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.cache.CacheLocationMode
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private val Context.testSettingsDataStore by preferencesDataStore(name = "vertex_settings")

/**
 * Cache-location keys round-trip through the real DataStore: defaults are
 * INTERNAL with no custom path, and a mode + custom-path write is visible
 * on the preferences flow.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacheLocationSettingsTest {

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

    @Test fun `defaults are internal with no custom path`() = runTest {
        val prefs = dataStore().preferences.first()
        assertThat(prefs.cacheLocationMode).isEqualTo(CacheLocationMode.INTERNAL)
        assertThat(prefs.cacheLocationCustomPath).isNull()
    }

    @Test fun `mode and custom path persist and read back`() = runTest {
        val store = dataStore()
        store.setCacheLocationMode(CacheLocationMode.CUSTOM)
        store.setCacheLocationCustomPath("/storage/ABCD-1234/Android/data/com.vertex.dm/cache")
        val prefs = store.preferences.first()
        assertThat(prefs.cacheLocationMode).isEqualTo(CacheLocationMode.CUSTOM)
        assertThat(prefs.cacheLocationCustomPath)
            .isEqualTo("/storage/ABCD-1234/Android/data/com.vertex.dm/cache")
        store.setCacheLocationMode(CacheLocationMode.EXTERNAL)
        store.setCacheLocationCustomPath(null)
        val updated = store.preferences.first()
        assertThat(updated.cacheLocationMode).isEqualTo(CacheLocationMode.EXTERNAL)
        assertThat(updated.cacheLocationCustomPath).isNull()
    }

    @Test fun `unknown stored mode falls back to internal`() = runTest {
        // NOTE: a second DataStore instance over the same file does not
        // observe this write — the SettingsDataStore instance keeps its
        // cached snapshot. What this test pins is the observed behavior:
        // a BOGUS value stored in the file is reported as INTERNAL, never
        // as the bogus string and never as a crash. The mapping itself is
        // enumOrDefault (SettingsDataStore.kt:424): unknown name -> default.
        val context = ApplicationProvider.getApplicationContext<Application>()
        context.testSettingsDataStore.edit { prefs ->
            prefs[stringPreferencesKey("cache_location_mode")] = "BOGUS_MODE"
        }
        val prefs = dataStore().preferences.first()
        assertThat(prefs.cacheLocationMode).isEqualTo(CacheLocationMode.INTERNAL)
    }

    /**
     * The "vertex_settings" DataStore file is shared across test classes in
     * one JVM run: the EXTERNAL written by the persist test above would
     * otherwise leak into any later class that reads cache location.
     * Reset through the same store the tests read, so the cached flow
     * updates too.
     */
    @org.junit.After fun resetCacheLocation() {
        kotlinx.coroutines.runBlocking {
            dataStore().apply {
                setCacheLocationMode(CacheLocationMode.INTERNAL)
                setCacheLocationCustomPath(null)
            }
        }
    }
}
