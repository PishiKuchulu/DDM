package com.vertex.dm.service.download

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.service.download.notifications.DownloadNotifications
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Android 14+ (API 34+) User-Initiated Data Transfer (UIDT) JobService (BG-01).
 *
 * Scheduled when the user explicitly initiates/resumes downloads while the app
 * is visible. Exempt from ordinary App Standby / JobScheduler quotas and
 * stoppable by the user from Android's Task Manager.
 *
 * All download state is persisted continuously in Room because `onStopJob` is
 * not guaranteed to run on abrupt process termination.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@AndroidEntryPoint
class UserInitiatedDownloadJobService : JobService() {

    @Inject lateinit var engine: DownloadEngine
    @Inject lateinit var notifications: DownloadNotifications

    private var jobScope: CoroutineScope? = null

    override fun onStartJob(params: JobParameters): Boolean {
        notifications.ensureChannels()
        val initialNotif = notifications.serviceNotification(engine.activeCount.coerceAtLeast(1))
        setNotification(
            params,
            notifications.serviceId(),
            initialNotif,
            JOB_END_NOTIFICATION_POLICY_DETACH,
        )

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        jobScope = scope
        scope.launch {
            try {
                // Keep the UIDT job alive while downloads are actively running or queued.
                var idleTicks = 0
                while (true) {
                    val snapshot = engine.progress.value
                    val anyActive = snapshot.values.any {
                        it.status == DownloadStatus.DOWNLOADING ||
                            it.status == DownloadStatus.PREPARING ||
                            it.isSeeding
                    }
                    if (anyActive) {
                        idleTicks = 0
                        setNotification(
                            params,
                            notifications.serviceId(),
                            notifications.serviceNotification(engine.activeCount.coerceAtLeast(1)),
                            JOB_END_NOTIFICATION_POLICY_DETACH,
                        )
                    } else {
                        idleTicks++
                        if (idleTicks >= 3) break
                    }
                    delay(5_000L)
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobScope?.cancel()
        jobScope = null
        // Room already holds durable chunk/torrent progress; do not aggressively reschedule.
        return false
    }

    companion object {
        private const val JOB_ID = 4_201
        private const val DEFAULT_ESTIMATED_BYTES = 10L * 1024 * 1024

        fun schedule(
            context: Context,
            estimatedDownloadBytes: Long = DEFAULT_ESTIMATED_BYTES,
            requiresUnmetered: Boolean = false,
        ): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
            val networkType = if (requiresUnmetered) {
                JobInfo.NETWORK_TYPE_UNMETERED
            } else {
                JobInfo.NETWORK_TYPE_ANY
            }
            val info = JobInfo.Builder(
                JOB_ID,
                ComponentName(context, UserInitiatedDownloadJobService::class.java),
            )
                .setUserInitiated(true)
                .setRequiredNetworkType(networkType)
                .setEstimatedNetworkBytes(
                    estimatedDownloadBytes.coerceAtLeast(1024L),
                    JobInfo.NETWORK_BYTES_UNKNOWN.toLong(),
                )
                .build()
            return runCatching { scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS }
                .getOrDefault(false)
        }
    }
}
