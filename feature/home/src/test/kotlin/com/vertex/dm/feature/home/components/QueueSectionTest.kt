package com.vertex.dm.feature.home.components

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.feature.home.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-531: queue row Pause/Cancel invoke their callbacks exactly once
 * with the row id, and both buttons meet the 48 dp touch target.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QueueSectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val pauseDesc get() = context.getString(CommonR.string.action_pause)
    private val cancelDesc get() = context.getString(CommonR.string.action_cancel)

    private fun download(id: Long) = Download(
        id = id,
        url = "https://example.com/$id.bin",
        kind = DownloadKind.DIRECT,
        fileName = "$id.bin",
        displayName = "$id.bin",
        mimeType = "application/octet-stream",
        category = DownloadCategory.DOCUMENT,
        status = DownloadStatus.QUEUED,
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

    private fun setContent(paused: MutableList<Long>, canceled: MutableList<Long>) {
        composeRule.setContent {
            QueueSection(
                queued = listOf(download(1L)),
                onMoveUp = {},
                onMoveDown = {},
                onPriorityCycle = { _, _ -> },
                onPause = { paused += it },
                onCancel = { canceled += it },
                onClick = {},
            )
        }
    }

    @Test fun `tap Pause calls onPause once with the row id`() {
        val paused = mutableListOf<Long>()
        val canceled = mutableListOf<Long>()
        setContent(paused, canceled)
        composeRule.onNodeWithContentDescription(pauseDesc).performClick()
        assertThat(paused).containsExactly(1L)
        assertThat(canceled).isEmpty()
    }

    @Test fun `tap Cancel calls onCancel once with the row id`() {
        val paused = mutableListOf<Long>()
        val canceled = mutableListOf<Long>()
        setContent(paused, canceled)
        composeRule.onNodeWithContentDescription(cancelDesc).performClick()
        assertThat(canceled).containsExactly(1L)
        assertThat(paused).isEmpty()
    }

    @Test fun `pause and cancel buttons meet the 48dp touch target`() {
        val paused = mutableListOf<Long>()
        val canceled = mutableListOf<Long>()
        setContent(paused, canceled)
        composeRule.onNodeWithContentDescription(pauseDesc)
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription(cancelDesc)
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    // 1.12.9: the queue row is two lines now (primary actions line 1,
    // reorder/priority line 2) because the single 64 dp row left no room
    // for the filename. Every control must still exist and delegate.
    private fun setContentFull(
        movedUp: MutableList<Long>,
        movedDown: MutableList<Long>,
        cycled: MutableList<Pair<Long, DownloadPriority>>,
    ) {
        composeRule.setContent {
            QueueSection(
                queued = listOf(download(1L), download(2L)),
                onMoveUp = { movedUp += it },
                onMoveDown = { movedDown += it },
                onPriorityCycle = { id, priority -> cycled += id to priority },
                onPause = {},
                onCancel = {},
                onClick = {},
            )
        }
    }

    @Test fun `move up disabled on the first row and delegates from the second`() {
        val movedUp = mutableListOf<Long>()
        val movedDown = mutableListOf<Long>()
        val cycled = mutableListOf<Pair<Long, DownloadPriority>>()
        setContentFull(movedUp, movedDown, cycled)
        val upDesc = context.getString(R.string.queue_move_up)
        composeRule.onAllNodesWithContentDescription(upDesc)[0].assertIsNotEnabled()
        composeRule.onAllNodesWithContentDescription(upDesc)[1].performClick()
        assertThat(movedUp).containsExactly(2L)
    }

    @Test fun `move down delegates from the first row and is disabled on the last`() {
        val movedUp = mutableListOf<Long>()
        val movedDown = mutableListOf<Long>()
        val cycled = mutableListOf<Pair<Long, DownloadPriority>>()
        setContentFull(movedUp, movedDown, cycled)
        val downDesc = context.getString(R.string.queue_move_down)
        composeRule.onAllNodesWithContentDescription(downDesc)[1].assertIsNotEnabled()
        composeRule.onAllNodesWithContentDescription(downDesc)[0].performClick()
        assertThat(movedDown).containsExactly(1L)
    }

    @Test fun `priority cycle delegates with the row id and current priority`() {
        val movedUp = mutableListOf<Long>()
        val movedDown = mutableListOf<Long>()
        val cycled = mutableListOf<Pair<Long, DownloadPriority>>()
        setContentFull(movedUp, movedDown, cycled)
        composeRule.onAllNodesWithContentDescription(context.getString(R.string.queue_priority))[0]
            .performClick()
        assertThat(cycled).containsExactly(1L to DownloadPriority.NORMAL)
    }

    @Test fun `drag handle exists on every row`() {
        val movedUp = mutableListOf<Long>()
        val movedDown = mutableListOf<Long>()
        val cycled = mutableListOf<Pair<Long, DownloadPriority>>()
        setContentFull(movedUp, movedDown, cycled)
        composeRule.onAllNodesWithContentDescription(context.getString(R.string.queue_drag_handle))
            .assertCountEquals(2)
    }
}
