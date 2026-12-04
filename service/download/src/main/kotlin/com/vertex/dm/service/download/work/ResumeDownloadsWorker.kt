package com.vertex.dm.service.download.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.CoroutineWorker
import com.vertex.dm.core.data.domain.usecase.RestoreStateUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Resumes interrupted downloads after a reboot when the user enabled
 * auto-resume. Runs as expedited WorkManager work, so the foreground
 * service start it triggers is legal from the background on Android 12+ —
 * a boot receiver must not start a dataSync foreground service directly.
 */
@HiltWorker
class ResumeDownloadsWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val restoreState: RestoreStateUseCase,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return runCatching {
            restoreState(autoResumeAllowed = true)
            Result.success()
        }.getOrElse {
            android.util.Log.w("ResumeDownloadsWorker", "Auto-resume after boot failed: ${it.message}")
            Result.retry()
        }
    }

    companion object {
        private const val NAME = "vertex_resume_after_boot"

        fun schedule(context: Context) {
            val req = OneTimeWorkRequestBuilder<ResumeDownloadsWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
