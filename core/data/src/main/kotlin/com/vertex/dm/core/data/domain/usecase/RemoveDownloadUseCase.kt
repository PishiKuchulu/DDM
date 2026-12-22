package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.DownloadRepository
import javax.inject.Inject

/** Removes a download from the list; optionally deletes the finished file. */
class RemoveDownloadUseCase @Inject constructor(
    private val repository: DownloadRepository,
) {
    suspend operator fun invoke(id: Long, deleteFile: Boolean) =
        repository.remove(id, deleteFile)
}
