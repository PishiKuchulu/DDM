package com.vertex.dm.feature.files

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.CompletedFile
import com.vertex.dm.core.data.repository.FileRepository
import com.vertex.dm.core.data.repository.StorageSummary
import com.vertex.dm.core.storage.StorageManager
import io.mockk.coEvery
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
 * AUD-508/524/512/547/556: Files has no INCOMPLETE filter — the
 * incomplete count comes from the downloads stream; delete failures
 * surface as an error event; there is no favourite toggle and no
 * ShareRequested event type (share goes through ShareFile).
 */
class FilesViewModelTest {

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
        downloadedBytes = if (status == DownloadStatus.COMPLETED) 100 else 0,
        speedBps = 0,
        createdAt = 1_700_000_000,
        startedAt = null,
        completedAt = if (status == DownloadStatus.COMPLETED) 1_700_000_100 else null,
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

    private fun file(id: Long) = CompletedFile(
        downloadId = id,
        fileName = "$id.bin",
        filePath = "/tmp/$id.bin",
        fileSize = 100,
        category = DownloadCategory.DOCUMENT,
        mimeType = "application/octet-stream",
        completedAt = 1_700_000_100,
        openedAt = null,
        favorite = false,
        sourceUrl = "https://example.com/$id.bin",
    )

    private fun viewModel(
        fileRepository: FileRepository,
        downloads: List<Download> = listOf(
            download(1L, DownloadStatus.DOWNLOADING),
            download(2L, DownloadStatus.QUEUED),
            download(3L, DownloadStatus.COMPLETED),
        ),
    ): FilesViewModel {
        val observe = mockk<ObserveDownloadsUseCase>()
        every { observe.invoke() } returns flowOf(downloads)
        return FilesViewModel(
            fileRepository = fileRepository,
            observeDownloads = observe,
            storageManager = mockk(relaxed = true),
        )
    }

    @Test fun `no INCOMPLETE filter exists`() {
        assertThat(FilesFilter.entries.map { it.name }).doesNotContain("INCOMPLETE")
    }

    @Test fun `incompleteCount counts non completed downloads from the stream`() = runTest {
        val repo = mockk<FileRepository>().apply {
            every { observeFiles() } returns flowOf(emptyList())
            every { observeStorageSummary() } returns flowOf(StorageSummary(0, 0))
        }
        val vm = viewModel(repo)
        // Turbine's test {} never receives a value for a stateIn flow
        // under runTest (same trap as HomeViewModelTest.uiState: the
        // collector never delivers, then runTest's cleanup spins the
        // ViewModel's polling loop). Await the state directly; the
        // assertion is unchanged.
        assertThat(vm.uiState.first { !it.loading }.incompleteCount).isEqualTo(2)
        // The ViewModel's init launches an infinite 5 s free-bytes polling
        // loop in viewModelScope. runTest advances virtual time until the
        // scheduler is idle, so without this the loop spins forever in
        // virtual time and the worker OOMs (observed 2026-12-03).
        vm.viewModelScope.cancel()
    }

    @Test fun `deleteFile emits Deleted 1 on success`() = runTest {
        val repo = mockk<FileRepository>().apply {
            every { observeFiles() } returns flowOf(listOf(file(3L)))
            every { observeStorageSummary() } returns flowOf(StorageSummary(100, 1))
            coEvery { deleteFile(any()) } returns true
        }
        val vm = viewModel(repo)
        vm.events.test {
            vm.deleteFile(file(3L))
            assertThat(awaitItem()).isEqualTo(FilesEvent.Deleted(1))
            cancelAndIgnoreRemainingEvents()
        }
        // See the note on the polling loop in the incompleteCount test:
        // without cancelling viewModelScope, runTest spins the ViewModel's
        // infinite loop in virtual time until the worker OOMs.
        vm.viewModelScope.cancel()
    }

    @Test fun `deleteSelected throwing emits Error instead of dying`() = runTest {
        val repo = mockk<FileRepository>().apply {
            every { observeFiles() } returns flowOf(listOf(file(3L)))
            every { observeStorageSummary() } returns flowOf(StorageSummary(100, 1))
            coEvery { deleteFile(any()) } throws RuntimeException("disk boom")
        }
        val vm = viewModel(repo)
        vm.events.test {
            vm.deleteFile(file(3L))
            assertThat(awaitItem())
                .isEqualTo(FilesEvent.Error(com.vertex.dm.core.common.R.string.error_unknown))
            cancelAndIgnoreRemainingEvents()
        }
        // See the note on the polling loop in the incompleteCount test.
        vm.viewModelScope.cancel()
    }

    @Test fun `no favourite toggle exists on the view model`() {
        assertThat(FilesViewModel::class.java.methods.map { it.name })
            .doesNotContain("toggleFavorite")
    }

    @Test fun `no ShareRequested event subtype exists`() {
        assertThat(FilesEvent::class.sealedSubclasses.map { it.simpleName })
            .doesNotContain("ShareRequested")
    }
}
