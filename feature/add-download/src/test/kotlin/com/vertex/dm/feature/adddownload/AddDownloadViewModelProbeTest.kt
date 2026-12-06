package com.vertex.dm.feature.adddownload

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.domain.usecase.AddDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.AddTorrentFoundationUseCase
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ImportLinksUseCase
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.network.model.LinkInfo
import com.vertex.dm.core.storage.SafHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Test

/**
 * 1.12.7: the preview probe sends the download's own headers and referrer,
 * and a typed or pasted link probes itself after a short quiet period, so
 * the size preview appears without the manual fetch button.
 */
class AddDownloadViewModelProbeTest {

    // The debounce runs on Dispatchers.Main, so Main must share runTest's
    // scheduler — otherwise advanceTimeBy would never fire it. Set per
    // test, before the ViewModel is built (see viewModel()).
    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val linkInfo = LinkInfo(
        finalUrl = "https://example.com/file.zip",
        fileName = "file.zip",
        mimeType = "application/zip",
        totalBytes = 123_456L,
        supportsRange = true,
        eTag = null,
        lastModified = null,
        acceptRangesHeader = true,
    )

    private fun TestScope.viewModel(linkProber: LinkProber): AddDownloadViewModel {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val settings = mockk<SettingsRepository>().apply {
            coEvery { current() } returns UserPreferences()
        }
        return AddDownloadViewModel(
            addDownload = mockk<AddDownloadUseCase>(relaxed = true),
            importLinks = mockk<ImportLinksUseCase>(relaxed = true),
            addTorrent = mockk<AddTorrentFoundationUseCase>(relaxed = true),
            downloadRepository = mockk<DownloadRepository>(relaxed = true),
            control = mockk<DownloadControlUseCase>(relaxed = true),
            linkProber = linkProber,
            settings = settings,
            safHelper = mockk<SafHelper>(relaxed = true),
        )
    }

    private fun proberReturning(info: LinkInfo = linkInfo): LinkProber =
        mockk<LinkProber>().apply {
            coEvery { probe(any(), any(), any(), any(), any()) } returns Result.success(info)
        }

    @Test
    fun `probeLink sends Advanced headers and referrer`() = runTest {
        val prober = proberReturning()
        val vm = viewModel(prober)
        vm.onUrlChange("https://example.com/file.zip")
        vm.onHeadersChange("Cookie: session=secret\nX-Custom: yes")
        vm.onReferrerChange("https://example.com/page")
        vm.probeLink()
        runCurrent()
        coVerify {
            prober.probe(
                "https://example.com/file.zip",
                any(),
                any(),
                headers = mapOf("Cookie" to "session=secret", "X-Custom" to "yes"),
                referrer = "https://example.com/page",
            )
        }
    }

    @Test
    fun `typing a valid URL auto-probes after a pause and shows the size`() = runTest {
        val prober = proberReturning()
        val vm = viewModel(prober)
        vm.onUrlChange("https://example.com/file.zip")
        // Nothing fires while the user is still typing.
        coVerify(exactly = 0) { prober.probe(any(), any(), any(), any(), any()) }
        assertThat(vm.uiState.value.preview).isNull()
        advanceTimeBy(1_000)
        runCurrent()
        assertThat(vm.uiState.value.probing).isFalse()
        assertThat(vm.uiState.value.preview?.totalBytes).isEqualTo(123_456L)
        assertThat(vm.uiState.value.preview?.fileName).isEqualTo("file.zip")
    }

    @Test
    fun `typing keeps resetting the quiet period`() = runTest {
        val prober = proberReturning()
        val vm = viewModel(prober)
        vm.onUrlChange("https://example.com/fi")
        advanceTimeBy(500)
        vm.onUrlChange("https://example.com/file.zip")
        advanceTimeBy(500)
        coVerify(exactly = 0) { prober.probe(any(), any(), any(), any(), any()) }
        advanceTimeBy(500)
        runCurrent()
        coVerify(exactly = 1) { prober.probe(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `invalid URL and magnet never auto-probe`() = runTest {
        val prober = proberReturning()
        val vm = viewModel(prober)
        vm.onUrlChange("not a url")
        advanceTimeBy(1_000)
        vm.onUrlChange("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
        advanceTimeBy(1_000)
        runCurrent()
        coVerify(exactly = 0) { prober.probe(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `explicit probe supersedes the pending auto-probe`() = runTest {
        val prober = proberReturning()
        val vm = viewModel(prober)
        vm.onUrlChange("https://example.com/file.zip")
        vm.probeLink()
        advanceTimeBy(2_000)
        runCurrent()
        coVerify(exactly = 1) { prober.probe(any(), any(), any(), any(), any()) }
        assertThat(vm.uiState.value.preview?.totalBytes).isEqualTo(123_456L)
    }
}
