package com.vertex.dm.service.download.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.downloader.model.DownloadProgress
import com.vertex.dm.service.download.DownloadService
import com.vertex.dm.service.download.DownloadServiceCommands
import com.vertex.dm.service.download.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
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
        const val TORRENT = "torrent_seeding"
        const val SERVICE = "download_service"
    }

    object Tags {
        const val ACTIVE = "vertex_active"
        const val COMPLETED = "vertex_completed"
        const val FAILED = "vertex_failed"
        const val SYSTEM = "vertex_system"
    }

    private object Ids {
        const val SERVICE_STATUS = 1
        const val GROUP_ACTIVE = 2
        const val FGS_TIMEOUT = 3
        private const val NAMESPACE_BASE = 10
        private const val STRIDE = 3

        private fun slot(downloadId: Long): Int =
            ((downloadId and 0x1FFF_FFFFL).toInt() * STRIDE) + NAMESPACE_BASE

        // Disjoint modulo-3 namespaces guarantee zero collisions across active,
        // completed, and failed notifications for any downloadId.
        fun activeFor(downloadId: Long): Int = slot(downloadId)
        fun completedFor(downloadId: Long): Int = slot(downloadId) + 1
        fun failedFor(downloadId: Long): Int = slot(downloadId) + 2
    }

    /** Monotonic timestamps of the last accepted post per notification key. */
    private val lastPostAt = ConcurrentHashMap<String, Long>()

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
        channel(Channels.TORRENT, R.string.channel_torrent, NotificationManager.IMPORTANCE_LOW) {
            description = context.getString(R.string.channel_torrent_desc)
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

    /** Progress notification for one active download (NOTIF-01, TOR-21). */
    fun activeNotification(progress: DownloadProgress, fileName: String): Notification {
        val indeterminate = progress.totalBytes <= 0
        val percent = if (indeterminate) 0 else (progress.fraction * 100).toInt()
        val channel = if (progress.isSeeding) Channels.TORRENT else Channels.ACTIVE
        val builder = builder(channel)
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
        val eta = progress.etaSeconds
        builder.setContentText(
            when {
                progress.isSeeding -> context.getString(
                    R.string.notif_seeding_status,
                    TimeUtils.formatSpeed(progress.uploadSpeedBps),
                    progress.shareRatio,
                )
                indeterminate -> TimeUtils.formatSpeed(progress.speedBps)
                eta > 0 -> context.getString(
                    R.string.notif_active_progress_eta,
                    TimeUtils.formatBytes(progress.downloadedBytes),
                    TimeUtils.formatBytes(progress.totalBytes),
                    TimeUtils.formatSpeed(progress.speedBps),
                    TimeUtils.formatEta(eta),
                )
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

    /** Group summary notification bundling multiple active downloads (NOTIF-05). */
    fun activeSummaryNotification(activeCount: Int, totalSpeedBps: Long): Notification =
        builder(Channels.ACTIVE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(
                context.getString(
                    R.string.notif_summary_title,
                    activeCount,
                    TimeUtils.formatSpeed(totalSpeedBps),
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setGroup("vertex_active")
            .setGroupSummary(true)
            .setContentIntent(mainContentIntent(DownloadServiceCommands.ROUTE_HOME, null))
            .build()

    /** Actionable notification posted on Android 14/15 dataSync FGS timeout (BG-03). */
    fun timeoutNotification(): Notification =
        builder(Channels.FAILED)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_timeout_title))
            .setContentText(context.getString(R.string.notif_timeout_text))
            .setAutoCancel(true)
            .setContentIntent(mainContentIntent(DownloadServiceCommands.ROUTE_HOME, null))
            .addAction(
                0,
                context.getString(R.string.notif_action_resume),
                servicePendingIntent(DownloadServiceCommands.ACTION_RESUME_ALL, null),
            )
            .build()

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
        fileUri: String? = null,
        mimeType: String? = null,
        playSound: Boolean = true,
        vibrate: Boolean = true,
    ): Notification {
        val shareableUri = fileUri?.let(::resolveShareableUri)
        val openPending = shareableUri?.let { openFilePendingIntent(downloadId, it, mimeType) }
            ?: mainContentIntent(DownloadServiceCommands.ROUTE_DETAILS, downloadId)
        val b = builder(Channels.COMPLETED)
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
            .addAction(
                0,
                context.getString(R.string.notif_action_open),
                openPending,
            )
        if (shareableUri != null) {
            b.addAction(
                0,
                context.getString(R.string.notif_action_share),
                shareFilePendingIntent(downloadId, shareableUri, mimeType),
            )
        }
        if (!playSound && !vibrate) {
            b.setSilent(true)
        } else {
            var defaults = 0
            if (playSound) defaults = defaults or NotificationCompat.DEFAULT_SOUND
            if (vibrate) defaults = defaults or NotificationCompat.DEFAULT_VIBRATE
            b.setDefaults(defaults)
        }
        // "Auto-dismiss completed notification" setting (>0 s).
        if (autoDismissSeconds > 0) {
            b.setTimeoutAfter(autoDismissSeconds * 1_000L)
        }
        return b.build()
    }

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
    fun post(id: Int, notification: Notification) = post(null, id, notification)

    fun post(tag: String?, id: Int, notification: Notification) {
        if (!canPostNotifications()) return
        val key = "${tag.orEmpty()}:$id"
        val now = SystemClock.elapsedRealtime()
        val last = lastPostAt[key] ?: 0L
        if (now - last < MIN_POST_INTERVAL_MS) return
        lastPostAt[key] = now
        runCatching {
            NotificationManagerCompat.from(context).notify(tag, id, notification)
        }
    }

    /**
     * Posts a state-transition notification immediately (paused / completed /
     * failed / keeper refresh) — these must never be swallowed by the throttle.
     */
    fun postImportant(id: Int, notification: Notification) = postImportant(null, id, notification)

    fun postImportant(tag: String?, id: Int, notification: Notification) {
        if (!canPostNotifications()) return
        val key = "${tag.orEmpty()}:$id"
        lastPostAt[key] = SystemClock.elapsedRealtime()
        runCatching {
            NotificationManagerCompat.from(context).notify(tag, id, notification)
        }
    }

    fun dismiss(id: Int) = dismiss(null, id)

    fun dismiss(tag: String?, id: Int) {
        lastPostAt.remove("${tag.orEmpty()}:$id")
        runCatching { NotificationManagerCompat.from(context).cancel(tag, id) }
    }

    fun dismissForDownload(downloadId: Long) {
        dismiss(Tags.ACTIVE, Ids.activeFor(downloadId))
        dismiss(Tags.COMPLETED, Ids.completedFor(downloadId))
        dismiss(Tags.FAILED, Ids.failedFor(downloadId))
        dismiss(null, Ids.activeFor(downloadId))
        dismiss(null, Ids.completedFor(downloadId))
        dismiss(null, Ids.failedFor(downloadId))
    }

    fun activeIdFor(downloadId: Long): Int = Ids.activeFor(downloadId)
    fun completedIdFor(downloadId: Long): Int = Ids.completedFor(downloadId)
    fun failedIdFor(downloadId: Long): Int = Ids.failedFor(downloadId)
    fun serviceId(): Int = Ids.SERVICE_STATUS
    fun groupSummaryId(): Int = Ids.GROUP_ACTIVE
    fun timeoutId(): Int = Ids.FGS_TIMEOUT

    private companion object {
        /** Progress notifications refresh at most once per second per id. */
        const val MIN_POST_INTERVAL_MS = 1_000L
    }

    private fun builder(channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)

    private fun resolveShareableUri(rawUri: String): Uri? = runCatching {
        val parsed = Uri.parse(rawUri)
        when (parsed.scheme?.lowercase()) {
            "content" -> parsed
            "file" -> {
                val path = parsed.path ?: return null
                val file = File(path)
                if (file.isDirectory) return null
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
            else -> null
        }
    }.getOrNull()

    private fun openFilePendingIntent(downloadId: Long, uri: Uri, mimeType: String?): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType ?: "*/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return PendingIntent.getActivity(
            context,
            ("open:$downloadId").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun shareFilePendingIntent(downloadId: Long, uri: Uri, mimeType: String?): PendingIntent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, context.getString(R.string.notif_action_share)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(
            context,
            ("share:$downloadId").hashCode(),
            chooser,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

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
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                context,
                (action + downloadId).hashCode(),
                intent,
                flags,
            )
        } else {
            PendingIntent.getService(
                context,
                (action + downloadId).hashCode(),
                intent,
                flags,
            )
        }
    }
}
