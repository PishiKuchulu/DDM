package com.vertex.dm.service.download.di

import android.content.Context
import android.content.Intent
import android.os.Build
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.service.download.DownloadService
import com.vertex.dm.service.download.DownloadServiceCommands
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
