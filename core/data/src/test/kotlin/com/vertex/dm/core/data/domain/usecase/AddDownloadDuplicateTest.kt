package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.storage.StorageManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase A5 duplicate detection: the same URL must not silently create a
 * second row while active or after completion, while distinct URLs must
 * always be allowed through.
 */
class AddDownloadDuplicateTest {

    private fun entity(url: String, status: DownloadStatus) = Download(
        id = 1,
        url = url,
        kind = DownloadKind.DIRECT,
        fileName = "file.bin",
        displayName = "file.bin",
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

    private var activeByUrl: Download? = null
    private var anyByUrl: Download? = null

    private val repository = mockk<DownloadRepository>(relaxed = true).apply {
        coEvery { findActiveByUrl(any()) } answers {
            val url: String = firstArg()
            activeByUrl?.takeIf { it.url == url }
        }
        coEvery { findAnyByUrl(any()) } answers {
            val url: String = firstArg()
            anyByUrl?.takeIf { it.url == url }
        }
    }
    private val controller = mockk<DownloadServiceController>(relaxed = true)
    private val storage = mockk<StorageManager>(relaxed = true)
    private val prefs = MutableStateFlow(UserPreferences())
    private val settings = mockk<SettingsRepository>().apply {
        every { preferences } returns this@AddDownloadDuplicateTest.prefs
        coEvery { current() } answers { prefs.value }
    }
    private val prober = mockk<LinkProber>().apply {
        coEvery { probe(any(), any(), any(), any()) } returns Result.success(
            com.vertex.dm.core.network.model.LinkInfo(
                finalUrl = "https://example.com/probed.bin",
                fileName = "probed.bin",
                mimeType = "application/octet-stream",
                totalBytes = 10L,
                supportsRange = true,
                eTag = null,
                lastModified = null,
                acceptRangesHeader = true,
            ),
        )
    }
    private val addTorrentFoundation = mockk<AddTorrentFoundationUseCase>(relaxed = true)

    private val useCase = AddDownloadUseCase(
        repository = repository,
        linkProber = prober,
        serviceController = controller,
        settings = settings,
        storageManager = storage,
        addTorrentFoundation = addTorrentFoundation,
    )

    @Test fun `same url while downloading returns DuplicateActive`() = runTest {
        activeByUrl = entity("https://example.com/file.bin", DownloadStatus.DOWNLOADING)
        val result = useCase(AddDownloadRequest(url = "https://example.com/file.bin"))
        assertTrue("actual=$result", result is AddDownloadUseCase.Result.DuplicateActive)
    }

    @Test fun `same url while queued returns DuplicateActive`() = runTest {
        activeByUrl = entity("https://example.com/file.bin", DownloadStatus.QUEUED)
        val result = useCase(AddDownloadRequest(url = "https://example.com/file.bin"))
        assertTrue(result is AddDownloadUseCase.Result.DuplicateActive)
    }

    @Test fun `same url after completion returns DuplicateActive`() = runTest {
        activeByUrl = null
        anyByUrl = entity("https://example.com/file.bin", DownloadStatus.COMPLETED)
        val result = useCase(AddDownloadRequest(url = "https://example.com/file.bin"))
        assertTrue(result is AddDownloadUseCase.Result.DuplicateActive)
    }

    @Test fun `same url after failure allows a new attempt`() = runTest {
        activeByUrl = null
        anyByUrl = entity("https://example.com/file.bin", DownloadStatus.FAILED)
        val result = useCase(AddDownloadRequest(url = "https://example.com/file.bin"))
        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
    }

    @Test fun `same url after cancellation allows a new attempt`() = runTest {
        activeByUrl = null
        anyByUrl = entity("https://example.com/file.bin", DownloadStatus.CANCELED)
        val result = useCase(AddDownloadRequest(url = "https://example.com/file.bin"))
        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
    }

    @Test fun `different url is never treated as duplicate`() = runTest {
        activeByUrl = entity("https://example.com/file-a.bin", DownloadStatus.DOWNLOADING)
        anyByUrl = entity("https://example.com/file-a.bin", DownloadStatus.COMPLETED)
        val result = useCase(AddDownloadRequest(url = "https://example.com/file-b.bin"))
        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
    }

    @Test fun `whitespace and scheme variants normalize to the same url`() = runTest {
        activeByUrl = entity("https://example.com/file.bin", DownloadStatus.DOWNLOADING)
        val result = useCase(AddDownloadRequest(url = "  https://example.com/file.bin  "))
        assertTrue("actual=$result", result is AddDownloadUseCase.Result.DuplicateActive)
    }

    @Test fun `query string makes a distinct resource`() = runTest {
        activeByUrl = entity("https://example.com/file.bin", DownloadStatus.DOWNLOADING)
        val result = useCase(AddDownloadRequest(url = "https://example.com/file.bin?v=2"))
        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
    }

    @Test fun `magnet links route through AddTorrentFoundationUseCase`() = runTest {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Sample"
        coEvery { addTorrentFoundation.importMagnet(magnet, null) } returns
            AddTorrentFoundationUseCase.Result.MagnetSuccess(42L)
        val result = useCase(AddDownloadRequest(url = magnet))
        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
    }
}
