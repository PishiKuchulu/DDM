package com.vertex.dm.feature.files

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.swipeUp
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.CompletedFile
import com.vertex.dm.core.data.repository.FileRepository
import com.vertex.dm.core.data.repository.StorageSummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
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
 * AUD-544/546/555: Loading shows a progress indicator and no empty-state
 * text; the bulk-delete dialog names the selected count and deletes
 * nothing until Confirm; the search clear button empties the query.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FilesScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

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
        downloadsFlow: kotlinx.coroutines.flow.Flow<List<Download>> = flowOf(
            listOf(download(1L), download(2L), download(3L)),
        ),
        filesFlow: kotlinx.coroutines.flow.Flow<List<CompletedFile>> = flowOf(
            listOf(file(1L), file(2L), file(3L)),
        ),
    ): FilesViewModel {
        val observe = mockk<ObserveDownloadsUseCase>()
        every { observe.invoke() } returns downloadsFlow
        return FilesViewModel(
            fileRepository = fileRepository,
            observeDownloads = observe,
            storageManager = mockk(relaxed = true),
        )
    }

    private fun repository(
        filesFlow: kotlinx.coroutines.flow.Flow<List<CompletedFile>> = flowOf(
            listOf(file(1L), file(2L), file(3L)),
        ),
    ): FileRepository = mockk<FileRepository>().apply {
        every { observeFiles() } returns filesFlow
        every { observeStorageSummary() } returns flowOf(StorageSummary(300, 3))
        coEvery { deleteFile(any()) } returns true
    }

    private fun setContent(vm: FilesViewModel) {
        composeRule.setContent {
            FilesScreen(viewModel = vm)
        }
    }

    @Test fun `loading shows progress indicator and no empty text`() {
        val repo = mockk<FileRepository>().apply {
            every { observeFiles() } returns emptyFlow()
            every { observeStorageSummary() } returns emptyFlow()
        }
        setContent(viewModel(repo, downloadsFlow = emptyFlow(), filesFlow = emptyFlow()))
        composeRule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
            .assertExists()
        composeRule.onNodeWithText(context.getString(R.string.files_empty))
            .assertDoesNotExist()
    }

    @Test fun `bulk delete dialog names the count and deletes only on confirm`() {
        val repo = repository()
        setContent(viewModel(repo))
        // The rows arrive via the ViewModel's StateFlow after composition,
        // on Dispatchers.Main (Robolectric's paused main looper). Idle
        // first so the flow can emit, then wait for the first row.
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("3.bin").fetchSemanticsNodes().isNotEmpty()
        }
        // Rows are newest-first, so 1.bin is the LAST row and LazyColumn
        // only composes visible items in the short Robolectric window:
        // select the two visible rows first, then scroll the last one
        // into view. Selection lives in the ViewModel, so scrolling the
        // earlier rows out does not lose it.
        composeRule.onNodeWithText("3.bin").performTouchInput { longClick() }
        composeRule.onNodeWithText("2.bin").performClick()
        composeRule.onRoot().performTouchInput { swipeUp() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("1.bin").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("1.bin").performClick()
        // The top bar and every visible row carry a Delete button with
        // the same content description: pick the top-bar one by its
        // "Done" sibling (only the selection bar has one).
        composeRule.onNode(
            hasContentDescription(context.getString(CommonR.string.action_delete))
                .and(hasAnySibling(hasText(context.getString(CommonR.string.action_done)))),
        ).performClick()
        composeRule.onNodeWithText(context.getString(R.string.files_delete_confirm_title))
            .assertExists()
        // The dialog message carries the selected count (3).
        composeRule.onNodeWithText(
            context.getString(R.string.files_delete_confirm_msg, 3),
        ).assertExists()
        coVerify(exactly = 0) { repo.deleteFile(any()) }
        composeRule.onNodeWithText(context.getString(CommonR.string.action_delete))
            .performClick()
        coVerify(timeout = 2_000, exactly = 3) { repo.deleteFile(any()) }
    }

    @Test fun `search clear button empties the query`() {
        setContent(viewModel(repository()))
        val placeholder = context.getString(R.string.files_search)
        composeRule.onNodeWithText(placeholder).performTextInput("2.bin")
        composeRule.onNodeWithText("1.bin").assertDoesNotExist()
        // Two nodes carry "2.bin": the search field's editable text and
        // the matching file row. Asserting the pair is the precise check.
        composeRule.onAllNodesWithText("2.bin").assertCountEquals(2)
        composeRule.onNodeWithContentDescription(context.getString(R.string.files_clear_search))
            .performClick()
        composeRule.onNodeWithText("1.bin").assertExists()
        composeRule.onNodeWithText("2.bin").assertExists()
    }

    // 1.12.9: compact redesign must not drop the view-mode toggle or
    // the sort menu — both live in the TopAppBar actions.
    @Test fun `view mode toggle switches list to grid and back`() {
        setContent(viewModel(repository()))
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(context.getString(R.string.files_grid_mode))
            .performClick()
        composeRule.onNodeWithContentDescription(context.getString(R.string.files_list_mode))
            .assertExists()
        composeRule.onNodeWithContentDescription(context.getString(R.string.files_list_mode))
            .performClick()
        composeRule.onNodeWithContentDescription(context.getString(R.string.files_grid_mode))
            .assertExists()
    }

    @Test fun `sort menu still offers name date size and type`() {
        setContent(viewModel(repository()))
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(context.getString(R.string.files_sort))
            .performClick()
        composeRule.onNodeWithText(context.getString(R.string.files_sort_name)).assertExists()
        // Date is the default sort, so its item carries the " ↓" suffix.
        composeRule.onNode(hasText(context.getString(R.string.files_sort_date), substring = true))
            .assertExists()
        composeRule.onNodeWithText(context.getString(R.string.files_sort_size)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.files_sort_type)).assertExists()
    }

    @Test fun `content uri without a path renders and opens without crashing`() {
        // AUD-511: a CompletedFile whose filePath is a content:// URI with
        // no path segment (Uri.path == null) used to be a `!!` crash site.
        // The screen now null-checks the path (FilesScreen.kt, openFile)
        // and shareableUri returns the URI itself for non-file schemes,
        // so the row renders and a tap degrades to the error path instead
        // of crashing. Tapping is safe here because openFile wraps
        // startActivity in runCatching.
        val pathless = file(9L).copy(
            fileName = "9.bin",
            filePath = "content://com.example.provider",
        )
        setContent(
            viewModel(
                repository(filesFlow = flowOf(listOf(pathless))),
                filesFlow = flowOf(listOf(pathless)),
            ),
        )
        composeRule.onNodeWithText("9.bin").assertExists()
        composeRule.onNodeWithText("9.bin").performClick()
        composeRule.onNodeWithText("9.bin").assertExists()
    }
}
