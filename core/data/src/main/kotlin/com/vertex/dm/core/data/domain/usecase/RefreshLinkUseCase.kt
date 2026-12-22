package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.network.LinkProber
import javax.inject.Inject

/**
 * Replaces an expired download URL without discarding partial `.part` progress (CORE-12).
 *
 * Probes the replacement URL and verifies that total size (when known on both
 * sides) matches before resuming; if the file size changed, returns [Result.SizeMismatch]
 * so the user can choose a clean restart instead of corrupting the file.
 */
class RefreshLinkUseCase @Inject constructor(
    private val downloadDao: DownloadDao,
    private val repository: DownloadRepository,
    private val linkProber: LinkProber,
) {
    sealed interface Result {
        data object UpdatedAndResumed : Result
        data object InvalidUrl : Result
        data object NotFound : Result
        data class SizeMismatch(val expectedBytes: Long, val newBytes: Long) : Result
        data class ProbeError(val message: String) : Result
    }

    suspend operator fun invoke(
        downloadId: Long,
        newRawUrl: String,
        allowSizeMismatchRestart: Boolean = false,
    ): Result {
        val normalized = UrlValidator.normalize(newRawUrl) ?: return Result.InvalidUrl
        val entity = downloadDao.getById(downloadId) ?: return Result.NotFound

        val probed = linkProber.probe(normalized, entity.userAgent)
        val info = probed.getOrElse { err ->
            return Result.ProbeError(err.message ?: "Could not verify new link")
        }

        val sizeDiffers = entity.totalBytes > 0L && info.totalBytes > 0L && entity.totalBytes != info.totalBytes
        if (sizeDiffers && !allowSizeMismatchRestart) {
            return Result.SizeMismatch(entity.totalBytes, info.totalBytes)
        }

        repository.updateUrl(downloadId, info.finalUrl)
        if (sizeDiffers) {
            repository.restart(downloadId)
        } else {
            repository.retry(downloadId)
            repository.resume(downloadId)
        }
        return Result.UpdatedAndResumed
    }
}
