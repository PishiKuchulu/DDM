package com.vertex.dm.service.download.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.data.scheduler.DownloadScheduleWorker
import com.vertex.dm.service.download.work.CleanupWorker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * After a reboot the engine is gone and every previously running download is
 * stale. This receiver marks them paused and restores WorkManager schedules
 * (daily cleanup + download scheduler) without launching an FGS (BG-05).
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: DownloadRepository
    @Inject lateinit var settingsRepository: SettingsRepository

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val result = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                runCatching { repository.restoreInterrupted() }
                runCatching { CleanupWorker.schedule(context) }
                runCatching {
                    val prefs = settingsRepository.current()
                    if (prefs.scheduleDaysMask != 0) {
                        DownloadScheduleWorker.schedule(context)
                    }
                }
            } finally {
                result.finish()
                scope.cancel()
            }
        }
    }
}
