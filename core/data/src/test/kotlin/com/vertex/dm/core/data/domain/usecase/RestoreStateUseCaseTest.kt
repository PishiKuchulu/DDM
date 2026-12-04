package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * AUD-548, RT-06 (use-case level): restore-after-death resumes only when
 * the user allows it; with auto-resume off the interrupted rows are parked
 * by restoreInterrupted() and the service is never started.
 */
class RestoreStateUseCaseTest {

    private fun useCase(autoResume: Boolean): Pair<RestoreStateUseCase, DownloadRepository> {
        val repository = mockk<DownloadRepository>(relaxed = true)
        val settings = mockk<SettingsRepository>().apply {
            coEvery { current() } returns UserPreferences(autoResume = autoResume)
        }
        return RestoreStateUseCase(repository, settings) to repository
    }

    @Test fun `autoResume resumes interrupted downloads`() = runTest {
        val (useCase, repository) = useCase(autoResume = true)
        useCase(autoResumeAllowed = true)
        coVerify(exactly = 1) { repository.restoreInterrupted() }
        coVerify(exactly = 1) { repository.resumeAll() }
    }

    @Test fun `autoResume off only parks, service not started`() = runTest {
        val (useCase, repository) = useCase(autoResume = false)
        useCase(autoResumeAllowed = true)
        coVerify(exactly = 1) { repository.restoreInterrupted() }
        coVerify(exactly = 0) { repository.resumeAll() }
    }

    @Test fun `autoResumeAllowed false only parks even when the switch is on`() = runTest {
        val (useCase, repository) = useCase(autoResume = true)
        useCase(autoResumeAllowed = false)
        coVerify(exactly = 1) { repository.restoreInterrupted() }
        coVerify(exactly = 0) { repository.resumeAll() }
    }
}
