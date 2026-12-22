package com.vertex.dm.core.downloader.model

import com.vertex.dm.core.common.DownloadStatus

/**
 * Live, high-frequency progress snapshot of one download, published by the
 * engine. The data layer merges these snapshots with DB rows for the UI.
 */
data class DownloadProgress(
    val downloadId: Long,
    val status: DownloadStatus,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBps: Long,
    val activeConnections: Int,
    val retryCount: Int,
    val chunks: List<ChunkProgress> = emptyList(),
    /** Rolling speed samples (oldest first) powering sparklines. */
    val speedSamples: List<Long> = emptyList(),
    val errorMessage: String? = null,
    val uploadSpeedBps: Long = 0L,
    val seeds: Int = 0,
    val shareRatio: Float = 0f,
    val isSeeding: Boolean = false,
) {
    val fraction: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f

    val etaSeconds: Long
        get() {
            if (totalBytes <= 0 || speedBps <= 0) return -1
            return (totalBytes - downloadedBytes) / speedBps
        }
}

data class ChunkProgress(
    val chunkIndex: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long,
) {
    val fraction: Float
        get() = if (endByte >= startByte) {
            (downloadedBytes.toFloat() / (endByte - startByte + 1)).coerceIn(0f, 1f)
        } else 0f
}

/** Live device conditions that gate automatic downloads. */
data class EngineConditions(
    val networkType: com.vertex.dm.core.common.NetworkType =
        com.vertex.dm.core.common.NetworkType.NONE,
    val networkMetered: Boolean = false,
    val networkRoaming: Boolean = false,
    val networkValidated: Boolean = false,
    val networkDataSaver: Boolean = false,
    val isCharging: Boolean = false,
    val batteryPercent: Int = 100,
)
