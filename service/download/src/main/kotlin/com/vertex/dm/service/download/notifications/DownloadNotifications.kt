package com.vertex.dm.service.download.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.os.SystemClock
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.downloader.model.DownloadProgress
import com.vertex.dm.service.download.DownloadService
import com.vertex.dm.service.download.DownloadServiceCommands
import com.vertex.dm.service.download.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Central notification builder. Channels:
 * - active: live progress with pause/resume/cancel actions
 * - completed: open/share/dismiss
 * - failed: retry
 * - service: quiet "downloading in background" keeper notification
 *
 * Notifications respect POST_NOTIFICATIONS on Android 13+. Progress posts are
 * throttled per notification id (default ~1 Hz) so a 2 Hz progress stream never
 * spams the shade; state transitions bypass the throttle via [postImportant].
 */
@Singleton
class DownloadNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    object Channels {
        const val ACTIVE = "active_downloads"
        const val COMPLETED = "completed_downloads"
        const val FAILED = "failed_downloads"
        const val SERVICE = "download_service"
    }

    private object Ids {
        const val SERVICE_STATUS = 1
        const val GROUP_ACTIVE = 2
        const val PER_DOWNLOAD_BASE = 100 // download id offset by this
        const val COMPLETE_BASE = 1_000
        const val FAILED_BASE = 2_000

        fun activeFor(downloadId: Long) = (PER_DOWNLOAD_BASE + downloadId).toInt()
        fun completedFor(downloadId: Long) = (COMPLETE_BASE + downloadId).toInt()
        fun failedFor(downloadId: Long) = (FAILED_BASE + downloadId).toInt()
    }

    /** Monotonic timestamps of the last accepted post per notification id. */
    private val lastPostAt = ConcurrentHashMap<Int, Long>()

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        fun channel(id: String, nameRes: Int, importance: Int, block: NotificationChannel.() -> Unit = {}) {
            val channel = NotificationChannel(id, context.getString(nameRes), importance).apply {
                setShowBadge(false)
                block()
            }
            manager.createNotificationChannel(channel)
        }
        channel(Channels.ACTIVE, R.string.channel_active, NotificationManager.IMPORTANCE_LOW) {
            description = context.getString(R.string.channel_active_desc)
        }
        channel(Channels.COMPLETED, R.string.channel_completed, NotificationManager.IMPORTANCE_DEFAULT) {
            description = context.getString(R.string.channel_completed_desc)
        }
        channel(Channels.FAILED, R.string.channel_failed, NotificationManager.IMPORTANCE_DEFAULT) {
            description = context.getString(R.string.channel_failed_desc)
        }
        channel(Channels.SERVICE, R.string.channel_service, NotificationManager.IMPORTANCE_MIN) {
            description = context.getString(R.string.channel_service_desc)
        }
    }

    fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** Quiet keeper notification used for startForeground. */
    fun serviceNotification(activeCount: Int): Notification =
        builder(Channels.SERVICE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_service_title))
            .setContentText(
                context.resources.getQuantityString(
                    R.plurals.notif_service_text, activeCount, activeCount,
                ),
            )
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(mainContentIntent(DownloadServiceCommands.ROUTE_HOME, null))
            .build()

    /** Progress notification for one active download. */
    fun activeNotification(progress: DownloadProgress, fileName: String): Notification {
        val indeterminate = progress.totalBytes <= 0
        val percent = if (indeterminate) 0 else (progress.fraction * 100).toInt()
        val builder = builder(Channels.ACTIVE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(fileName)
            .setContentIntent(mainContentIntent(DownloadServiceCommands.ROUTE_DETAILS, progress.downloadId))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setGroup("vertex_active")
            .setProgress(
                if (indeterminate) 0 else 100,
                percent,
                indeterminate,
            )
            .addAction(
                0,
                context.getString(R.string.notif_action_pause),
                servicePendingIntent(
                    DownloadServiceCommands.ACTION_PAUSE,
                    progress.downloadId,
                ),
            )
            .addAction(
                0,
                context.getString(R.string.notif_action_cancel),
                servicePendingIntent(
                    DownloadServiceCommands.ACTION_CANCEL,
                    progress.downloadId,
                ),
            )
        builder.setContentText(
            when {
                indeterminate -> TimeUtils.formatSpeed(progress.speedBps)
                else -> context.getString(
                    R.string.notif_active_progress,
                    TimeUtils.formatBytes(progress.downloadedBytes),
                    TimeUtils.formatBytes(progress.totalBytes),
                    TimeUtils.formatSpeed(progress.speedBps),
                )
            },
        )
        return builder.build()
    }

    /** Pause state variant. */
    fun pausedNotification(downloadId: Long, fileName: String, downloaded: Long, total: Long): Notification =
        builder(Channels.ACTIVE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(fileName)
            .setContentText(context.getString(R.string.notif_paused))
            .setContentIntent(mainContentIntent(DownloadServiceCommands.ROUTE_DETAILS, downloadId))
            .setOnlyAlertOnce(true)
            .setOngoing(false)
            .setGroup("vertex_active")
            .setProgress(
                if (total > 0) 100 else 0,
                if (total > 0) ((downloaded.toFloat() / total) * 100).toInt() else 0,
                total <= 0,
            )
            .addAction(
                0,
                context.getString(R.string.notif_action_resume),
                servicePendingIntent(DownloadServiceCommands.ACTION_RESUME, downloadId),
            )
            .addAction(
                0,
                context.getString(R.string.notif_action_cancel),
                servicePendingIntent(DownloadServiceCommands.ACTION_CANCEL, downloadId),
            )
            .build()

    fun completedNotification(
        downloadId: Long,
        fileName: String,
        sizeBytes: Long,
        autoDismissSeconds: Int = 0,
    ): Notification =
        builder(Channels.COMPLETED)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_completed_title))
            .setContentText(
                context.getString(
                    R.string.notif_completed_text,
                    fileName,
                    TimeUtils.formatBytes(sizeBytes),
                ),
            )
            .setContentIntent(mainContentIntent(DownloadServiceCommands.ROUTE_DETAILS, downloadId))
            .setAutoCancel(true)
            .apply {
                // "Auto-dismiss completed notification" setting (>0 s).
                if (autoDismissSeconds > 0) {
                    setTimeoutAfter(autoDismissSeconds * 1_000L)
                }
            }
            .build()

    fun failedNotification(downloadId: Long, fileName: String, error: String?): Notification =
        builder(Channels.FAILED)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_failed_title))
            .setContentText(
                context.getString(R.string.notif_failed_text, fileName, error ?: ""),
            )
            .setContentIntent(mainContentIntent(DownloadServiceCommands.ROUTE_DETAILS, downloadId))
            .setAutoCancel(true)
            .addAction(
                0,
                context.getString(R.string.notif_action_retry),
                servicePendingIntent(DownloadServiceCommands.ACTION_RETRY, downloadId),
            )
            .build()

    /**
     * Posts a progress-style notification, dropping updates that arrive faster
     * than [MIN_POST_INTERVAL_MS] for the same id (throttle).
     */
    fun post(id: Int, notification: Notification) {
        if (!canPostNotifications()) return
        val now = SystemClock.elapsedRealtime()
        val last = lastPostAt[id] ?: 0L
        if (now - last < MIN_POST_INTERVAL_MS) return
        lastPostAt[id] = now
        runCatching {
            NotificationManagerCompat.from(context).notify(id, notification)
        }
    }

    /**
     * Posts a state-transition notification immediately (paused / completed /
     * failed / keeper refresh) — these must never be swallowed by the throttle.
     */
    fun postImportant(id: Int, notification: Notification) {
        if (!canPostNotifications()) return
        lastPostAt[id] = SystemClock.elapsedRealtime()
        runCatching {
            NotificationManagerCompat.from(context).notify(id, notification)
        }
    }

    fun dismiss(id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }

    fun dismissForDownload(downloadId: Long) {
        dismiss(Ids.activeFor(downloadId))
        dismiss(Ids.completedFor(downloadId))
        dismiss(Ids.failedFor(downloadId))
    }

    fun activeIdFor(downloadId: Long): Int = Ids.activeFor(downloadId)
    fun completedIdFor(downloadId: Long): Int = Ids.completedFor(downloadId)
    fun failedIdFor(downloadId: Long): Int = Ids.failedFor(downloadId)
    fun serviceId(): Int = Ids.SERVICE_STATUS

    private companion object {
        /** Progress notifications refresh at most once per second per id. */
        const val MIN_POST_INTERVAL_MS = 1_000L
    }

    private fun builder(channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)

    /** Opens MainActivity with a route extra; avoids a compile dependency on :app. */
    private fun mainContentIntent(route: String, downloadId: Long?): PendingIntent {
        val intent = Intent().apply {
            setClassName(context.packageName, context.packageName + ".MainActivity")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(DownloadServiceCommands.EXTRA_ROUTE, route)
            downloadId?.let { putExtra(DownloadServiceCommands.EXTRA_DOWNLOAD_ID, it) }
        }
        return PendingIntent.getActivity(
            context,
            (route + downloadId).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun servicePendingIntent(action: String, downloadId: Long?): PendingIntent {
        val intent = Intent(context, DownloadService::class.java).apply {
            this.action = action
            downloadId?.let { putExtra(DownloadServiceCommands.EXTRA_DOWNLOAD_ID, it) }
        }
        return PendingIntent.getService(
            context,
            (action + downloadId).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
