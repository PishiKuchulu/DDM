package com.vertex.dm.feature.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.domain.usecase.RemoveDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.VerifyChecksumUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.TorrentRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * AUD-508/545/547/556 and Item 2: control failures surface as error
 * events, checksum verification maps three ways, open failures map to
 * OpenFailed, and tracker removal delegates to the control use case with
 * TrackerInvalid on failure.
 */
class DownloadDetailsViewModelTest {

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun download(id: Long) = Download(
        id = id,
        url = "https://example.com/$id.bin",
        kind = DownloadKind.DIRECT,
        fileName = "$id.bin",
        displayName = "$id.bin",
        mimeType = "application/octet-stream",
        category = DownloadCategory.DOCUMENT,
        status = DownloadStatus.COMPLETED,
        priority = DownloadPriority.NORMAL,
        queueOrder = 0L,
        totalBytes = 100,
        downloadedBytes = 100,
        speedBps = 0,
        createdAt = 1_700_000_000,
        startedAt = null,
        completedAt = 1_700_000_100,
        lastError = null,
        errorLog = null,
        retryCount = 0,
        maxRetries = 3,
        connectionCount = 4,
        finalFileUri = null,
        saveLocationUri = null,
        checksumAlgorithm = "SHA-256",
        expectedChecksum = "deadbeef",
        actualChecksum = null,
        chunks = emptyList(),
        speedSamples = emptyList(),
        requiresCharging = false,
        requiresUnmeteredNetwork = false,
        networkPolicy = NetworkPolicy.ANY,
        supportsResume = true,
        eTag = null,
        userAgent = null,
        referrer = null,
    )

    private fun viewModel(
        control: DownloadControlUseCase = mockk(relaxed = true),
        verify: VerifyChecksumUseCase = mockk(),
    ): DownloadDetailsViewModel {
        val observe = mockk<ObserveDownloadsUseCase>().apply {
            every { byId(5L) } returns flowOf(download(5L))
        }
        val repository = mockk<DownloadRepository>().apply {
            every { observeSeedSnapshot(5L) } returns flowOf(null)
        }
        val torrentRepository = mockk<TorrentRepository>().apply {
            every { observeTorrentMetadata(5L) } returns flowOf(null)
        }
        return DownloadDetailsViewModel(
            savedStateHandle = SavedStateHandle(mapOf("downloadId" to 5L)),
            observeDownloads = observe,
            control = control,
            remove = mockk(relaxed = true),
            verify = verify,
            repository = repository,
            torrentRepository = torrentRepository,
        )
    }

    @Test fun `cancel throwing emits Error instead of dying`() = runTest {
        val control = mockk<DownloadControlUseCase>().apply {
            coEvery { cancel(any()) } throws RuntimeException("engine boom")
        }
        val vm = viewModel(control = control)
        vm.events.test {
            vm.cancel()
            assertThat(awaitItem())
                .isEqualTo(DetailsEvent.Error(com.vertex.dm.core.common.R.string.error_unknown))
            cancelAndIgnoreRemainingEvents()
        }
        // The ViewModel init launches a 1.5 s polling ticker in
        // viewModelScope; without cancelling it runTest never goes idle and
        // the worker hangs (same trap as Home/FilesViewModelTest).
        vm.viewModelScope.cancel()
    }

    @Test fun `verifyChecksum mismatch maps to ChecksumVerified Mismatch`() = runTest {
        val verify = mockk<VerifyChecksumUseCase>()
        coEvery { verify.invoke(5L, "SHA-256", "deadbeef") } returns
            VerifyChecksumUseCase.Result.Mismatch("01234567")
        val vm = viewModel(verify = verify)
        vm.events.test {
            vm.verifyChecksum("SHA-256", "deadbeef")
            assertThat(awaitItem()).isEqualTo(
                DetailsEvent.ChecksumVerified(VerifyChecksumUseCase.Result.Mismatch("01234567")),
            )
            cancelAndIgnoreRemainingEvents()
        }
        // The ViewModel init launches a 1.5 s polling ticker in
        // viewModelScope; without cancelling it runTest never goes idle and
        // the worker hangs (same trap as Home/FilesViewModelTest).
        vm.viewModelScope.cancel()
    }

    @Test fun `verifyChecksum unavailable file maps to FileUnavailable`() = runTest {
        val verify = mockk<VerifyChecksumUseCase>()
        coEvery { verify.invoke(5L, "SHA-256", "deadbeef") } returns
            VerifyChecksumUseCase.Result.FileUnavailable
        val vm = viewModel(verify = verify)
        vm.events.test {
            vm.verifyChecksum("SHA-256", "deadbeef")
            assertThat(awaitItem()).isEqualTo(
                DetailsEvent.ChecksumVerified(VerifyChecksumUseCase.Result.FileUnavailable),
            )
            cancelAndIgnoreRemainingEvents()
        }
        // The ViewModel init launches a 1.5 s polling ticker in
        // viewModelScope; without cancelling it runTest never goes idle and
        // the worker hangs (same trap as Home/FilesViewModelTest).
        vm.viewModelScope.cancel()
    }

    @Test fun `openFailed emits OpenFailed with the message res`() = runTest {
        val vm = viewModel()
        vm.events.test {
            vm.openFailed(123)
            assertThat(awaitItem()).isEqualTo(DetailsEvent.OpenFailed(123))
            cancelAndIgnoreRemainingEvents()
        }
        // The ViewModel init launches a 1.5 s polling ticker in
        // viewModelScope; without cancelling it runTest never goes idle and
        // the worker hangs (same trap as Home/FilesViewModelTest).
        vm.viewModelScope.cancel()
    }

    @Test fun `removeTracker delegates and failure emits TrackerInvalid`() = runTest {
        val control = mockk<DownloadControlUseCase>().apply {
            coEvery { removeTorrentTracker(5L, "udp://tracker.example.com:1337/announce") } returns
                Result.failure(RuntimeException("nope"))
        }
        val vm = viewModel(control = control)
        vm.events.test {
            vm.removeTracker("udp://tracker.example.com:1337/announce")
            assertThat(awaitItem()).isEqualTo(DetailsEvent.TrackerInvalid)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify { control.removeTorrentTracker(5L, "udp://tracker.example.com:1337/announce") }
        // The ViewModel init launches a 1.5 s polling ticker in
        // viewModelScope; without cancelling it runTest never goes idle and
        // the worker hangs (same trap as Home/FilesViewModelTest).
        vm.viewModelScope.cancel()
    }

    @Test fun `removeTracker success delegates with no event`() = runTest {
        val control = mockk<DownloadControlUseCase>().apply {
            coEvery { removeTorrentTracker(5L, "udp://tracker.example.com:1337/announce") } returns
                Result.success(Unit)
        }
        val vm = viewModel(control = control)
        vm.removeTracker("udp://tracker.example.com:1337/announce")
        coVerify(timeout = 2_000) {
            control.removeTorrentTracker(5L, "udp://tracker.example.com:1337/announce")
        }
        // The ViewModel init launches a 1.5 s polling ticker in
        // viewModelScope; without cancelling it runTest never goes idle and
        // the worker hangs (same trap as Home/FilesViewModelTest).
        vm.viewModelScope.cancel()
    }
}
