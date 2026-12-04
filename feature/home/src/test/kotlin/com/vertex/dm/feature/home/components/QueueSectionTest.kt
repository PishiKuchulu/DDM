package com.vertex.dm.feature.home.components

import android.content.Context
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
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
}
