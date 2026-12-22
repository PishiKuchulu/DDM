package com.vertex.dm.feature.home

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.data.model.Download
import org.junit.Test

class HomeSparklineTest {

    private fun stubDownload(id: Long, samples: List<Long>) = Download(
        id = id,
        url = "https://example.com/$id.bin",
        kind = DownloadKind.DIRECT,
        fileName = "$id.bin",
        displayName = "$id.bin",
        mimeType = "application/octet-stream",
        category = DownloadCategory.OTHER,
        status = DownloadStatus.DOWNLOADING,
        priority = DownloadPriority.NORMAL,
        queueOrder = id,
        totalBytes = 1000L,
        downloadedBytes = 100L,
        speedBps = samples.lastOrNull() ?: 0L,
        createdAt = 0L,
        startedAt = 0L,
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
        speedSamples = samples,
        requiresCharging = false,
        requiresUnmeteredNetwork = false,
        networkPolicy = NetworkPolicy.ANY,
        supportsResume = true,
        eTag = null,
        userAgent = null,
        referrer = null,
    )

    @Test
    fun `aggregateSparkline sums per tick rather than concatenating`() {
        val a = stubDownload(1, listOf(100L, 200L, 300L))
        val b = stubDownload(2, listOf(50L, 150L))
        val summed = HomeViewModel.aggregateSparkline(listOf(a, b), window = 4)
        assertThat(summed).containsExactly(0L, 100L, 250L, 450L).inOrder()
    }
}
