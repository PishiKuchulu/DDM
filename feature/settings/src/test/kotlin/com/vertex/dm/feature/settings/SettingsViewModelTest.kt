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
import com.vertex.dm.core.common.cache.CacheMaintenance
import com.vertex.dm.core.datastore.CacheLocationProvider
import com.vertex.dm.core.common.update.AppUpdateController
import com.vertex.dm.core.storage.PartStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.Runs
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
        downloadsRepository: DownloadRepository = mockk(relaxed = true),
        partStore: com.vertex.dm.core.storage.PartStore = mockk(relaxed = true),
    ): SettingsViewModel {
        return SettingsViewModel(
            settings = settings,
            downloadsRepository = downloadsRepository,
            fileRepository = mockk(relaxed = true),
            safHelper = mockk(relaxed = true),
            cookieStore = cookieStore,
            pinCredentialStore = mockk(relaxed = true),
            cacheLocation = mockk(relaxed = true),
            partStore = partStore,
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

    @Test fun `selectCustomCacheFolder persists uri and migrates idle direct entries`() = runTest {
        val s = settings()
        coEvery { s.setCacheLocationCustomFolderUri(any()) } just Runs
        val partStore = mockk<PartStore>().apply {
            every { isSafFallbackActive() } returns false
            every { totalSizeBytes() } returns 0L
            every { migrateIdleDirectEntries(any(), any(), true) } returns
                CacheMaintenance.MoveOutcome(2, 0, emptyList())
        }
        val downloads = mockk<DownloadRepository>().apply {
            every { observeDownloads() } returns flowOf(emptyList())
        }
        val vm = viewModel(
            s,
            mockk(relaxed = true),
            downloadsRepository = downloads,
            partStore = partStore,
        )
        val uri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMyCache")
        vm.events.test {
            vm.selectCustomCacheFolder(uri)
            assertThat(awaitItem()).isInstanceOf(SettingsEvent.CacheNotice::class.java)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify { s.setCacheLocationCustomFolderUri(uri.toString()) }
        verify { partStore.migrateIdleDirectEntries(any(), any(), true) }
    }

    @Test fun `selectCustomCacheFolder rejects an unreachable folder`() = runTest {
        val s = settings()
        coEvery { s.setCacheLocationCustomFolderUri(any()) } just Runs
        coEvery { s.setCacheLocationCustomFolderUri(null) } just Runs
        val partStore = mockk<PartStore>().apply {
            every { isSafFallbackActive() } returns true
        }
        val downloads = mockk<DownloadRepository>().apply {
            every { observeDownloads() } returns flowOf(emptyList())
        }
        val vm = viewModel(
            s,
            mockk(relaxed = true),
            downloadsRepository = downloads,
            partStore = partStore,
        )
        val uri = Uri.parse("content://dead/folder")
        vm.events.test {
            vm.selectCustomCacheFolder(uri)
            assertThat(awaitItem())
                .isEqualTo(SettingsEvent.Error(R.string.settings_cache_folder_failed))
            cancelAndIgnoreRemainingEvents()
        }
        coVerify { s.setCacheLocationCustomFolderUri(uri.toString()) }
        coVerify { s.setCacheLocationCustomFolderUri(null) }
        verify(exactly = 0) { partStore.migrateIdleDirectEntries(any(), any(), any()) }
    }

    @Test fun `clearCustomCacheFolder clears the uri and migrates back`() = runTest {
        val s = settings()
        coEvery { s.setCacheLocationCustomFolderUri(null) } just Runs
        val partStore = mockk<PartStore>().apply {
            every { isSafFallbackActive() } returns false
            every { totalSizeBytes() } returns 0L
            every { migrateIdleDirectEntries(any(), any(), false) } returns
                CacheMaintenance.MoveOutcome(1, 0, emptyList())
        }
        val downloads = mockk<DownloadRepository>().apply {
            every { observeDownloads() } returns flowOf(emptyList())
        }
        val vm = viewModel(
            s,
            mockk(relaxed = true),
            downloadsRepository = downloads,
            partStore = partStore,
        )
        vm.events.test {
            vm.clearCustomCacheFolder()
            assertThat(awaitItem()).isInstanceOf(SettingsEvent.CacheNotice::class.java)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify { s.setCacheLocationCustomFolderUri(null) }
        verify { partStore.migrateIdleDirectEntries(any(), any(), false) }
    }

    @Test fun `refreshCacheSize counts SAF parts`() = runTest {
        val partStore = mockk<PartStore>(relaxed = true).apply {
            every { totalSizeBytes() } returns 1_234L
        }
        val vm = viewModel(settings(), mockk(relaxed = true), partStore = partStore)
        vm.cacheSizeBytes.test {
            assertThat(awaitItem()).isEqualTo(0L)
            vm.refreshCacheSize()
            assertThat(awaitItem()).isEqualTo(1_234L)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `cacheInfo exposes the picked folder`() = runTest {
        val prefsFlow = MutableStateFlow(
            UserPreferences(
                cacheLocationCustomFolderUri =
                    "content://com.android.externalstorage.documents/tree/primary%3AMyCache",
            ),
        )
        val s = mockk<SettingsRepository>().apply {
            every { preferences } returns prefsFlow
            coEvery { current() } answers { prefsFlow.value }
        }
        val vm = viewModel(s, mockk(relaxed = true))
        // first {} — not skipItems(1): under the Unconfined Main dispatcher
        // the sharing coroutine can update the StateFlow before Turbine sees
        // the initial value, so the mapped value may be the only emission.
        val info = vm.cacheInfo.first { it.customFolderUri != null }
        assertThat(info.customFolderUri).isEqualTo(
            "content://com.android.externalstorage.documents/tree/primary%3AMyCache",
        )
        assertThat(info.customFolderDisplayName).isEqualTo("MyCache")
    }

    @Test fun `cacheFolderDisplayName decodes the tree path`() {
        assertThat(
            cacheFolderDisplayName(
                "content://com.android.externalstorage.documents/tree/primary%3ADownloads%2FMyCache",
            ),
        ).isEqualTo("Downloads/MyCache")
        assertThat(cacheFolderDisplayName("content://x/tree/primary%3ADCIM")).isEqualTo("DCIM")
        assertThat(cacheFolderDisplayName(null)).isNull()
    }
}
