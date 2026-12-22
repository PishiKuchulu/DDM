package com.vertex.dm.core.data.scheduler

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.CoroutineWorker
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.downloader.engine.DownloadScheduleEvaluator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Wakes the download engine at the next allowed schedule window (QUEUE-06, BG-06). */
@HiltWorker
class DownloadScheduleWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val settings: SettingsRepository,
    private val serviceController: DownloadServiceController,
    private val downloadRepository: DownloadRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = settings.current()
        if (prefs.scheduleDaysMask == 0) return Result.success()
        if (DownloadScheduleEvaluator.allowsNow(
                daysMask = prefs.scheduleDaysMask,
                startMinutes = prefs.scheduleStartMinutes,
                endMinutes = prefs.scheduleEndMinutes,
                now = ZonedDateTime.now(),
            )
        ) {
            // Respect Android 12+ background FGS restrictions cleanly: resume queue
            // via engine and attempt FGS start only where permitted (DEF-010, BG-06).
            runCatching { serviceController.ensureServiceRunning() }
            runCatching { downloadRepository.resumeAll() }
        }
        scheduleNext(applicationContext, prefs.scheduleStartMinutes, prefs.scheduleDaysMask)
        return Result.success()
    }

    companion object {
        private const val NAME = "vertex_download_schedule"

        fun schedule(context: Context) {
            val req = OneTimeWorkRequestBuilder<DownloadScheduleWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, req)
        }

        private suspend fun scheduleNext(context: Context, start: Int, daysMask: Int) {
            val now = ZonedDateTime.now()
            var candidate = now.withHour(start / 60).withMinute(start % 60).withSecond(0).withNano(0)
            for (i in 0..8) {
                val day = candidate.dayOfWeek.value
                if ((daysMask and (1 shl (day - 1))) != 0 && candidate.isAfter(now)) break
                candidate = candidate.plusDays(1)
            }
            val delay = Duration.between(now, candidate).toMillis().coerceAtLeast(1_000L)
            val req = OneTimeWorkRequestBuilder<DownloadScheduleWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
