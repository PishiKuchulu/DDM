package com.vertex.dm.core.datastore

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-569, RT-03: the PIN lockout budget is persisted in DataStore, so
 * killing the app does not reset it. Backoff doubles per lockout
 * (30s, 60s, ...) from the production call site (MainActivity:
 * maxAttempts=5, base=30s, max=300s).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PinLockoutTest {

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

    @Before
    fun reset() = runTest {
        store().clearAppLockLockout()
    }

    private suspend fun prefs() = store().preferences.first()

    @Test fun `failed attempts persist across provider recreation`() = runTest {
        val first = store()
        repeat(4) { first.recordFailedPinAttempt(5, 30L, 300L) }
        // A fresh provider (same process, new instance) reads the same
        // persisted budget: the count survived the "restart".
        val recreated = store()
        assertThat(recreated.preferences.first().appLockFailedAttempts).isEqualTo(4)
        assertThat(recreated.preferences.first().appLockLockoutUntilMs).isEqualTo(0L)
    }

    @Test fun `fifth failure sets a thirty second lockout and resets attempts`() = runTest {
        val s = store()
        val before = System.currentTimeMillis()
        repeat(4) { s.recordFailedPinAttempt(5, 30L, 300L) }
        val deadline = s.recordFailedPinAttempt(5, 30L, 300L)
        val after = System.currentTimeMillis()
        assertThat(deadline).isAtLeast(before + 30_000L)
        assertThat(deadline).isAtMost(after + 30_000L)
        val p = prefs()
        assertThat(p.appLockFailedAttempts).isEqualTo(0)
        assertThat(p.appLockLockoutCount).isEqualTo(1)
        assertThat(p.appLockLockoutUntilMs).isEqualTo(deadline)
    }

    @Test fun `second lockout doubles to sixty seconds`() = runTest {
        val s = store()
        repeat(5) { s.recordFailedPinAttempt(5, 30L, 300L) }
        val before = System.currentTimeMillis()
        repeat(5) { s.recordFailedPinAttempt(5, 30L, 300L) }
        val after = System.currentTimeMillis()
        val p = prefs()
        assertThat(p.appLockLockoutCount).isEqualTo(2)
        assertThat(p.appLockFailedAttempts).isEqualTo(0)
        assertThat(p.appLockLockoutUntilMs).isAtLeast(before + 60_000L)
        assertThat(p.appLockLockoutUntilMs).isAtMost(after + 60_000L)
    }

    @Test fun `successful unlock clears the lockout budget`() = runTest {
        val s = store()
        s.setAppLockLockoutState(failedAttempts = 3, lockoutCount = 1, lockoutUntilMs = System.currentTimeMillis() + 30_000L)
        s.clearAppLockLockout()
        val p = prefs()
        assertThat(p.appLockFailedAttempts).isEqualTo(0)
        assertThat(p.appLockLockoutCount).isEqualTo(0)
        assertThat(p.appLockLockoutUntilMs).isEqualTo(0L)
    }

    @Test fun `ten concurrent failures lose no increment`() = runTest {
        val s = store()
        coroutineScope {
            (1..10).map {
                async { s.recordFailedPinAttempt(5, 30L, 300L) }
            }.awaitAll()
        }
        // 10 sequential increments: lockouts fire at the 5th and the 10th,
        // so the count ends at 2 lockouts with 0 pending attempts. Any lost
        // increment would show up as a smaller lockout count.
        val p = prefs()
        assertThat(p.appLockLockoutCount).isEqualTo(2)
        assertThat(p.appLockFailedAttempts).isEqualTo(0)
        assertThat(p.appLockLockoutUntilMs).isGreaterThan(System.currentTimeMillis())
    }
}
