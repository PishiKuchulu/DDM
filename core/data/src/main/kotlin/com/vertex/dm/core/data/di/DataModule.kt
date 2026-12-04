package com.vertex.dm.core.data.di

import com.vertex.dm.core.data.conditions.DeviceConditionsMonitor
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.DownloadRepositoryImpl
import com.vertex.dm.core.data.repository.FileRepository
import com.vertex.dm.core.data.repository.FileRepositoryImpl
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.data.repository.SettingsRepositoryImpl
import com.vertex.dm.core.data.repository.TorrentRepository
import com.vertex.dm.core.data.repository.TorrentRepositoryImpl
import com.vertex.dm.core.datastore.SettingsDataStore
import com.vertex.dm.core.downloader.engine.EngineConfig
import com.vertex.dm.core.downloader.engine.EngineConfigSource
import com.vertex.dm.core.downloader.engine.EngineConditionsSource
import com.vertex.dm.core.torrent.engine.TorrentSessionManager
import com.vertex.dm.core.torrent.parser.TorrentMetadataParser
import com.vertex.dm.core.network.proxy.ProxySettingsProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindDownloadRepository(impl: DownloadRepositoryImpl): DownloadRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindFileRepository(impl: FileRepositoryImpl): FileRepository

    @Binds
    @Singleton
    abstract fun bindTorrentRepository(impl: TorrentRepositoryImpl): TorrentRepository

    @Binds
    @Singleton
    abstract fun bindEngineConditionsSource(impl: DeviceConditionsMonitor): EngineConditionsSource

    companion object {

        @Provides
        @Singleton
        fun provideTorrentMetadataParser(): TorrentMetadataParser = TorrentMetadataParser()

        @Provides
        @Singleton
        fun provideTorrentSessionManager(): TorrentSessionManager = TorrentSessionManager()

        @Provides
        @Singleton
        fun provideTorrentEngine(
            @ApplicationContext context: android.content.Context,
            sessionManager: TorrentSessionManager,
            cacheLocation: com.vertex.dm.core.common.cache.CacheLocationSource,
        ): com.vertex.dm.core.torrent.engine.TorrentEngine =
            com.vertex.dm.core.torrent.engine.TorrentEngine(context, sessionManager, cacheLocation)

        @Provides
        @Singleton
        fun provideEngineConfigSource(
            settingsRepository: SettingsRepository,
        ): EngineConfigSource = EngineConfigSourceImpl(settingsRepository)

        @Provides
        @Singleton
        fun provideProxySettingsProvider(
            settingsRepository: SettingsRepository,
        ): ProxySettingsProvider = ProxySettingsProviderImpl(settingsRepository)
    }
}

/**
 * Bridges user settings (DataStore) into engine runtime configuration.
 * The mapping lives in [toEngineConfig] (unit-tested) so the DI wrapper stays
 * a one-liner.
 */
private class EngineConfigSourceImpl(
    settings: SettingsRepository,
) : EngineConfigSource {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val config: StateFlow<EngineConfig> = settings.preferences
        .map { it.toEngineConfig() }
        .stateIn(scope, SharingStarted.Eagerly, EngineConfig())
}

/** Maps a preferences snapshot into the engine's runtime configuration. */
fun com.vertex.dm.core.datastore.UserPreferences.toEngineConfig(): EngineConfig =
    EngineConfig(
        maxConcurrentDownloads = maxActiveDownloads,
        maxConnectionsPerServer = maxConnectionsPerServer,
        globalSpeedLimitBps = globalSpeedLimitBps,
        networkPolicy = networkPolicy,
        pauseOnLowBattery = pauseOnLowBattery,
        lowBatteryThresholdPercent = lowBatteryThresholdPercent,
        downloadOnlyWhileCharging = downloadOnlyWhileCharging,
        minFreeStorageBytes = minFreeStorageMb * 1024 * 1024,
        autoResume = autoResume,
        autoRetry = autoRetry,
        autoRemoveCompletedDownloads = autoRemoveCompletedDownloads,
        autoExtractArchives = autoExtractArchives,
        useServerTimeForFileCreation = useServerTimeForFileCreation,
        scheduleStartMinutes = scheduleStartMinutes,
        scheduleEndMinutes = scheduleEndMinutes,
        scheduleDaysMask = scheduleDaysMask,
        scheduleWifiOnly = scheduleWifiOnly,
        conflictPolicy = filenameConflictPolicy,
        defaultBufferSizeKb = bufferSizeKb,
        defaultMaxRetries = defaultMaxRetries,
        connectTimeoutSeconds = connectTimeoutSeconds,
        readTimeoutSeconds = readTimeoutSeconds,
        seedEnabled = seedEnabled,
        seedRatioLimit = seedRatioLimit,
        seedTimeLimitMinutes = seedTimeLimitMinutes,
        proxy = proxy,
        torrentDhtEnabled = torrentDhtEnabled,
        torrentUploadLimitBps = torrentUploadLimitBps,
    )

/**
 * Bridges the persisted proxy configuration into the network layer. OkHttp's
 * [DynamicProxySelector][com.vertex.dm.core.network.proxy.DynamicProxySelector]
 * reads [settings] per connection, so proxy edits apply immediately.
 */
private class ProxySettingsProviderImpl(
    settings: SettingsRepository,
) : ProxySettingsProvider {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val settings: StateFlow<com.vertex.dm.core.common.ProxySettings> =
        settings.preferences
            .map { it.proxy }
            .stateIn(scope, SharingStarted.Eagerly, com.vertex.dm.core.common.ProxySettings())
}
