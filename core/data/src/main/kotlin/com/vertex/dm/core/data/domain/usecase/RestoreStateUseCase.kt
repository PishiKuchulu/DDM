package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import javax.inject.Inject

/**
 * Normalizes downloads that were interrupted by process death/restart.
 *
 * The application startup path deliberately calls this with
 * [autoResumeAllowed] = false: opening the UI must never create network
 * activity by itself. Explicit user actions (Resume/Start) remain the source
 * of download activation.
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
