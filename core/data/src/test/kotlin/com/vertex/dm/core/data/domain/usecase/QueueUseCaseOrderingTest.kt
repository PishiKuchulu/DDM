package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.DownloadRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueUseCaseOrderingTest {
    @Test
    fun orderedQueue_honorsPriority_thenQueueOrder() {
        val repo = io.mockk.mockk<DownloadRepository>(relaxed = true)
        val useCase = QueueUseCase(repo)
        val lowEarly = sample(1, DownloadPriority.LOW, 0)
        val normalLate = sample(2, DownloadPriority.NORMAL, 99)
        val normalEarly = sample(3, DownloadPriority.NORMAL, 1)

        val result = useCase.orderedQueue(listOf(lowEarly, normalLate, normalEarly))

        assertEquals(listOf(3L, 2L, 1L), result.map { it.id })
    }

    private fun sample(id: Long, priority: DownloadPriority, queueOrder: Long) = Download(
        id = id, url = "https://example.com/$id", kind = DownloadKind.DIRECT,
        fileName = "file$id.bin", displayName = "file$id.bin", mimeType = "application/octet-stream",
        category = DownloadCategory.OTHER, status = DownloadStatus.QUEUED, priority = priority, queueOrder = queueOrder,
        totalBytes = 100, downloadedBytes = 0, speedBps = 0, createdAt = id, startedAt = null, completedAt = null,
        lastError = null, errorLog = null, retryCount = 0, maxRetries = 3, connectionCount = 1,
        finalFileUri = null, saveLocationUri = null, checksumAlgorithm = null, expectedChecksum = null, actualChecksum = null,
        chunks = emptyList(), speedSamples = emptyList(), requiresCharging = false, requiresUnmeteredNetwork = false,
        networkPolicy = NetworkPolicy.ANY, supportsResume = true, eTag = null, userAgent = null, referrer = null,
    )
}
