package com.vertex.dm.core.data.scheduler

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.CoroutineWorker
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.downloader.engine.DownloadScheduleEvaluator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Wakes the foreground download service at the next allowed schedule window. */
@HiltWorker
class DownloadScheduleWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val settings: SettingsRepository,
    private val serviceController: DownloadServiceController,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = settings.current()
        if (prefs.scheduleDaysMask == 0) return Result.success()
        // Reuse the single, unit-tested rule engine so the wake-up decision
        // agrees with the download engine's gating (incl. cross-midnight
        // windows where the post-midnight part belongs to the previous day).
        if (DownloadScheduleEvaluator.allowsNow(
                daysMask = prefs.scheduleDaysMask,
                startMinutes = prefs.scheduleStartMinutes,
                endMinutes = prefs.scheduleEndMinutes,
                now = ZonedDateTime.now(),
            )
        ) {
            serviceController.ensureServiceRunning()
        }
        scheduleNext(applicationContext, prefs.scheduleStartMinutes, prefs.scheduleEndMinutes, prefs.scheduleDaysMask)
        return Result.success()
    }

    companion object {
        private const val NAME = "vertex_download_schedule"

        fun schedule(context: Context) {
            // Expedited: the worker runs with foreground privileges, so the
            // foreground-service start it triggers is legal from the
            // background on Android 12+. Falls back to a normal worker
            // when the expedited quota is exhausted.
            val req = OneTimeWorkRequestBuilder<DownloadScheduleWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, req)
        }

        private suspend fun scheduleNext(context: Context, start: Int, end: Int, daysMask: Int) {
            val now = ZonedDateTime.now()
            var candidate = now.withHour(start / 60).withMinute(start % 60).withSecond(0).withNano(0)
            for (i in 0..8) {
                val day = candidate.dayOfWeek.value
                if ((daysMask and (1 shl (day - 1))) != 0 && candidate.isAfter(now)) break
                candidate = candidate.plusDays(1)
            }
            val delay = Duration.between(now, candidate).toMillis().coerceAtLeast(1_000L)
            val req = OneTimeWorkRequestBuilder<DownloadScheduleWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
