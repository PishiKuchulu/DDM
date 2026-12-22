package com.vertex.dm.core.data.model

import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.downloader.model.ChunkProgress

/**
 * Domain-facing download model: durable DB row merged with live engine progress.
 * Immutable; UI-safe.
 */
data class Download(
    val id: Long,
    val url: String,
    val kind: DownloadKind,
    val fileName: String,
    val displayName: String,
    val mimeType: String?,
    val category: DownloadCategory,
    val status: DownloadStatus,
    val priority: DownloadPriority,
    val queueOrder: Long,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val speedBps: Long,
    val createdAt: Long,
    val startedAt: Long?,
    val completedAt: Long?,
    val lastError: String?,
    val errorLog: String?,
    val retryCount: Int,
    val maxRetries: Int,
    val connectionCount: Int,
    val finalFileUri: String?,
    val saveLocationUri: String?,
    val checksumAlgorithm: String?,
    val expectedChecksum: String?,
    val actualChecksum: String?,
    val chunks: List<ChunkProgress>,
    val speedSamples: List<Long>,
    val requiresCharging: Boolean,
    val requiresUnmeteredNetwork: Boolean,
    val networkPolicy: NetworkPolicy,
    val supportsResume: Boolean,
    val eTag: String?,
    val userAgent: String?,
    val referrer: String?,
    val headersJson: String? = null,
    val speedLimitBps: Long = 0L,
    val queueId: Long = 1L,
    val activeConnections: Int = 0,
    val uploadSpeedBps: Long = 0L,
    val seeds: Int = 0,
    val shareRatio: Float = 0f,
    val isSeeding: Boolean = false,
) {
    val fraction: Float
        get() = if (totalBytes > 0) {
            (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else 0f

    val etaSeconds: Long
        get() = when {
            totalBytes <= 0 || speedBps <= 0 -> -1
            else -> (totalBytes - downloadedBytes) / speedBps
        }

    val isActive: Boolean get() = status == DownloadStatus.PREPARING || status == DownloadStatus.DOWNLOADING
    val isFailed: Boolean get() = status == DownloadStatus.FAILED || status == DownloadStatus.EXPIRED
    val isCompleted: Boolean get() = status == DownloadStatus.COMPLETED
}

/** Payload for creating a new download. */
data class AddDownloadRequest(
    val url: String,
    val kind: DownloadKind? = null,
    val fileName: String? = null,
    val category: DownloadCategory? = null,
    val mimeType: String? = null,
    val lastModified: String? = null,
    val saveLocationTreeUri: String? = null,
    val connections: Int = 8,
    val speedLimitBps: Long = 0L,
    val userAgent: String? = null,
    val referrer: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val requiresCharging: Boolean = false,
    val requiresUnmeteredNetwork: Boolean = false,
    val checksumAlgorithm: String? = null,
    val expectedChecksum: String? = null,
    /** Per-download file-exists reaction; null follows the global setting. */
    val conflictPolicy: com.vertex.dm.core.common.ConflictPolicy? = null,
    val autoStart: Boolean = false,
    val priority: DownloadPriority = DownloadPriority.NORMAL,
    val queueId: Long = 1L,
)

/** Result of bulk link import validation. */
data class ImportResult(
    val validUrls: List<String>,
    val invalidLines: List<String>,
)
