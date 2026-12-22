package com.vertex.dm.core.data.di

import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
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
import com.vertex.dm.core.network.NetworkSecurityPolicyProvider
import com.vertex.dm.core.network.dns.DnsMode
import com.vertex.dm.core.network.dns.DnsSettings
import com.vertex.dm.core.network.dns.DnsSettingsProvider
import com.vertex.dm.core.network.proxy.ProxySettingsProvider
import com.vertex.dm.core.torrent.engine.LibTorrentEngine
import com.vertex.dm.core.torrent.engine.TorrentEngine
import com.vertex.dm.core.torrent.engine.TorrentSessionManager
import com.vertex.dm.core.torrent.model.TorrentConfig
import com.vertex.dm.core.torrent.model.TorrentEncryptionMode
import com.vertex.dm.core.torrent.model.TorrentProxyConfig
import com.vertex.dm.core.torrent.parser.TorrentMetadataParser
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
        ): TorrentEngine = LibTorrentEngine(context, sessionManager)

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

        @Provides
        @Singleton
        fun provideDnsSettingsProvider(
            settingsRepository: SettingsRepository,
        ): DnsSettingsProvider = DnsSettingsProviderImpl(settingsRepository)

        @Provides
        @Singleton
        fun provideNetworkSecurityPolicyProvider(
            settingsRepository: SettingsRepository,
        ): NetworkSecurityPolicyProvider = NetworkSecurityPolicyProviderImpl(settingsRepository)
    }
}

private class EngineConfigSourceImpl(
    settings: SettingsRepository,
) : EngineConfigSource {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val config: StateFlow<EngineConfig> = settings.preferences
        .map { it.toEngineConfig() }
        .stateIn(scope, SharingStarted.Eagerly, EngineConfig())
}

/** Maps a preferences snapshot into the engine's runtime configuration. */
fun com.vertex.dm.core.datastore.UserPreferences.toEngineConfig(): EngineConfig {
    val torrentProxy = if (proxy.mode == ProxyMode.MANUAL && proxy.isUsable) {
        TorrentProxyConfig(
            type = when (proxy.type) {
                ProxyType.SOCKS5 -> TorrentProxyConfig.Type.SOCKS5
                ProxyType.HTTP, ProxyType.HTTPS -> TorrentProxyConfig.Type.HTTP
            },
            host = proxy.host.trim(),
            port = proxy.port,
            username = proxy.username,
            password = proxy.password,
        )
    } else {
        TorrentProxyConfig()
    }
    return EngineConfig(
        maxConcurrentDownloads = maxActiveDownloads,
        maxConnectionsPerServer = maxConnectionsPerServer,
        globalSpeedLimitBps = globalSpeedLimitBps,
        mobileSpeedLimitBps = mobileSpeedLimitBps,
        networkPolicy = networkPolicy,
        honorDataSaver = honorDataSaver,
        pauseOnLowBattery = pauseOnLowBattery,
        lowBatteryThresholdPercent = lowBatteryThresholdPercent,
        downloadOnlyWhileCharging = downloadOnlyWhileCharging,
        minFreeStorageBytes = minFreeStorageMb * 1024 * 1024,
        autoResume = autoResume,
        autoRetry = autoRetry,
        autoRemoveCompletedDownloads = autoRemoveCompletedDownloads,
        autoExtractArchives = autoExtractArchives,
        useServerTimeForFileCreation = useServerTimeForFileCreation,
        folderTemplate = folderTemplate,
        doNotDownloadWebPages = doNotDownloadWebPages,
        scheduleStartMinutes = scheduleStartMinutes,
        scheduleEndMinutes = scheduleEndMinutes,
        scheduleDaysMask = scheduleDaysMask,
        scheduleWifiOnly = scheduleWifiOnly,
        conflictPolicy = filenameConflictPolicy,
        defaultBufferSizeKb = bufferSizeKb,
        defaultMaxRetries = defaultMaxRetries,
        connectTimeoutSeconds = connectTimeoutSeconds,
        readTimeoutSeconds = readTimeoutSeconds,
        torrentConfig = TorrentConfig(
            enableDht = torrentEnableDht,
            enablePex = torrentEnablePex,
            enableUpnp = torrentEnableUpnp,
            enableUtp = torrentEnableUtp,
            enableLsd = torrentEnableLsd,
            encryptionMode = TorrentEncryptionMode.fromName(torrentEncryptionMode),
            seedingEnabled = torrentSeedingEnabled,
            maxSeedRatio = torrentMaxSeedRatio,
            maxSeedMinutes = torrentMaxSeedMinutes,
            uploadLimitBps = torrentUploadLimitBps,
            maxConnections = torrentMaxConnections,
            bindInterface = torrentBindInterface,
            proxy = torrentProxy,
        ),
        torrentRequireVpn = torrentRequireVpn,
    )
}

private class ProxySettingsProviderImpl(
    settings: SettingsRepository,
) : ProxySettingsProvider {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val settings: StateFlow<com.vertex.dm.core.common.ProxySettings> =
        settings.preferences
            .map { it.proxy }
            .stateIn(scope, SharingStarted.Eagerly, com.vertex.dm.core.common.ProxySettings())
}

private class DnsSettingsProviderImpl(
    settingsRepo: SettingsRepository,
) : DnsSettingsProvider {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val settings: StateFlow<DnsSettings> =
        settingsRepo.preferences
            .map { prefs ->
                val mode = DnsMode.entries.firstOrNull { it.name.equals(prefs.dnsMode, ignoreCase = true) }
                    ?: DnsMode.SYSTEM
                DnsSettings(mode = mode, customDohUrl = prefs.customDohUrl)
            }
            .stateIn(scope, SharingStarted.Eagerly, DnsSettings())
}

private class NetworkSecurityPolicyProviderImpl(
    settingsRepo: SettingsRepository,
) : NetworkSecurityPolicyProvider {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val blockCleartextHttp: StateFlow<Boolean> =
        settingsRepo.preferences
            .map { it.blockCleartextHttp }
            .stateIn(scope, SharingStarted.Eagerly, false)
}
