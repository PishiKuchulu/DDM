package com.vertex.dm.feature.details

import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.domain.usecase.RemoveDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.VerifyChecksumUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.TorrentRepository
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.torrent.engine.TorrentEngine
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.test.core.app.ApplicationProvider
import android.content.Context

/**
 * AUD-532/536/544/551/545: Cancel appears only for cancellable states,
 * the speed limit commits on Done (never per keystroke) and a blank field
 * restores the committed value, Loading shows a progress indicator, a
 * torrent without resolved files shows the pending card, tracker removal
 * delegates, and verification shows its in-progress label.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadDetailsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun download(
        status: DownloadStatus,
        kind: DownloadKind = DownloadKind.DIRECT,
        speedLimitBps: Long = 0L,
    ) = Download(
        id = 5L,
        url = "https://example.com/5.bin",
        kind = kind,
        fileName = "5.bin",
        displayName = "5.bin",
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
    ).copy(speedLimitBps = speedLimitBps)

    private fun viewModel(
        control: DownloadControlUseCase = mockk(relaxed = true),
        verify: VerifyChecksumUseCase = mockk(),
        downloadFlow: kotlinx.coroutines.flow.Flow<Download?> = flowOf(download(DownloadStatus.DOWNLOADING)),
        metadataFlow: kotlinx.coroutines.flow.Flow<TorrentMetadataEntity?> = flowOf(null),
        torrentRepository: TorrentRepository = mockk<TorrentRepository>().apply {
            every { observeTorrentMetadata(5L) } returns metadataFlow
            coEvery { getTorrentFiles(any()) } returns emptyList()
            coEvery { getFileSelections(any()) } returns emptyList()
            coEvery { getExtraTrackers(any()) } returns emptyList()
        },
    ): DownloadDetailsViewModel {
        val observe = mockk<ObserveDownloadsUseCase>().apply {
            every { byId(5L) } returns downloadFlow
        }
        val repository = mockk<DownloadRepository>().apply {
            every { observeSeedSnapshot(5L) } returns flowOf(null)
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

    private fun setContent(vm: DownloadDetailsViewModel) {
        composeRule.setContent {
            DownloadDetailsScreen(onBack = {}, viewModel = vm)
        }
    }

    private val cancelText get() = context.getString(CommonR.string.action_cancel)

    // The content is a LazyColumn in a short Robolectric window: items
    // below the fold are not composed until scrolled into view. Swipe
    // until the node exists (at most 6 swipes), then let the test's own
    // lookup run; if the node is still absent the lookup fails as before.
    private fun scrollToText(text: String) {
        repeat(6) {
            if (composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()) return
            composeRule.onRoot().performTouchInput { swipeUp() }
        }
    }

    @Test fun `loading state shows a progress indicator`() {
        setContent(viewModel(downloadFlow = emptyFlow()))
        composeRule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
            .assertExists()
    }

    @Test fun `cancel shown for active download and delegates`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control = control))
        composeRule.onNodeWithText(cancelText).performClick()
        coVerify(timeout = 2_000) { control.cancel(5L) }
    }

    @Test fun `cancel absent for completed download`() {
        setContent(
            viewModel(downloadFlow = flowOf(download(DownloadStatus.COMPLETED))),
        )
        composeRule.onNodeWithText(cancelText).assertDoesNotExist()
    }

    @Test fun `speed limit commits on Done not per keystroke`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control = control))
        val label = context.getString(R.string.details_speed_limit)
        scrollToText(label)
        composeRule.onNodeWithText(label).performTextInput("500")
        coVerify(exactly = 0) { control.setSpeedLimit(any(), any()) }
        composeRule.onNodeWithText(label).performImeAction()
        coVerify(timeout = 2_000) { control.setSpeedLimit(5L, 500L * 1024) }
    }

    @Test fun `blank speed limit restores the committed value`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(
            viewModel(
                control = control,
                downloadFlow = flowOf(
                    download(DownloadStatus.DOWNLOADING, speedLimitBps = 102400L),
                ),
            ),
        )
        val label = context.getString(R.string.details_speed_limit)
        scrollToText("100")
        composeRule.onNodeWithText("100").assertExists()
        composeRule.onNodeWithText(label).performTextClearance()
        composeRule.onNodeWithText(label).performImeAction()
        composeRule.onNodeWithText("100").assertExists()
        coVerify(exactly = 0) { control.setSpeedLimit(any(), any()) }
    }

    @Test fun `torrent without resolved files shows the pending card`() {
        setContent(
            viewModel(
                downloadFlow = flowOf(
                    download(DownloadStatus.DOWNLOADING, kind = DownloadKind.TORRENT),
                ),
            ),
        )
        // The pending card is LazyColumn item 3 (header, info, speed
        // limit above it) and sits below the fold in the Robolectric
        // window. A swipe gesture does not scroll this list here (probe
        // 2026-12-03: three swipes left the tree unchanged), so scroll
        // the container to the item index directly.
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        composeRule.onNodeWithText(context.getString(R.string.details_torrent_files_pending))
            .assertExists()
    }

    @Test fun `tracker remove action delegates to control`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        val metadata = TorrentMetadataEntity(
            downloadId = 5L,
            infoHashV1 = "aabbcc",
            infoHashV2 = null,
            metadataState = "READY",
            torrentName = "t.bin",
            totalSizeBytes = 100,
            fileCount = 1,
            pieceLengthBytes = 16384,
            pieceCount = 1,
            isPrivate = false,
            trackersJson = "[\"udp://tracker.example.com:1337/announce\"]",
            sourceUri = null,
        )
        setContent(
            viewModel(
                control = control,
                downloadFlow = flowOf(
                    download(DownloadStatus.DOWNLOADING, kind = DownloadKind.TORRENT),
                ),
                metadataFlow = flowOf(metadata),
            ),
        )
        scrollToText("udp://tracker.example.com:1337/announce")
        composeRule.onNodeWithText("udp://tracker.example.com:1337/announce").assertExists()
        composeRule.onNodeWithContentDescription(context.getString(R.string.details_tracker_remove))
            .performClick()
        coVerify(timeout = 2_000) {
            control.removeTorrentTracker(5L, "udp://tracker.example.com:1337/announce")
        }
    }

    @Test fun `verifying label shows while checksum verification runs`() {
        val gate = CompletableDeferred<VerifyChecksumUseCase.Result>()
        val verify = mockk<VerifyChecksumUseCase>()
        coEvery { verify.invoke(any(), any(), any()) } coAnswers { gate.await() }
        setContent(
            viewModel(
                verify = verify,
                downloadFlow = flowOf(download(DownloadStatus.COMPLETED)),
            ),
        )
        scrollToText(context.getString(R.string.details_checksum_verify))
        composeRule.onNodeWithText(context.getString(R.string.details_checksum_verify))
            .performClick()
        composeRule.onNodeWithText(context.getString(R.string.details_checksum_verifying))
            .assertExists()
        gate.complete(VerifyChecksumUseCase.Result.Match("deadbeef"))
        composeRule.waitForIdle()
    }
}
