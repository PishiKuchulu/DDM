package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import javax.inject.Inject

/**
 * Normalizes downloads that were interrupted by process death/restart.
 *
 * With [autoResumeAllowed] and the user's `autoResume` switch on, eligible
 * downloads are re-queued and the foreground service is started
 * ([DownloadRepository.resumeAll] ensures the service), so the switch does
 * what its label promises. Callers that must not start network activity
 * pass [autoResumeAllowed] = false.
 */
class RestoreStateUseCase @Inject constructor(
    private val repository: DownloadRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(autoResumeAllowed: Boolean = true) {
        repository.restoreInterrupted()
        if (autoResumeAllowed && settings.current().autoResume) {
            repository.resumeAll()
        }
    }
}
