package com.vertex.dm.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import com.vertex.dm.R
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.MainActivity
import com.vertex.dm.service.download.DownloadService
import com.vertex.dm.service.download.DownloadServiceCommands
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Small, glanceable launcher widget. It intentionally never exposes download
 * names when App Lock is enabled, protecting private metadata on the launcher.
 * Live speed comes from the singleton engine when the process is alive; Room
 * remains the fallback source for queue/progress after process recreation.
 */
@AndroidEntryPoint
class VertexDownloadWidget : AppWidgetProvider() {
    @Inject lateinit var downloadDao: DownloadDao
    @Inject lateinit var engine: DownloadEngine
    @Inject lateinit var settingsRepository: SettingsRepository

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, VertexDownloadWidget::class.java))
            refresh(context, manager, ids)
        }
    }

    private fun refresh(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val rows = downloadDao.observeActiveOrWaiting().first()
                val prefs = settingsRepository.preferences.first()
                val locked = prefs.appLockMode != com.vertex.dm.core.datastore.AppLockMode.NONE
                val live = engine.progress.value
                val active = rows.count { it.status == DownloadStatus.DOWNLOADING.name || it.status == DownloadStatus.PREPARING.name }
                val queued = rows.count { it.status == DownloadStatus.QUEUED.name || it.status.startsWith("WAITING_") || it.status == DownloadStatus.PAUSED.name }
                val speed = live.values.sumOf { if (it.status == DownloadStatus.DOWNLOADING) it.speedBps else 0L }
                val next = rows.firstOrNull { it.status == DownloadStatus.DOWNLOADING.name || it.status == DownloadStatus.PREPARING.name }
                val total = next?.totalBytes ?: 0L
                val done = next?.downloadedBytes ?: 0L
                val fraction = if (total > 0) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
                ids.forEach { id ->
                    val views = RemoteViews(context.packageName, R.layout.widget_download)
                    views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_title))
                    views.setTextViewText(R.id.widget_speed, formatSpeed(speed))
                    views.setTextViewText(R.id.widget_queue, context.getString(R.string.widget_queue, active, queued))
                    views.setProgressBar(R.id.widget_progress, 100, fraction, false)
                    views.setTextViewText(R.id.widget_progress_text, if (total > 0) "$fraction%" else context.getString(R.string.widget_no_active))
                    views.setTextViewText(R.id.widget_download_name, if (locked) context.getString(R.string.widget_locked) else (next?.displayName ?: context.getString(R.string.widget_idle)))
                    views.setOnClickPendingIntent(R.id.widget_root, activityPendingIntent(context))
                    views.setOnClickPendingIntent(R.id.widget_pause_resume, servicePendingIntent(context, if (active > 0) DownloadServiceCommands.ACTION_PAUSE_ALL else DownloadServiceCommands.ACTION_RESUME_ALL))
                    manager.updateAppWidget(id, views)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun activityPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(context, 100, intent, PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag())
    }

    private fun servicePendingIntent(context: Context, action: String): PendingIntent {
        val intent = Intent(context, DownloadService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag()
        // A widget tap is a background trigger: on API 26+ the service must
        // be started as a foreground service, otherwise the start is dropped.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, action.hashCode(), intent, flags)
        } else {
            PendingIntent.getService(context, action.hashCode(), intent, flags)
        }
    }

    private fun immutableFlag(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

    private fun formatSpeed(bytesPerSecond: Long): String {
        if (bytesPerSecond <= 0) return contextlessSpeed()
        val units = arrayOf("B/s", "KB/s", "MB/s", "GB/s")
        var value = bytesPerSecond.toDouble()
        var index = 0
        while (value >= 1024 && index < units.lastIndex) { value /= 1024; index++ }
        return "%.1f %s".format(java.util.Locale.US, value, units[index])
    }

    private fun contextlessSpeed(): String = "0 B/s"

    companion object {
        const val ACTION_REFRESH = "com.vertex.dm.action.WIDGET_REFRESH"

        fun requestRefresh(context: Context) {
            context.sendBroadcast(Intent(context, VertexDownloadWidget::class.java).setAction(ACTION_REFRESH))
        }
    }
}
