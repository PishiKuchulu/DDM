package com.vertex.dm.feature.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.datastore.ThemeModePref
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.storage.SafHelper
import com.vertex.dm.core.data.scheduler.DownloadScheduleWorker
import com.vertex.dm.core.datastore.CookieStore
import com.vertex.dm.core.datastore.PinCredentialStore
import com.vertex.dm.core.datastore.AppLockMode
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SettingsEvent {
    data object HistoryCleared : SettingsEvent
    data object SettingsReset : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val downloadsRepository: com.vertex.dm.core.data.repository.DownloadRepository,
    private val fileRepository: com.vertex.dm.core.data.repository.FileRepository,
    private val safHelper: SafHelper,
    private val cookieStore: CookieStore,
    private val pinCredentialStore: PinCredentialStore,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    val uiState: StateFlow<UserPreferences> = settings.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    private val eventsInternal = MutableSharedFlow<SettingsEvent>()
    val events: SharedFlow<SettingsEvent> = eventsInternal.asSharedFlow()

    // General
    fun setTheme(mode: ThemeModePref) = launch { settings.setThemeMode(mode) }
    fun setDynamicColor(enabled: Boolean) = launch { settings.setDynamicColor(enabled) }
    fun setLanguage(tag: String) = launch { settings.setLanguageTag(tag) }
    fun setConflictPolicy(policy: ConflictPolicy) = launch { settings.setConflictPolicy(policy) }
    fun onDefaultFolderPicked(uri: android.net.Uri) {
        safHelper.persistTreePermission(uri)
        launch { settings.setDefaultSaveLocation(uri.toString()) }
    }

    fun resetDefaultFolder() = launch { settings.setDefaultSaveLocation(null) }

    // Downloads
    fun setMaxActive(count: Int) = launch { settings.setMaxActiveDownloads(count) }
    fun setDefaultConnections(count: Int) = launch { settings.setDefaultConnections(count) }
    fun setMaxConnectionsPerServer(count: Int) = launch { settings.setMaxConnectionsPerServer(count) }
    fun setGlobalSpeedLimit(kbps: Int) =
        launch { settings.setGlobalSpeedLimit(kbps.toLong() * 1024) }

    fun setAutoResume(enabled: Boolean) = launch { settings.setAutoResume(enabled) }
    fun setAutoRetry(enabled: Boolean) = launch { settings.setAutoRetry(enabled) }
    fun setDefaultMaxRetries(count: Int) = launch { settings.setDefaultMaxRetries(count) }
    fun setShowCompleted(enabled: Boolean) = launch { settings.setShowCompletedNotification(enabled) }
    fun setAutoDismissSeconds(seconds: Int) =
        launch { settings.setAutoDismissSeconds(seconds) }

    fun setAutoRemoveDeletedFiles(enabled: Boolean) =
        launch { settings.setAutoRemoveDeletedFiles(enabled) }
    fun setAutoRemoveCompletedDownloads(enabled: Boolean) =
        launch { settings.setAutoRemoveCompletedDownloads(enabled) }
    fun setDoNotDownloadWebPages(enabled: Boolean) =
        launch { settings.setDoNotDownloadWebPages(enabled) }
    fun setSchedule(start: Int, end: Int, daysMask: Int, wifiOnly: Boolean) = launch {
        settings.setSchedule(start, end, daysMask, wifiOnly)
        DownloadScheduleWorker.schedule(appContext)
    }

    fun setUseServerTime(enabled: Boolean) =
        launch { settings.setUseServerTimeForFileCreation(enabled) }

    fun setAutoExtractArchives(enabled: Boolean) = launch { settings.setAutoExtractArchives(enabled) }

    fun importCookies(uri: Uri) = launch {
        val text = runCatching { appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            ?: return@launch
        cookieStore.importNetscape(text)
    }

    fun importCookieHeader(domain: String, header: String) = launch {
        cookieStore.importCookieHeader(domain, header)
    }

    // Network
    fun setNetworkPolicy(policy: NetworkPolicy) = launch { settings.setNetworkPolicy(policy) }

    // Proxy
    fun setProxyMode(mode: ProxyMode) = launch {
        settings.setProxy(uiState.value.proxy.copy(mode = mode))
    }

    fun setProxyType(type: ProxyType) = launch {
        settings.setProxy(uiState.value.proxy.copy(type = type))
    }

    fun setProxyHost(host: String) = launch {
        settings.setProxy(uiState.value.proxy.copy(host = host.trim()))
    }

    fun setProxyPort(port: Int) = launch {
        val clamped = port.coerceIn(1, 65535)
        settings.setProxy(uiState.value.proxy.copy(port = clamped))
    }

    fun setProxyCredentials(username: String?, password: String?) = launch {
        settings.setProxy(
            uiState.value.proxy.copy(
                username = username?.trim()?.takeIf { it.isNotEmpty() },
                password = password?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    // Battery & storage
    fun setPauseOnLowBattery(enabled: Boolean) = launch { settings.setPauseOnLowBattery(enabled) }
    fun setLowBatteryThreshold(percent: Int) = launch { settings.setLowBatteryThreshold(percent) }
    fun setOnlyWhileCharging(enabled: Boolean) =
        launch { settings.setDownloadOnlyWhileCharging(enabled) }

    fun setMinFreeStorage(mb: Long) = launch { settings.setMinFreeStorageMb(mb) }

    // Privacy
    fun setClipboardSuggestion(enabled: Boolean) =
        launch { settings.setClipboardSuggestion(enabled) }

    fun setAnalytics(enabled: Boolean) = launch { settings.setAnalyticsOptIn(enabled) }
    fun setCrashReporting(enabled: Boolean) = launch { settings.setCrashReportingOptIn(enabled) }

    fun setAppLockPin(pin: String) = launch {
        settings.setAppLockPin(pinCredentialStore.createVerifier(pin))
    }

    fun clearAppLock() = launch { settings.clearAppLock() }

    fun setAppLockBiometric(enabled: Boolean) = launch {
        settings.setAppLockBiometric(enabled)
        if (enabled) settings.setAppLockMode(AppLockMode.PIN)
    }
    fun setHistoryRetention(days: Int) = launch { settings.setHistoryRetentionDays(days) }

    // Advanced
    fun setUserAgent(agent: String) = launch { settings.setUserAgent(agent) }
    fun setConnectTimeout(seconds: Int) = launch { settings.setConnectTimeout(seconds) }
    fun setReadTimeout(seconds: Int) = launch { settings.setReadTimeout(seconds) }
    fun setBufferSize(kb: Int) = launch { settings.setBufferSizeKb(kb) }
    fun setReduceMotion(enabled: Boolean) = launch { settings.setReduceMotion(enabled) }

    fun clearHistory() = launch {
        fileRepository.clearHistory()
        downloadsRepository.clearHistory()
        eventsInternal.emit(SettingsEvent.HistoryCleared)
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
