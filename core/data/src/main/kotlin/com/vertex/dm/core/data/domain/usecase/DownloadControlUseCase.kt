package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.torrent.model.TorrentFileSelection
import javax.inject.Inject

/**
 * All user-triggered control actions over single downloads or the whole queue.
 * Thin by design — the engine owns the actual logic.
 */
class DownloadControlUseCase @Inject constructor(
    private val repository: DownloadRepository,
) {
    suspend fun pause(id: Long) = repository.pause(id)
    suspend fun resume(id: Long) = repository.resume(id)
    suspend fun cancel(id: Long) = repository.cancel(id)
    suspend fun restart(id: Long) = repository.restart(id)
    suspend fun retry(id: Long) = repository.retry(id)
    suspend fun pauseAll() = repository.pauseAll()
    suspend fun resumeAll() = repository.resumeAll()
    suspend fun retryAllFailed() = repository.retryAllFailed()

    /** Per-download speed cap in bytes/sec; 0 = unlimited. */
    suspend fun setSpeedLimit(id: Long, bps: Long) = repository.setSpeedLimit(id, bps)
    suspend fun setSeedEnabled(id: Long, enabled: Boolean) = repository.setSeedEnabled(id, enabled)
    suspend fun setSeedLimits(id: Long, ratioLimit: Float, timeLimitMinutes: Long) =
        repository.setSeedLimits(id, ratioLimit, timeLimitMinutes)
    suspend fun setTorrentFileSelection(id: Long, selections: List<TorrentFileSelection>) =
        repository.setTorrentFileSelection(id, selections)
    suspend fun addTorrentTracker(id: Long, url: String): Result<Unit> =
        repository.addTorrentTracker(id, url)
    suspend fun removeTorrentTracker(id: Long, url: String): Result<Unit> =
        repository.removeTorrentTracker(id, url)
}
