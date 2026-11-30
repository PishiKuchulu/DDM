package com.vertex.dm.service.download.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vertex.dm.core.data.repository.DownloadRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * After a reboot the engine is gone and every previously running download is
 * stale. This receiver marks them paused; resuming happens on the next user
 * interaction with the app.
 *
 * Compliance note: Android 14/15 restrict starting a dataSync foreground
 * service from BOOT_COMPLETED, so we deliberately do NOT auto-start the
 * service or any foreground work here — only a short goAsync DB update.
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: DownloadRepository

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val result = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                runCatching { repository.restoreInterrupted() }
            } finally {
                result.finish()
                scope.cancel()
            }
        }
    }
}
