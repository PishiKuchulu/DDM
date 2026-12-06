package com.vertex.dm.core.data.domain.usecase

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.network.model.LinkInfo
import com.vertex.dm.core.storage.StorageManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * 1.12.7: the submit-time probe sends the download's own headers and
 * referrer — the same values the chunks will send — so a cookie-gated
 * host no longer fails at add time before any chunk runs.
 */
class AddDownloadUseCaseProbeTest {

    private val repository = mockk<DownloadRepository>(relaxed = true).apply {
        coEvery { findActiveByUrl(any()) } returns null
        coEvery { findAnyByUrl(any()) } returns null
        coEvery { add(any()) } returns 7L
    }
    private val controller = mockk<DownloadServiceController>(relaxed = true)
    private val storage = mockk<StorageManager>(relaxed = true)
    private val prefs = MutableStateFlow(UserPreferences())
    private val settings = mockk<SettingsRepository>().apply {
        every { preferences } returns this@AddDownloadUseCaseProbeTest.prefs
        coEvery { current() } answers { prefs.value }
    }
    private val prober = mockk<LinkProber>().apply {
        coEvery { probe(any(), any(), any(), any(), any()) } returns Result.success(
            LinkInfo(
                finalUrl = "https://example.com/file.bin",
                fileName = "file.bin",
                mimeType = "application/octet-stream",
                totalBytes = 10L,
                supportsRange = true,
                eTag = null,
                lastModified = null,
                acceptRangesHeader = true,
            ),
        )
    }

    private val useCase = AddDownloadUseCase(
        repository = repository,
        linkProber = prober,
        serviceController = controller,
        settings = settings,
        storageManager = storage,
    )

    @Test
    fun `submit-time probe receives the download headers and referrer`() = runTest {
        val result = useCase(
            AddDownloadRequest(
                url = "https://example.com/file.bin",
                userAgent = "Dragon/1.12.7",
                referrer = "https://example.com/page",
                headers = mapOf("Cookie" to "session=secret", "X-Custom" to "yes"),
                autoStart = false,
            ),
        )
        assertThat(result).isEqualTo(AddDownloadUseCase.Result.Success(7L))
        coVerify {
            prober.probe(
                "https://example.com/file.bin",
                "Dragon/1.12.7",
                any(),
                headers = mapOf("Cookie" to "session=secret", "X-Custom" to "yes"),
                referrer = "https://example.com/page",
            )
        }
    }

    @Test
    fun `submit-time probe with no headers passes empty headers`() = runTest {
        val result = useCase(AddDownloadRequest(url = "https://example.com/file.bin"))
        assertThat(result).isEqualTo(AddDownloadUseCase.Result.Success(7L))
        coVerify {
            prober.probe(
                "https://example.com/file.bin",
                any(),
                any(),
                headers = emptyMap(),
                referrer = null,
            )
        }
    }
}
