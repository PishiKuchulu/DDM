package com.vertex.dm.core.data.repository

import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.datastore.SettingsDataStore
import com.vertex.dm.core.datastore.AppLockMode
import com.vertex.dm.core.datastore.PinRecord
import com.vertex.dm.core.datastore.PostCompletionAction
import com.vertex.dm.core.datastore.ThemeModePref
import com.vertex.dm.core.datastore.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Typed facade over the DataStore-backed settings. */
interface SettingsRepository {
    val preferences: Flow<UserPreferences>
    suspend fun current(): UserPreferences

    suspend fun setThemeMode(mode: ThemeModePref)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setOnboardingCompleted()
    suspend fun setDefaultSaveLocation(uri: String?)
    suspend fun setConflictPolicy(policy: ConflictPolicy)
    suspend fun setLanguageTag(tag: String)
    suspend fun setMaxActiveDownloads(count: Int)
    suspend fun setDefaultConnections(count: Int)
    suspend fun setMaxConnectionsPerServer(count: Int)
    suspend fun setGlobalSpeedLimit(bps: Long)
    suspend fun setMobileSpeedLimit(bps: Long)
    suspend fun setAutoResume(enabled: Boolean)
    suspend fun setAutoRetry(enabled: Boolean)
    suspend fun setDefaultMaxRetries(count: Int)
    suspend fun setShowCompletedNotification(enabled: Boolean)
    suspend fun setNotifySoundOnComplete(enabled: Boolean)
    suspend fun setNotifyVibrateOnComplete(enabled: Boolean)
    suspend fun setAutoDismissSeconds(seconds: Int)
    suspend fun setAutoRemoveDeletedFiles(enabled: Boolean)
    suspend fun setAutoRemoveCompletedDownloads(enabled: Boolean)
    suspend fun setDoNotDownloadWebPages(enabled: Boolean)
    suspend fun setUseServerTimeForFileCreation(enabled: Boolean)
    suspend fun setFolderTemplate(template: String)
    suspend fun setPostCompletionAction(action: PostCompletionAction)
    suspend fun setSchedule(start: Int, end: Int, daysMask: Int, wifiOnly: Boolean)
    suspend fun setProxy(settings: ProxySettings)
    suspend fun setAutoExtractArchives(enabled: Boolean)
    suspend fun setNetworkPolicy(policy: NetworkPolicy)
    suspend fun setHonorDataSaver(enabled: Boolean)
    suspend fun setDnsMode(mode: String)
    suspend fun setCustomDohUrl(url: String)
    suspend fun setBlockCleartextHttp(enabled: Boolean)
    suspend fun setTorrentEnableDht(enabled: Boolean)
    suspend fun setTorrentEnablePex(enabled: Boolean)
    suspend fun setTorrentEnableUpnp(enabled: Boolean)
    suspend fun setTorrentEnableUtp(enabled: Boolean)
    suspend fun setTorrentEnableLsd(enabled: Boolean)
    suspend fun setTorrentEncryptionMode(mode: String)
    suspend fun setTorrentSeedingEnabled(enabled: Boolean)
    suspend fun setTorrentMaxSeedRatio(ratio: Float)
    suspend fun setTorrentMaxSeedMinutes(minutes: Int)
    suspend fun setTorrentUploadLimit(bps: Long)
    suspend fun setTorrentMaxConnections(count: Int)
    suspend fun setTorrentRequireVpn(enabled: Boolean)
    suspend fun setTorrentBindInterface(iface: String)
    suspend fun setTorrentLegalAccepted(accepted: Boolean)
    suspend fun setBrowserAdBlockEnabled(enabled: Boolean)
    suspend fun setBrowserSearchEngine(urlPrefix: String)
    suspend fun setPauseOnLowBattery(enabled: Boolean)
    suspend fun setLowBatteryThreshold(percent: Int)
    suspend fun setDownloadOnlyWhileCharging(enabled: Boolean)
    suspend fun setMinFreeStorageMb(mb: Long)
    suspend fun setClipboardSuggestion(enabled: Boolean)
    suspend fun setHistoryRetentionDays(days: Int)
    suspend fun setAnalyticsOptIn(enabled: Boolean)
    suspend fun setCrashReportingOptIn(enabled: Boolean)
    suspend fun setFlagSecureEnabled(enabled: Boolean)
    suspend fun setAppLockMode(mode: AppLockMode)
    suspend fun setAppLockPin(record: PinRecord)
    suspend fun clearAppLock()
    suspend fun setAppLockBiometric(enabled: Boolean)
    suspend fun setAutomationApi(enabled: Boolean, rawToken: String?)
    suspend fun setUserAgent(agent: String)
    suspend fun setConnectTimeout(seconds: Int)
    suspend fun setReadTimeout(seconds: Int)
    suspend fun setBufferSizeKb(kb: Int)
    suspend fun setReduceMotion(enabled: Boolean)
    suspend fun resetAllToDefaults()
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val dataStore: SettingsDataStore,
) : SettingsRepository {

    override val preferences: Flow<UserPreferences> = dataStore.preferences

    override suspend fun current(): UserPreferences = dataStore.preferences.first()

    override suspend fun setThemeMode(mode: ThemeModePref) = dataStore.setThemeMode(mode)
    override suspend fun setDynamicColor(enabled: Boolean) = dataStore.setDynamicColor(enabled)
    override suspend fun setOnboardingCompleted() = dataStore.setOnboardingCompleted()
    override suspend fun setDefaultSaveLocation(uri: String?) = dataStore.setDefaultSaveLocation(uri)
    override suspend fun setConflictPolicy(policy: ConflictPolicy) = dataStore.setConflictPolicy(policy)
    override suspend fun setLanguageTag(tag: String) = dataStore.setLanguageTag(tag)
    override suspend fun setMaxActiveDownloads(count: Int) = dataStore.setMaxActiveDownloads(count)
    override suspend fun setDefaultConnections(count: Int) = dataStore.setDefaultConnections(count)
    override suspend fun setMaxConnectionsPerServer(count: Int) = dataStore.setMaxConnectionsPerServer(count)
    override suspend fun setGlobalSpeedLimit(bps: Long) = dataStore.setGlobalSpeedLimit(bps)
    override suspend fun setMobileSpeedLimit(bps: Long) = dataStore.setMobileSpeedLimit(bps)
    override suspend fun setAutoResume(enabled: Boolean) = dataStore.setAutoResume(enabled)
    override suspend fun setAutoRetry(enabled: Boolean) = dataStore.setAutoRetry(enabled)
    override suspend fun setDefaultMaxRetries(count: Int) = dataStore.setDefaultMaxRetries(count)
    override suspend fun setShowCompletedNotification(enabled: Boolean) =
        dataStore.setShowCompletedNotification(enabled)
    override suspend fun setNotifySoundOnComplete(enabled: Boolean) = dataStore.setNotifySoundOnComplete(enabled)
    override suspend fun setNotifyVibrateOnComplete(enabled: Boolean) = dataStore.setNotifyVibrateOnComplete(enabled)

    override suspend fun setAutoDismissSeconds(seconds: Int) =
        dataStore.setAutoDismissSeconds(seconds)

    override suspend fun setAutoRemoveDeletedFiles(enabled: Boolean) =
        dataStore.setAutoRemoveDeletedFiles(enabled)
    override suspend fun setAutoRemoveCompletedDownloads(enabled: Boolean) =
        dataStore.setAutoRemoveCompletedDownloads(enabled)
    override suspend fun setDoNotDownloadWebPages(enabled: Boolean) =
        dataStore.setDoNotDownloadWebPages(enabled)
    override suspend fun setUseServerTimeForFileCreation(enabled: Boolean) =
        dataStore.setUseServerTimeForFileCreation(enabled)
    override suspend fun setFolderTemplate(template: String) = dataStore.setFolderTemplate(template)
    override suspend fun setPostCompletionAction(action: PostCompletionAction) = dataStore.setPostCompletionAction(action)
    override suspend fun setSchedule(start: Int, end: Int, daysMask: Int, wifiOnly: Boolean) =
        dataStore.setSchedule(start, end, daysMask, wifiOnly)

    override suspend fun setProxy(settings: ProxySettings) = dataStore.setProxy(settings)

    override suspend fun setAutoExtractArchives(enabled: Boolean) = dataStore.setAutoExtractArchives(enabled)
    override suspend fun setNetworkPolicy(policy: NetworkPolicy) = dataStore.setNetworkPolicy(policy)
    override suspend fun setHonorDataSaver(enabled: Boolean) = dataStore.setHonorDataSaver(enabled)
    override suspend fun setDnsMode(mode: String) = dataStore.setDnsMode(mode)
    override suspend fun setCustomDohUrl(url: String) = dataStore.setCustomDohUrl(url)
    override suspend fun setBlockCleartextHttp(enabled: Boolean) = dataStore.setBlockCleartextHttp(enabled)
    override suspend fun setTorrentEnableDht(enabled: Boolean) = dataStore.setTorrentEnableDht(enabled)
    override suspend fun setTorrentEnablePex(enabled: Boolean) = dataStore.setTorrentEnablePex(enabled)
    override suspend fun setTorrentEnableUpnp(enabled: Boolean) = dataStore.setTorrentEnableUpnp(enabled)
    override suspend fun setTorrentEnableUtp(enabled: Boolean) = dataStore.setTorrentEnableUtp(enabled)
    override suspend fun setTorrentEnableLsd(enabled: Boolean) = dataStore.setTorrentEnableLsd(enabled)
    override suspend fun setTorrentEncryptionMode(mode: String) = dataStore.setTorrentEncryptionMode(mode)
    override suspend fun setTorrentSeedingEnabled(enabled: Boolean) = dataStore.setTorrentSeedingEnabled(enabled)
    override suspend fun setTorrentMaxSeedRatio(ratio: Float) = dataStore.setTorrentMaxSeedRatio(ratio)
    override suspend fun setTorrentMaxSeedMinutes(minutes: Int) = dataStore.setTorrentMaxSeedMinutes(minutes)
    override suspend fun setTorrentUploadLimit(bps: Long) = dataStore.setTorrentUploadLimit(bps)
    override suspend fun setTorrentMaxConnections(count: Int) = dataStore.setTorrentMaxConnections(count)
    override suspend fun setTorrentRequireVpn(enabled: Boolean) = dataStore.setTorrentRequireVpn(enabled)
    override suspend fun setTorrentBindInterface(iface: String) = dataStore.setTorrentBindInterface(iface)
    override suspend fun setTorrentLegalAccepted(accepted: Boolean) = dataStore.setTorrentLegalAccepted(accepted)
    override suspend fun setBrowserAdBlockEnabled(enabled: Boolean) = dataStore.setBrowserAdBlockEnabled(enabled)
    override suspend fun setBrowserSearchEngine(urlPrefix: String) = dataStore.setBrowserSearchEngine(urlPrefix)
    override suspend fun setPauseOnLowBattery(enabled: Boolean) =
        dataStore.setPauseOnLowBattery(enabled)

    override suspend fun setLowBatteryThreshold(percent: Int) =
        dataStore.setLowBatteryThreshold(percent)

    override suspend fun setDownloadOnlyWhileCharging(enabled: Boolean) =
        dataStore.setDownloadOnlyWhileCharging(enabled)

    override suspend fun setMinFreeStorageMb(mb: Long) = dataStore.setMinFreeStorageMb(mb)
    override suspend fun setClipboardSuggestion(enabled: Boolean) =
        dataStore.setClipboardSuggestion(enabled)

    override suspend fun setHistoryRetentionDays(days: Int) = dataStore.setHistoryRetentionDays(days)
    override suspend fun setAnalyticsOptIn(enabled: Boolean) = dataStore.setAnalyticsOptIn(enabled)
    override suspend fun setCrashReportingOptIn(enabled: Boolean) = dataStore.setCrashReportingOptIn(enabled)
    override suspend fun setFlagSecureEnabled(enabled: Boolean) = dataStore.setFlagSecureEnabled(enabled)
    override suspend fun setAppLockMode(mode: AppLockMode) = dataStore.setAppLockMode(mode)
    override suspend fun setAppLockPin(record: PinRecord) = dataStore.setAppLockPin(record)
    override suspend fun clearAppLock() = dataStore.clearAppLock()
    override suspend fun setAppLockBiometric(enabled: Boolean) = dataStore.setAppLockBiometric(enabled)
    override suspend fun setAutomationApi(enabled: Boolean, rawToken: String?) =
        dataStore.setAutomationApi(enabled, rawToken)
    override suspend fun setUserAgent(agent: String) = dataStore.setUserAgent(agent)
    override suspend fun setConnectTimeout(seconds: Int) = dataStore.setConnectTimeout(seconds)
    override suspend fun setReadTimeout(seconds: Int) = dataStore.setReadTimeout(seconds)
    override suspend fun setBufferSizeKb(kb: Int) = dataStore.setBufferSizeKb(kb)
    override suspend fun setReduceMotion(enabled: Boolean) = dataStore.setReduceMotion(enabled)
    override suspend fun resetAllToDefaults() = dataStore.resetAllToDefaults()
}
