package com.vertex.dm.service.download.di

import android.content.Context
import android.content.Intent
import android.os.Build
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.service.download.DownloadService
import com.vertex.dm.service.download.DownloadServiceCommands
import com.vertex.dm.service.download.UserInitiatedDownloadJobService
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Bridges core:data's [DownloadServiceController] abstraction to the foreground
 * service and Android 14+ User-Initiated Data Transfer (UIDT) jobs without
 * creating a Gradle dependency cycle (BG-01, BG-02, BG-06).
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
            // Schedule Android 14+ UIDT job when available so long user-initiated
            // transfers are exempt from ordinary job quotas.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching { UserInitiatedDownloadJobService.schedule(context) }
            }
            val intent = Intent(context, DownloadService::class.java)
                .setAction(DownloadServiceCommands.ACTION_START)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}
