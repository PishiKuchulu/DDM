package com.vertex.dm.feature.settings

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.FileRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.CookieStore
import com.vertex.dm.core.datastore.PinCredentialStore
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.storage.SafHelper
import com.vertex.dm.core.datastore.CacheLocationProvider
import com.vertex.dm.core.common.update.AppUpdateController
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * AUD-508/527 and Items 1 + 3: cookie import reads off the Main thread
 * and reports the imported count, DHT/upload-limit settings persist
 * exactly, and a failed import surfaces as an error event.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsViewModelTest {

    private val mainDispatcher = UnconfinedTestDispatcher()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        settings: SettingsRepository,
        cookieStore: CookieStore,
    ): SettingsViewModel {
        return SettingsViewModel(
            settings = settings,
            downloadsRepository = mockk(relaxed = true),
            fileRepository = mockk(relaxed = true),
            safHelper = mockk(relaxed = true),
            cookieStore = cookieStore,
            pinCredentialStore = mockk(relaxed = true),
            cacheLocation = mockk(relaxed = true),
            appContext = context,
            updateController = mockk(relaxed = true),
        )
    }

    private fun settings(): SettingsRepository {
        val prefs = MutableStateFlow(UserPreferences())
        return mockk<SettingsRepository>().apply {
            every { preferences } returns prefs
            coEvery { current() } answers { prefs.value }
        }
    }

    private val netscapeText = """
        # Netscape HTTP Cookie File
        .example.com	TRUE	/	FALSE	1893456000	session	abc123
        .example.com	TRUE	/	FALSE	1893456000	token	def456
        .other.com	TRUE	/	FALSE	1893456000	pref	xyz789
    """.trimIndent()

    @Test fun `importCookies reports the imported count`() = runTest {
        val uri = Uri.parse("content://test/cookies.txt")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(netscapeText.toByteArray()))
        val cookieStore = mockk<CookieStore>().apply {
            coEvery { importNetscape(any()) } returns 3
        }
        val vm = viewModel(settings(), cookieStore)
        vm.events.test {
            vm.importCookies(uri)
            assertThat(awaitItem()).isEqualTo(SettingsEvent.CookiesImported(3))
            cancelAndIgnoreRemainingEvents()
        }
        coVerify { cookieStore.importNetscape(netscapeText) }
    }

    @Test fun `importCookies reads the file off the Main thread`() = runTest {
        val uri = Uri.parse("content://test/cookies2.txt")
        val readThread = AtomicReference<String>()
        val trackingStream = object : InputStream() {
            private val delegate = ByteArrayInputStream(netscapeText.toByteArray())
            override fun read(): Int {
                readThread.set(Thread.currentThread().name)
                return delegate.read()
            }
        }
        shadowOf(context.contentResolver).registerInputStream(uri, trackingStream)
        val cookieStore = mockk<CookieStore>().apply {
            coEvery { importNetscape(any()) } returns 3
        }
        val vm = viewModel(settings(), cookieStore)
        vm.events.test {
            vm.importCookies(uri)
            assertThat(awaitItem()).isEqualTo(SettingsEvent.CookiesImported(3))
            cancelAndIgnoreRemainingEvents()
        }
        val thread = readThread.get()
        assertThat(thread).isNotNull()
        assertThat(thread).isNotEqualTo("main")
        assertThat(thread).isNotEqualTo(Thread.currentThread().name)
    }

    @Test fun `importCookies read failure emits Error`() = runTest {
        val uri = Uri.parse("content://test/cookies3.txt")
        val failingStream = object : InputStream() {
            override fun read(): Int = throw IOException("read boom")
        }
        shadowOf(context.contentResolver).registerInputStream(uri, failingStream)
        val cookieStore = mockk<CookieStore>()
        val vm = viewModel(settings(), cookieStore)
        vm.events.test {
            vm.importCookies(uri)
            assertThat(awaitItem())
                .isEqualTo(SettingsEvent.Error(com.vertex.dm.core.common.R.string.error_unknown))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `dht toggle persists false exactly`() = runTest {
        val s = settings()
        val vm = viewModel(s, mockk(relaxed = true))
        vm.setTorrentDhtEnabled(false)
        coVerify(timeout = 2_000) { s.setTorrentDhtEnabled(false) }
    }

    @Test fun `upload limit persists exactly 524288`() = runTest {
        val s = settings()
        val vm = viewModel(s, mockk(relaxed = true))
        vm.setTorrentUploadLimitBps(524288L)
        coVerify(timeout = 2_000) { s.setTorrentUploadLimitBps(524288L) }
    }

    @Test fun `upload limit zero is committed explicitly`() = runTest {
        val s = settings()
        val vm = viewModel(s, mockk(relaxed = true))
        vm.setTorrentUploadLimitBps(0L)
        coVerify(timeout = 2_000) { s.setTorrentUploadLimitBps(0L) }
    }
}
