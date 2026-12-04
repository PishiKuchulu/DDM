package com.vertex.dm.core.data.repository

import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.data.repository.DownloadRepositoryImpl.Companion.toDomain
import org.junit.Assert.assertEquals
import org.junit.Test

/** The domain model must carry the stored per-download cap to the UI. */
class DownloadSpeedLimitMappingTest {

    @Test
    fun `toDomain maps stored per-download speed limit`() {
        val entity = entityWithLimit(204_800L)

        assertEquals(204_800L, entity.toDomain(null).speedLimitBps)
    }

    @Test
    fun `toDomain maps zero limit as unlimited`() {
        val entity = entityWithLimit(0L)

        assertEquals(0L, entity.toDomain(null).speedLimitBps)
    }

    private fun entityWithLimit(speedLimitBytesPerSec: Long) = DownloadEntity(
        url = "https://example.com/file.bin",
        finalFileName = "file.bin",
        displayName = "file.bin",
        mimeType = "application/octet-stream",
        category = "OTHER",
        status = "QUEUED",
        priority = "NORMAL",
        saveLocationUri = null,
        finalFileUri = null,
        totalBytes = 100,
        downloadedBytes = 0,
        createdAt = 1,
        startedAt = null,
        completedAt = null,
        lastError = null,
        retryCount = 0,
        maxRetries = 3,
        connectionCount = 1,
        speedLimitBytesPerSec = speedLimitBytesPerSec,
        headersJson = null,
        userAgent = null,
        referrer = null,
        networkPolicy = "ANY",
        requiresCharging = false,
        requiresUnmeteredNetwork = false,
        checksumAlgorithm = null,
        expectedChecksum = null,
        actualChecksum = null,
        supportsResume = true,
        serverSupportsRange = true,
        eTag = null,
        lastModified = null,
        autoResumeEnabled = true,
        isHidden = false,
        isDeleted = false,
        queueOrder = 0,
        errorLog = null,
    )
}
