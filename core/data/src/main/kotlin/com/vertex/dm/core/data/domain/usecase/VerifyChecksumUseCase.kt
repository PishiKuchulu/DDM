package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.DownloadRepository
import javax.inject.Inject

/** Manual checksum verification of a completed file. */
class VerifyChecksumUseCase @Inject constructor(
    private val repository: DownloadRepository,
) {
    sealed interface Result {
        data class Match(val actual: String) : Result
        data class Mismatch(val actual: String) : Result
        data object FileUnavailable : Result
    }

    suspend operator fun invoke(
        downloadId: Long,
        algorithm: String,
        expected: String,
    ): Result {
        if (expected.isBlank()) return Result.FileUnavailable
        val outcome = repository.verifyChecksum(downloadId, algorithm, expected.trim())
        return when (outcome) {
            null -> Result.FileUnavailable
            else -> if (outcome.matches) {
                Result.Match(outcome.actual)
            } else {
                Result.Mismatch(outcome.actual)
            }
        }
    }
}
