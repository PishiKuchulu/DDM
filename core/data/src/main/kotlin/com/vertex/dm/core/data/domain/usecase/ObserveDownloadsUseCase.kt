package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.DownloadRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Streams every download merged with live progress, newest first. */
class ObserveDownloadsUseCase @Inject constructor(
    private val repository: DownloadRepository,
) {
    operator fun invoke(): Flow<List<Download>> = repository.observeDownloads()

    fun byId(id: Long): Flow<Download?> = repository.observeDownload(id)

    fun active(): Flow<List<Download>> = repository.observeDownloads()
        .map { list -> list.filter { it.isActive || it.status.isWaiting || it.status == DownloadStatus.QUEUED } }

    fun recentCompleted(limit: Int = 10): Flow<List<Download>> =
        repository.observeRecentCompleted(limit)

    fun failed(): Flow<List<Download>> = repository.observeFailed()
}
