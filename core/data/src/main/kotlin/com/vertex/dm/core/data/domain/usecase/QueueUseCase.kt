package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.DownloadRepository
import javax.inject.Inject

/** Queue reordering and prioritization. */
class QueueUseCase @Inject constructor(
    private val repository: DownloadRepository,
) {
    suspend fun moveUp(id: Long) = repository.moveInQueue(id, up = true)
    suspend fun moveDown(id: Long) = repository.moveInQueue(id, up = false)
    suspend fun setPriority(id: Long, priority: DownloadPriority) =
        repository.setPriority(id, priority)

    fun orderedQueue(downloads: List<Download>): List<Download> =
        downloads.sortedWith(
            compareByDescending<Download> { it.priority.rank }
                .thenBy { it.queueOrder }
                .thenBy { it.createdAt },
        )
}
