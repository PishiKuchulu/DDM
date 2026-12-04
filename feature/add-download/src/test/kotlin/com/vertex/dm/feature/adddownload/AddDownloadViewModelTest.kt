package com.vertex.dm.feature.adddownload

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.domain.usecase.AddDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.AddTorrentFoundationUseCase
import com.vertex.dm.core.data.domain.usecase.ImportLinksUseCase
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.network.LinkProber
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

/**
 * AUD-508/533 and Item 4: submit failures surface as error events, the
 * start-immediately switch flows into the built request, and magnets go
 * through the typed magnet entry point (never the plain add path).
 */
class AddDownloadViewModelTest {

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        addDownload: AddDownloadUseCase = mockk(),
        addTorrent: AddTorrentFoundationUseCase = mockk(),
        control: DownloadControlUseCase = mockk(relaxed = true),
    ): AddDownloadViewModel {
        val settings = mockk<SettingsRepository>().apply {
            coEvery { current() } returns UserPreferences()
        }
        return AddDownloadViewModel(
            addDownload = addDownload,
            importLinks = mockk(relaxed = true),
            addTorrent = addTorrent,
            downloadRepository = mockk(relaxed = true),
            control = control,
            linkProber = mockk(relaxed = true),
            settings = settings,
            safHelper = mockk(relaxed = true),
        )
    }

    @Test fun `startImmediately defaults true`() = runTest {
        val vm = viewModel()
        assertThat(vm.uiState.value.startImmediately).isTrue()
    }

    @Test fun `startImmediately false flows to request autoStart false`() = runTest {
        val slot = slot<AddDownloadRequest>()
        val addDownload = mockk<AddDownloadUseCase>()
        coEvery { addDownload.invoke(capture(slot)) } returns AddDownloadUseCase.Result.Success(1L)
        val vm = viewModel(addDownload = addDownload)
        vm.onStartImmediatelyChange(false)
        vm.onUrlChange("https://example.com/file.bin")
        vm.submit()
        coVerify(timeout = 2_000) { addDownload.invoke(any()) }
        assertThat(slot.captured.autoStart).isFalse()
    }

    @Test fun `submitSingle throwing emits Error add_failed`() = runTest {
        val addDownload = mockk<AddDownloadUseCase>()
        coEvery { addDownload.invoke(any()) } throws RuntimeException("repo boom")
        val vm = viewModel(addDownload = addDownload)
        vm.events.test {
            vm.onUrlChange("https://example.com/file.bin")
            vm.submit()
            assertThat(awaitItem()).isEqualTo(AddDownloadEvent.Error(R.string.add_failed))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `magnet success resumes when startImmediately and emits DownloadAdded`() = runTest {
        val addTorrent = mockk<AddTorrentFoundationUseCase>().apply {
            coEvery { importMagnet(any(), any()) } returns
                AddTorrentFoundationUseCase.Result.MagnetSuccess(42L)
        }
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        val vm = viewModel(addTorrent = addTorrent, control = control)
        vm.events.test {
            vm.onUrlChange("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
            vm.submit()
            assertThat(awaitItem()).isEqualTo(AddDownloadEvent.DownloadAdded(1))
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(timeout = 2_000) { control.resume(42L) }
    }

    @Test fun `magnet success with startImmediately false leaves it paused`() = runTest {
        val addTorrent = mockk<AddTorrentFoundationUseCase>().apply {
            coEvery { importMagnet(any(), any()) } returns
                AddTorrentFoundationUseCase.Result.MagnetSuccess(42L)
        }
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        val vm = viewModel(addTorrent = addTorrent, control = control)
        vm.onStartImmediatelyChange(false)
        vm.events.test {
            vm.onUrlChange("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
            vm.submit()
            assertThat(awaitItem()).isEqualTo(AddDownloadEvent.DownloadAdded(1))
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 0) { control.resume(any()) }
    }

    @Test fun `magnet duplicate emits add_duplicate`() = runTest {
        val addTorrent = mockk<AddTorrentFoundationUseCase>().apply {
            coEvery { importMagnet(any(), any()) } returns
                AddTorrentFoundationUseCase.Result.Duplicate("already added")
        }
        val vm = viewModel(addTorrent = addTorrent)
        vm.events.test {
            vm.onUrlChange("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
            vm.submit()
            assertThat(awaitItem()).isEqualTo(AddDownloadEvent.Error(R.string.add_duplicate))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `magnet invalid emits add_invalid_url`() = runTest {
        val addTorrent = mockk<AddTorrentFoundationUseCase>().apply {
            coEvery { importMagnet(any(), any()) } returns
                AddTorrentFoundationUseCase.Result.Invalid("bad magnet")
        }
        val vm = viewModel(addTorrent = addTorrent)
        vm.events.test {
            vm.onUrlChange("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
            vm.submit()
            assertThat(awaitItem()).isEqualTo(AddDownloadEvent.Error(R.string.add_invalid_url))
            cancelAndIgnoreRemainingEvents()
        }
    }
}
