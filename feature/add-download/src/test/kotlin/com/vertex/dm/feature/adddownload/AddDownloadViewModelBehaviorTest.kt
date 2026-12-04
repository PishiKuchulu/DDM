package com.vertex.dm.feature.adddownload

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.domain.usecase.AddTorrentFoundationUseCase
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.storage.SafHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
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
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Item 1: an oversized .torrent is rejected before import — by the
 * provider-reported size and by the capped streaming read — while a small
 * torrent is read off the Main thread and handed to importTorrent byte
 * exact. An oversized .txt pastes nothing and crashes nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AddDownloadViewModelBehaviorTest {

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `new download request defaults to queued not auto started`() {
        assertThat(AddDownloadRequest(url = "https://example.com/file.zip").autoStart).isFalse()
    }

    private fun viewModel(
        addTorrent: AddTorrentFoundationUseCase = mockk(),
        safHelper: SafHelper,
    ): AddDownloadViewModel {
        val settings = mockk<SettingsRepository>().apply {
            coEvery { current() } returns UserPreferences()
        }
        return AddDownloadViewModel(
            addDownload = mockk(relaxed = true),
            importLinks = mockk(relaxed = true),
            addTorrent = addTorrent,
            downloadRepository = mockk(relaxed = true),
            control = mockk(relaxed = true),
            linkProber = mockk(relaxed = true),
            settings = settings,
            safHelper = safHelper,
        )
    }

    private fun safHelperWith(resolver: ContentResolver): SafHelper =
        mockk<SafHelper>().apply {
            every { contentResolver() } returns resolver
        }

    @Test fun `oversized torrent rejected by reported size`() = runTest {
        val uri = Uri.parse("content://test/big.torrent")
        val pfd = mockk<ParcelFileDescriptor>().apply {
            every { statSize } returns 17L * 1024 * 1024
        }
        val resolver = mockk<ContentResolver>().apply {
            every { openFileDescriptor(uri, "r") } returns pfd
        }
        val addTorrent = mockk<AddTorrentFoundationUseCase>()
        val vm = viewModel(addTorrent, safHelperWith(resolver))
        vm.events.test {
            vm.onTorrentImported(uri)
            assertThat(awaitItem())
                .isEqualTo(AddDownloadEvent.Error(R.string.add_torrent_import_failed))
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 0) { addTorrent.importTorrent(any(), any(), any()) }
    }

    @Test fun `oversized torrent rejected by capped stream read`() = runTest {
        val uri = Uri.parse("content://test/big2.torrent")
        val resolver = mockk<ContentResolver>().apply {
            every { openFileDescriptor(uri, "r") } returns null
            every { openInputStream(uri) } returns ByteArrayInputStream(ByteArray(17 * 1024 * 1024))
        }
        val addTorrent = mockk<AddTorrentFoundationUseCase>()
        val vm = viewModel(addTorrent, safHelperWith(resolver))
        vm.events.test {
            vm.onTorrentImported(uri)
            assertThat(awaitItem())
                .isEqualTo(AddDownloadEvent.Error(R.string.add_torrent_import_failed))
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 0) { addTorrent.importTorrent(any(), any(), any()) }
    }

    @Test fun `small torrent read off Main and passed byte exact`() = runTest {
        val uri = Uri.parse("content://test/small.torrent")
        val bytes = "fake-torrent-bytes".toByteArray()
        val readThread = AtomicReference<String>()
        val trackingStream = object : InputStream() {
            private val delegate = ByteArrayInputStream(bytes)
            override fun read(): Int {
                readThread.set(Thread.currentThread().name)
                return delegate.read()
            }
        }
        val resolver = mockk<ContentResolver>().apply {
            every { openFileDescriptor(uri, "r") } returns null
            every { openInputStream(uri) } returns trackingStream
        }
        val slot = slot<ByteArray>()
        val addTorrent = mockk<AddTorrentFoundationUseCase>().apply {
            coEvery { importTorrent(capture(slot), any(), any()) } returns
                AddTorrentFoundationUseCase.Result.Duplicate("dup")
        }
        val vm = viewModel(addTorrent, safHelperWith(resolver))
        vm.onTorrentImported(uri)
        coVerify(timeout = 2_000) { addTorrent.importTorrent(any(), any(), any()) }
        assertThat(slot.captured).isEqualTo(bytes)
        val thread = readThread.get()
        assertThat(thread).isNotNull()
        assertThat(thread).isNotEqualTo("main")
        assertThat(thread).isNotEqualTo(Thread.currentThread().name)
    }

    @Test fun `oversized txt pastes nothing and does not crash`() = runTest {
        val uri = Uri.parse("content://test/big.txt")
        val resolver = mockk<ContentResolver>().apply {
            every { openFileDescriptor(uri, "r") } returns null
            every { openInputStream(uri) } returns ByteArrayInputStream(ByteArray(17 * 1024 * 1024))
        }
        val vm = viewModel(safHelper = safHelperWith(resolver))
        vm.onTxtImported(uri)
        // The capped read rejects the file; no URL is pasted, no event fires.
        assertThat(vm.uiState.value.url).isEmpty()
    }
}
