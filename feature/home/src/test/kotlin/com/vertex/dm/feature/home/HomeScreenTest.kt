package com.vertex.dm.feature.home

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.domain.usecase.QueueUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.network.NetworkMonitor
import com.vertex.dm.core.storage.StorageManager
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-525/552/555: Resume-All appears only when something can resume and
 * delegates to the control use case; filter chips meet the 48 dp target;
 * the speed sparkline carries its content description; the card overflow
 * menu restarts a download and copies its link to the clipboard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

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
        downloads: List<Download>,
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

    private fun setContent(vm: HomeViewModel) {
        composeRule.setContent {
            HomeScreen(onAddDownload = {}, onOpenDetails = {}, viewModel = vm)
        }
    }

    @Test fun `resume all shown when paused and delegates`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.PAUSED))))
        val resumeAllDesc = context.getString(CommonR.string.action_resume_all)
        composeRule.onNodeWithContentDescription(resumeAllDesc).performClick()
        coVerify(timeout = 2_000) { control.resumeAll() }
    }

    @Test fun `resume all hidden when nothing can resume`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.COMPLETED))))
        val resumeAllDesc = context.getString(CommonR.string.action_resume_all)
        composeRule.onNodeWithContentDescription(resumeAllDesc).assertDoesNotExist()
    }

    @Test fun `filter chips meet the 48dp touch target`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.DOWNLOADING))))
        composeRule.onNodeWithText(context.getString(R.string.home_filter_all))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    // 1.12.9: compact redesign must not drop a filter or the Home FAB.
    // Note: "Active"/"Paused"/"Failed" also appear as section-header text,
    // so the chip is found by text + click action (headers aren't clickable).
    @Test fun `all six filter chips still exist after the redesign`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.DOWNLOADING))))
        listOf(
            R.string.home_filter_all,
            R.string.home_filter_active,
            R.string.home_filter_queued,
            R.string.home_filter_paused,
            R.string.home_filter_failed,
            R.string.home_filter_completed,
        ).forEach { res ->
            composeRule.onNode(
                hasText(context.getString(res)).and(hasClickAction()),
            ).assertExists()
        }
    }

    @Test fun `home extended fab add download still exists`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.DOWNLOADING))))
        composeRule.onNodeWithText(
            context.getString(R.string.home_add_download),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test fun `search field and speed card still exist after the redesign`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.DOWNLOADING))))
        composeRule.onNodeWithText(context.getString(R.string.home_search_hint)).assertExists()
        // "Total speed" appears twice by design: the TopAppBar subtitle
        // and the speed-card label — both must survive the redesign.
        composeRule.onAllNodesWithText(context.getString(R.string.home_total_speed))
            .assertCountEquals(2)
    }

    @Test fun `speed sparkline carries its content description`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.DOWNLOADING))))
        composeRule.onNodeWithContentDescription(context.getString(R.string.home_speed_graph_desc))
            .assertExists()
    }

    @Test fun `overflow menu restart delegates to control`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.FAILED))))
        // The failed card sits below the fold in the Robolectric window
        // and LazyColumn only composes visible items, so the More node
        // does not exist until the list is scrolled.
        composeRule.onRoot().performTouchInput { swipeUp() }
        composeRule.onNodeWithContentDescription(context.getString(CommonR.string.action_more))
            .performClick()
        composeRule.onNodeWithText(context.getString(CommonR.string.action_restart))
            .performClick()
        coVerify(timeout = 2_000) { control.restart(1L) }
    }

    @Test fun `overflow menu copy link writes the url to the clipboard`() {
        val control = mockk<DownloadControlUseCase>(relaxed = true)
        setContent(viewModel(control, listOf(download(1L, DownloadStatus.FAILED))))
        // See the note on the LazyColumn fold in the restart test.
        composeRule.onRoot().performTouchInput { swipeUp() }
        composeRule.onNodeWithContentDescription(context.getString(CommonR.string.action_more))
            .performClick()
        composeRule.onNodeWithText(context.getString(CommonR.string.action_copy_link))
            .performClick()
        composeRule.waitForIdle()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        assertThat(clipboard?.primaryClip?.getItemAt(0)?.text?.toString())
            .isEqualTo("https://example.com/1.bin")
    }
}
