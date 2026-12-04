package com.vertex.dm.feature.home

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.domain.usecase.QueueUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.network.NetworkMonitor
import com.vertex.dm.core.storage.StorageManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * AUD-508: a failing control action surfaces as a message event instead of
 * killing the ViewModel, and later actions still execute.
 */
class HomeViewModelTest {

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun download(id: Long, status: DownloadStatus) = Download(
        id = id,
        url = "https://example.com/$id.bin",
        kind = DownloadKind.DIRECT,
        fileName = "$id.bin",
        displayName = "$id.bin",
        mimeType = "application/octet-stream",
        category = DownloadCategory.DOCUMENT,
        status = status,
        priority = DownloadPriority.NORMAL,
        queueOrder = 0L,
        totalBytes = 100,
        downloadedBytes = 0,
        speedBps = 0,
        createdAt = 1_700_000_000,
        startedAt = null,
        completedAt = null,
        lastError = null,
        errorLog = null,
        retryCount = 0,
        maxRetries = 3,
        connectionCount = 4,
        finalFileUri = null,
        saveLocationUri = null,
        checksumAlgorithm = null,
        expectedChecksum = null,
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
        control: DownloadControlUseCase,
        downloads: List<Download> = listOf(download(1L, DownloadStatus.DOWNLOADING)),
    ): HomeViewModel {
        val observe = mockk<ObserveDownloadsUseCase>()
        every { observe.invoke() } returns flowOf(downloads)
        val queue = mockk<QueueUseCase>(relaxed = true).apply {
            every { orderedQueue(any()) } answers { firstArg() }
        }
        val networkMonitor = mockk<NetworkMonitor>().apply {
            every { status } returns flowOf(NetworkStatus.OFFLINE)
        }
        val storage = mockk<StorageManager>().apply {
            every { freeBytesAtPrivateDir() } returns 12345L
        }
        return HomeViewModel(
            observeDownloads = observe,
            control = control,
            queue = queue,
            networkMonitor = networkMonitor,
            storageManager = storage,
            settingsRepository = mockk(relaxed = true),
        )
    }

    @Test fun `pause throwing emits ShowMessage and resume still executes`() = runTest {
        val control = mockk<DownloadControlUseCase>().apply {
            coEvery { pause(any()) } throws RuntimeException("engine boom")
            coEvery { resume(any()) } returns Unit
        }
        val vm = viewModel(control)
        vm.events.test {
            vm.pause(1L)
            assertThat(awaitItem())
                .isEqualTo(HomeEvent.ShowMessage(com.vertex.dm.core.common.R.string.error_unknown))
            vm.resume(1L)
            coVerify(timeout = 2_000) { control.resume(1L) }
            cancelAndIgnoreRemainingEvents()
        }
        // HomeViewModel.init launches an infinite 5 s polling loop in
        // viewModelScope; runTest advances virtual time until idle, so
        // without cancelling viewModelScope the loop spins forever and the worker OOMs
        // (same trap as FilesViewModelTest, observed 2026-12-03).
        vm.viewModelScope.cancel()
    }

    @Test fun `copyLink emits CopyToClipboard with the url`() = runTest {
        val vm = viewModel(mockk(relaxed = true))
        vm.events.test {
            vm.copyLink("https://example.com/1.bin")
            assertThat(awaitItem())
                .isEqualTo(HomeEvent.CopyToClipboard("https://example.com/1.bin"))
            cancelAndIgnoreRemainingEvents()
        }
        // See the note on the polling loop in the pause test.
        vm.viewModelScope.cancel()
    }

    @Test fun `uiState groups downloads by status`() = runTest {
        val vm = viewModel(
            mockk(relaxed = true),
            downloads = listOf(
                download(1L, DownloadStatus.DOWNLOADING),
                download(2L, DownloadStatus.QUEUED),
                download(3L, DownloadStatus.COMPLETED),
            ),
        )
        // Turbine's test {} never receives a value for this stateIn flow
        // under runTest (its collector never delivers, while the same
        // pattern works for the plain SharedFlow events above), so await
        // the grouped state directly. The assertions are unchanged.
        val state = vm.uiState.first { !it.loading }
        assertThat(state.loading).isFalse()
        assertThat(state.active.map { it.id }).containsExactly(1L)
        assertThat(state.queued.map { it.id }).containsExactly(2L)
        assertThat(state.completed.map { it.id }).containsExactly(3L)
        // See the note on the polling loop in the pause test.
        vm.viewModelScope.cancel()
    }
}
