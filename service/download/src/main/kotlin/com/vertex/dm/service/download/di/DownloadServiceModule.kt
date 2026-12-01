package com.vertex.dm.service.download.di

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.service.download.DownloadService
import com.vertex.dm.service.download.DownloadServiceCommands
import com.vertex.dm.service.download.R
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Bridges core:data's [DownloadServiceController] abstraction to the real
 * foreground service without creating a Gradle dependency cycle.
 */
@Module
@InstallIn(SingletonComponent::class)
object DownloadServiceModule {

    @Provides
    @Singleton
    fun provideController(
        @ApplicationContext context: Context,
    ): DownloadServiceController = object : DownloadServiceController {
        override fun ensureServiceRunning() {
            val intent = Intent(context, DownloadService::class.java)
                .setAction(DownloadServiceCommands.ACTION_START)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                // Android 12+ refuses background FGS starts: surface it with
                // a notification instead of dropping the start silently.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is android.app.ForegroundServiceStartNotAllowedException
                ) {
                    postScheduleBlockedNotification(context)
                }
            }
        }
    }

    /**
     * Tells the user the scheduled start needs the app opened. Strings are
     * inline here because this module owns no string resources; move them to
     * res/values if the wording ever needs translating.
     */
    private fun postScheduleBlockedNotification(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    SCHEDULE_CHANNEL_ID,
                    "Download schedule",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
        val launchIntent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val notification = NotificationCompat.Builder(context, SCHEDULE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("Scheduled downloads couldn't start")
            .setContentText("Open Vertex to resume your scheduled downloads.")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        manager.notify(SCHEDULE_BLOCKED_NOTIFICATION_ID, notification)
    }

    private const val SCHEDULE_CHANNEL_ID = "download_schedule"
    private const val SCHEDULE_BLOCKED_NOTIFICATION_ID = 9001
}
