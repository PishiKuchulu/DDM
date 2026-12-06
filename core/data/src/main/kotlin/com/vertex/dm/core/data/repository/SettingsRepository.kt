package com.vertex.dm.core.data.repository

import com.vertex.dm.core.common.AtelierAccent
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.datastore.SettingsDataStore
import com.vertex.dm.core.datastore.AppLockMode
import com.vertex.dm.core.datastore.PinRecord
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
    suspend fun setAccent(accent: AtelierAccent)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setOnboardingCompleted()
    suspend fun setDefaultSaveLocation(uri: String?)
    suspend fun setConflictPolicy(policy: ConflictPolicy)
    suspend fun setLanguageTag(tag: String)
    suspend fun setMaxActiveDownloads(count: Int)
    suspend fun setDefaultConnections(count: Int)
    suspend fun setMaxConnectionsPerServer(count: Int)
    suspend fun setGlobalSpeedLimit(bps: Long)
    suspend fun setAutoResume(enabled: Boolean)
    suspend fun setAutoRetry(enabled: Boolean)
    suspend fun setDefaultMaxRetries(count: Int)
    suspend fun setShowCompletedNotification(enabled: Boolean)
    suspend fun setAutoDismissSeconds(seconds: Int)
    suspend fun setAutoRemoveDeletedFiles(enabled: Boolean)
    suspend fun setAutoRemoveCompletedDownloads(enabled: Boolean)
    suspend fun setDoNotDownloadWebPages(enabled: Boolean)
    suspend fun setUseServerTimeForFileCreation(enabled: Boolean)
    suspend fun setSchedule(start: Int, end: Int, daysMask: Int, wifiOnly: Boolean)
    suspend fun setProxy(settings: ProxySettings)
    suspend fun setAutoExtractArchives(enabled: Boolean)
    suspend fun setNetworkPolicy(policy: NetworkPolicy)
    suspend fun setPauseOnLowBattery(enabled: Boolean)
    suspend fun setLowBatteryThreshold(percent: Int)
    suspend fun setDownloadOnlyWhileCharging(enabled: Boolean)
    suspend fun setMinFreeStorageMb(mb: Long)
    suspend fun setCacheLocationMode(mode: com.vertex.dm.core.common.cache.CacheLocationMode)
    suspend fun setCacheLocationCustomPath(path: String?)
    suspend fun setCacheLocationCustomFolderUri(uri: String?)
    suspend fun setClipboardSuggestion(enabled: Boolean)
    suspend fun setHistoryRetentionDays(days: Int)
    suspend fun setAnalyticsOptIn(enabled: Boolean)
    suspend fun setCrashReportingOptIn(enabled: Boolean)
    suspend fun setAppLockMode(mode: AppLockMode)
    suspend fun setAppLockPin(record: PinRecord)
    suspend fun clearAppLock()
    suspend fun setAppLockBiometric(enabled: Boolean)
    suspend fun setAppLockLockoutState(failedAttempts: Int, lockoutCount: Int, lockoutUntilMs: Long)
    suspend fun recordFailedPinAttempt(maxAttempts: Int, baseLockoutSeconds: Long, maxLockoutSeconds: Long): Long
    suspend fun clearAppLockLockout()
    suspend fun setUserAgent(agent: String)
    suspend fun setConnectTimeout(seconds: Int)
    suspend fun setReadTimeout(seconds: Int)
    suspend fun setBufferSizeKb(kb: Int)
    suspend fun setReduceMotion(enabled: Boolean)
    suspend fun setSeedEnabled(enabled: Boolean)
    suspend fun setSeedRatioLimit(ratio: Float)
    suspend fun setSeedTimeLimitMinutes(minutes: Long)
    suspend fun setTorrentDhtEnabled(enabled: Boolean)
    suspend fun setTorrentUploadLimitBps(bps: Long)
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val dataStore: SettingsDataStore,
) : SettingsRepository {

    override val preferences: Flow<UserPreferences> = dataStore.preferences

    override suspend fun current(): UserPreferences = dataStore.preferences.first()

    override suspend fun setThemeMode(mode: ThemeModePref) = dataStore.setThemeMode(mode)
    override suspend fun setAccent(accent: AtelierAccent) = dataStore.setAccent(accent)
    override suspend fun setDynamicColor(enabled: Boolean) = dataStore.setDynamicColor(enabled)
    override suspend fun setOnboardingCompleted() = dataStore.setOnboardingCompleted()
    override suspend fun setDefaultSaveLocation(uri: String?) = dataStore.setDefaultSaveLocation(uri)
    override suspend fun setConflictPolicy(policy: ConflictPolicy) = dataStore.setConflictPolicy(policy)
    override suspend fun setLanguageTag(tag: String) = dataStore.setLanguageTag(tag)
    override suspend fun setMaxActiveDownloads(count: Int) = dataStore.setMaxActiveDownloads(count)
    override suspend fun setDefaultConnections(count: Int) = dataStore.setDefaultConnections(count)
    override suspend fun setMaxConnectionsPerServer(count: Int) = dataStore.setMaxConnectionsPerServer(count)
    override suspend fun setGlobalSpeedLimit(bps: Long) = dataStore.setGlobalSpeedLimit(bps)
    override suspend fun setAutoResume(enabled: Boolean) = dataStore.setAutoResume(enabled)
    override suspend fun setAutoRetry(enabled: Boolean) = dataStore.setAutoRetry(enabled)
    override suspend fun setDefaultMaxRetries(count: Int) = dataStore.setDefaultMaxRetries(count)
    override suspend fun setShowCompletedNotification(enabled: Boolean) =
        dataStore.setShowCompletedNotification(enabled)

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
    override suspend fun setSchedule(start: Int, end: Int, daysMask: Int, wifiOnly: Boolean) =
        dataStore.setSchedule(start, end, daysMask, wifiOnly)

    override suspend fun setProxy(settings: ProxySettings) = dataStore.setProxy(settings)

    override suspend fun setAutoExtractArchives(enabled: Boolean) = dataStore.setAutoExtractArchives(enabled)
    override suspend fun setNetworkPolicy(policy: NetworkPolicy) = dataStore.setNetworkPolicy(policy)
    override suspend fun setPauseOnLowBattery(enabled: Boolean) =
        dataStore.setPauseOnLowBattery(enabled)

    override suspend fun setLowBatteryThreshold(percent: Int) =
        dataStore.setLowBatteryThreshold(percent)

    override suspend fun setDownloadOnlyWhileCharging(enabled: Boolean) =
        dataStore.setDownloadOnlyWhileCharging(enabled)

    override suspend fun setMinFreeStorageMb(mb: Long) = dataStore.setMinFreeStorageMb(mb)

    override suspend fun setCacheLocationMode(mode: com.vertex.dm.core.common.cache.CacheLocationMode) =
        dataStore.setCacheLocationMode(mode)

    override suspend fun setCacheLocationCustomPath(path: String?) =
        dataStore.setCacheLocationCustomPath(path)

    override suspend fun setCacheLocationCustomFolderUri(uri: String?) =
        dataStore.setCacheLocationCustomFolderUri(uri)
    override suspend fun setClipboardSuggestion(enabled: Boolean) =
        dataStore.setClipboardSuggestion(enabled)

    override suspend fun setHistoryRetentionDays(days: Int) = dataStore.setHistoryRetentionDays(days)
    override suspend fun setAnalyticsOptIn(enabled: Boolean) = dataStore.setAnalyticsOptIn(enabled)
    override suspend fun setCrashReportingOptIn(enabled: Boolean) = dataStore.setCrashReportingOptIn(enabled)
    override suspend fun setAppLockMode(mode: AppLockMode) = dataStore.setAppLockMode(mode)
    override suspend fun setAppLockPin(record: PinRecord) = dataStore.setAppLockPin(record)
    override suspend fun clearAppLock() = dataStore.clearAppLock()
    override suspend fun setAppLockBiometric(enabled: Boolean) = dataStore.setAppLockBiometric(enabled)
    override suspend fun setAppLockLockoutState(failedAttempts: Int, lockoutCount: Int, lockoutUntilMs: Long) =
        dataStore.setAppLockLockoutState(failedAttempts, lockoutCount, lockoutUntilMs)
    override suspend fun recordFailedPinAttempt(maxAttempts: Int, baseLockoutSeconds: Long, maxLockoutSeconds: Long): Long =
        dataStore.recordFailedPinAttempt(maxAttempts, baseLockoutSeconds, maxLockoutSeconds)
    override suspend fun clearAppLockLockout() = dataStore.clearAppLockLockout()
    override suspend fun setUserAgent(agent: String) = dataStore.setUserAgent(agent)
    override suspend fun setConnectTimeout(seconds: Int) = dataStore.setConnectTimeout(seconds)
    override suspend fun setReadTimeout(seconds: Int) = dataStore.setReadTimeout(seconds)
    override suspend fun setBufferSizeKb(kb: Int) = dataStore.setBufferSizeKb(kb)
    override suspend fun setReduceMotion(enabled: Boolean) = dataStore.setReduceMotion(enabled)
    override suspend fun setSeedEnabled(enabled: Boolean) = dataStore.setSeedEnabled(enabled)
    override suspend fun setSeedRatioLimit(ratio: Float) = dataStore.setSeedRatioLimit(ratio)
    override suspend fun setSeedTimeLimitMinutes(minutes: Long) = dataStore.setSeedTimeLimitMinutes(minutes)
    override suspend fun setTorrentDhtEnabled(enabled: Boolean) =
        dataStore.setTorrentDhtEnabled(enabled)
    override suspend fun setTorrentUploadLimitBps(bps: Long) =
        dataStore.setTorrentUploadLimitBps(bps)
}
