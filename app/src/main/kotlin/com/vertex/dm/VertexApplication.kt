package com.vertex.dm

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.vertex.dm.core.data.domain.usecase.RestoreStateUseCase
import com.vertex.dm.service.download.notifications.DownloadNotifications
import com.vertex.dm.service.download.work.CleanupWorker
import com.vertex.dm.core.data.scheduler.DownloadScheduleWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Vertex Download Manager application entry point.
 *
 * Sets up Hilt, WorkManager (Hilt-aware workers), notification channels, the
 * daily temp-file cleanup, and one-per-process restoration of interrupted
 * downloads (marks them paused; re-queues when auto-resume is enabled).
 */
@HiltAndroidApp
class VertexApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var notifications: DownloadNotifications
    @Inject lateinit var restoreState: RestoreStateUseCase

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        notifications.ensureChannels()
        CleanupWorker.schedule(this)
        DownloadScheduleWorker.schedule(this)
        // The auto-resume switch is honoured here: with it on, interrupted
        // downloads resume in the foreground service (resumeAll starts it);
        // with it off, restoration only normalizes them to PAUSED.
        appScope.launch {
            runCatching { restoreState(autoResumeAllowed = true) }
                .onFailure { android.util.Log.w("VertexApplication", "Restore failed: ${it.message}") }
        }
    }
}
