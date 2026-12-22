package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.DownloadRepository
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
    suspend fun forceStart(id: Long) = repository.forceStart(id)
    suspend fun delete(id: Long, deleteFile: Boolean = false) = repository.remove(id, deleteFile)
    suspend fun pauseAll() = repository.pauseAll()
    suspend fun resumeAll() = repository.resumeAll()
    suspend fun retryAllFailed() = repository.retryAllFailed()
}
