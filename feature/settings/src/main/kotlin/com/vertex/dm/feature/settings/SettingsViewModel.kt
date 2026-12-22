package com.vertex.dm.feature.settings

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.webkit.CookieManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.data.backup.BackupManager
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.FileRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.data.scheduler.DownloadScheduleWorker
import com.vertex.dm.core.datastore.AppLockMode
import com.vertex.dm.core.datastore.CookieStore
import com.vertex.dm.core.datastore.PinCredentialStore
import com.vertex.dm.core.datastore.PostCompletionAction
import com.vertex.dm.core.datastore.SettingsDataStore
import com.vertex.dm.core.datastore.ThemeModePref
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.storage.SafHelper
import com.vertex.dm.core.storage.StorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import javax.inject.Inject

sealed interface SettingsEvent {
    data object HistoryCleared : SettingsEvent
    data object SettingsReset : SettingsEvent
    data class Message(val messageRes: Int) : SettingsEvent
    data class BackupRestored(val downloads: Int, val queues: Int) : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val dataStore: SettingsDataStore,
    private val downloadsRepository: DownloadRepository,
    private val fileRepository: FileRepository,
    private val safHelper: SafHelper,
    private val cookieStore: CookieStore,
    private val pinCredentialStore: PinCredentialStore,
    private val backupManager: BackupManager,
    private val storageManager: StorageManager,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    val uiState: StateFlow<UserPreferences> = settings.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    private val cookieCountInternal = MutableStateFlow(0)
    val storedCookieDomainsCount: StateFlow<Int> = cookieCountInternal.asStateFlow()

    private val eventsInternal = MutableSharedFlow<SettingsEvent>()
    val events: SharedFlow<SettingsEvent> = eventsInternal.asSharedFlow()

    init {
        refreshCookieCount()
    }

    private fun refreshCookieCount() = launch {
        cookieCountInternal.value = cookieStore.listDomains().size
    }

    // General
    fun setTheme(mode: ThemeModePref) = launch { settings.setThemeMode(mode) }
    fun setDynamicColor(enabled: Boolean) = launch { settings.setDynamicColor(enabled) }
    fun setLanguage(tag: String) = launch { settings.setLanguageTag(tag) }
    fun setConflictPolicy(policy: ConflictPolicy) = launch { settings.setConflictPolicy(policy) }
    fun onDefaultFolderPicked(uri: Uri) {
        safHelper.persistTreePermission(uri)
        launch { settings.setDefaultSaveLocation(uri.toString()) }
    }
    fun resetDefaultFolder() = launch { settings.setDefaultSaveLocation(null) }

    // Downloads
    fun setMaxActive(count: Int) = launch { settings.setMaxActiveDownloads(count) }
    fun setDefaultConnections(count: Int) = launch { settings.setDefaultConnections(count) }
    fun setMaxConnectionsPerServer(count: Int) = launch { settings.setMaxConnectionsPerServer(count) }
    fun setGlobalSpeedLimit(kbps: Int) = launch { settings.setGlobalSpeedLimit(kbps.coerceAtLeast(0).toLong() * 1024L) }
    fun setMobileSpeedLimit(kbps: Int) = launch { settings.setMobileSpeedLimit(kbps.coerceAtLeast(0).toLong() * 1024L) }
    fun setAutoResume(enabled: Boolean) = launch { settings.setAutoResume(enabled) }
    fun setAutoRetry(enabled: Boolean) = launch { settings.setAutoRetry(enabled) }
    fun setDefaultMaxRetries(count: Int) = launch { settings.setDefaultMaxRetries(count) }
    fun setShowCompleted(enabled: Boolean) = launch { settings.setShowCompletedNotification(enabled) }
    fun setNotifySound(enabled: Boolean) = launch { settings.setNotifySoundOnComplete(enabled) }
    fun setNotifyVibrate(enabled: Boolean) = launch { settings.setNotifyVibrateOnComplete(enabled) }
    fun setAutoDismissSeconds(seconds: Int) = launch { settings.setAutoDismissSeconds(seconds) }
    fun setAutoRemoveDeletedFiles(enabled: Boolean) = launch { settings.setAutoRemoveDeletedFiles(enabled) }
    fun setAutoRemoveCompletedDownloads(enabled: Boolean) = launch { settings.setAutoRemoveCompletedDownloads(enabled) }
    fun setDoNotDownloadWebPages(enabled: Boolean) = launch { settings.setDoNotDownloadWebPages(enabled) }
    fun setUseServerTime(enabled: Boolean) = launch { settings.setUseServerTimeForFileCreation(enabled) }
    fun setAutoExtractArchives(enabled: Boolean) = launch { settings.setAutoExtractArchives(enabled) }
    fun setFolderTemplate(template: String) = launch { settings.setFolderTemplate(template) }
    fun setPostCompletionAction(action: PostCompletionAction) = launch { settings.setPostCompletionAction(action) }

    fun setSchedule(start: Int, end: Int, daysMask: Int, wifiOnly: Boolean) = launch {
        settings.setSchedule(start, end, daysMask, wifiOnly)
        DownloadScheduleWorker.schedule(appContext)
    }

    fun importCookies(uri: Uri) = launch {
        val text = withContext(Dispatchers.IO) {
            runCatching { appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
        } ?: return@launch
        cookieStore.importNetscape(text)
        refreshCookieCount()
        eventsInternal.emit(SettingsEvent.Message(R.string.settings_cookies_imported))
    }

    fun importCookieHeader(domain: String, header: String) = launch {
        cookieStore.importCookieHeader(domain, header)
        refreshCookieCount()
        eventsInternal.emit(SettingsEvent.Message(R.string.settings_cookies_imported))
    }

    fun clearAllCookies() = launch {
        cookieStore.clearAll()
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
        refreshCookieCount()
        eventsInternal.emit(SettingsEvent.Message(R.string.settings_cookies_cleared))
    }

    // Network & DNS
    fun setNetworkPolicy(policy: NetworkPolicy) = launch { settings.setNetworkPolicy(policy) }
    fun setHonorDataSaver(enabled: Boolean) = launch { settings.setHonorDataSaver(enabled) }
    fun setDnsMode(mode: String) = launch { settings.setDnsMode(mode) }
    fun setCustomDohUrl(url: String) = launch { settings.setCustomDohUrl(url) }
    fun setBlockCleartextHttp(enabled: Boolean) = launch { settings.setBlockCleartextHttp(enabled) }

    // Proxy
    fun setProxyMode(mode: ProxyMode) = launch { settings.setProxy(uiState.value.proxy.copy(mode = mode)) }
    fun setProxyType(type: ProxyType) = launch { settings.setProxy(uiState.value.proxy.copy(type = type)) }
    fun setProxyHost(host: String) = launch { settings.setProxy(uiState.value.proxy.copy(host = host.trim())) }
    fun setProxyPort(port: Int) = launch { settings.setProxy(uiState.value.proxy.copy(port = port.coerceIn(1, 65535))) }
    fun setProxyCredentials(username: String?, password: String?) = launch {
        settings.setProxy(
            uiState.value.proxy.copy(
                username = username?.trim()?.takeIf { it.isNotEmpty() },
                password = password?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    // BitTorrent
    fun setTorrentEnableDht(enabled: Boolean) = launch { settings.setTorrentEnableDht(enabled) }
    fun setTorrentEnablePex(enabled: Boolean) = launch { settings.setTorrentEnablePex(enabled) }
    fun setTorrentEnableUpnp(enabled: Boolean) = launch { settings.setTorrentEnableUpnp(enabled) }
    fun setTorrentEnableUtp(enabled: Boolean) = launch { settings.setTorrentEnableUtp(enabled) }
    fun setTorrentEnableLsd(enabled: Boolean) = launch { settings.setTorrentEnableLsd(enabled) }
    fun setTorrentEncryptionMode(mode: String) = launch { settings.setTorrentEncryptionMode(mode) }
    fun setTorrentSeedingEnabled(enabled: Boolean) = launch { settings.setTorrentSeedingEnabled(enabled) }
    fun setTorrentMaxSeedRatio(ratio: Float) = launch { settings.setTorrentMaxSeedRatio(ratio) }
    fun setTorrentMaxSeedMinutes(minutes: Int) = launch { settings.setTorrentMaxSeedMinutes(minutes) }
    fun setTorrentUploadLimitKbps(kbps: Int) = launch { settings.setTorrentUploadLimit(kbps.coerceAtLeast(0).toLong() * 1024L) }
    fun setTorrentMaxConnections(count: Int) = launch { settings.setTorrentMaxConnections(count) }
    fun setTorrentRequireVpn(enabled: Boolean) = launch { settings.setTorrentRequireVpn(enabled) }
    fun setTorrentBindInterface(iface: String) = launch { settings.setTorrentBindInterface(iface) }

    // Browser
    fun setBrowserAdBlockEnabled(enabled: Boolean) = launch { settings.setBrowserAdBlockEnabled(enabled) }
    fun setBrowserSearchEngine(urlPrefix: String) = launch { settings.setBrowserSearchEngine(urlPrefix) }

    // Battery & storage
    fun setPauseOnLowBattery(enabled: Boolean) = launch { settings.setPauseOnLowBattery(enabled) }
    fun setLowBatteryThreshold(percent: Int) = launch { settings.setLowBatteryThreshold(percent) }
    fun setOnlyWhileCharging(enabled: Boolean) = launch { settings.setDownloadOnlyWhileCharging(enabled) }
    fun setMinFreeStorage(mb: Long) = launch { settings.setMinFreeStorageMb(mb) }

    // Privacy & security
    fun setClipboardSuggestion(enabled: Boolean) = launch { settings.setClipboardSuggestion(enabled) }
    fun setFlagSecureEnabled(enabled: Boolean) = launch { settings.setFlagSecureEnabled(enabled) }
    fun setAppLockPin(pin: String) = launch { settings.setAppLockPin(pinCredentialStore.createVerifier(pin)) }
    fun clearAppLock() = launch { settings.clearAppLock() }
    fun setAppLockBiometric(enabled: Boolean) = launch {
        val current = settings.current()
        val hasPin = !current.appLockPinSalt.isNullOrBlank() && !current.appLockPinVerifier.isNullOrBlank()
        if (enabled && !hasPin) {
            settings.setAppLockBiometric(false)
            return@launch
        }
        settings.setAppLockBiometric(enabled)
        if (enabled) settings.setAppLockMode(AppLockMode.PIN)
    }
    fun setHistoryRetention(days: Int) = launch { settings.setHistoryRetentionDays(days) }

    fun wipePrivateBrowsingData() = launch {
        cookieStore.clearAll()
        dataStore.setBrowserHistoryJson(null)
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
        refreshCookieCount()
        eventsInternal.emit(SettingsEvent.Message(R.string.settings_browsing_wiped))
    }

    // Automation API (AUTO-02)
    fun setAutomationApiEnabled(enabled: Boolean) = launch {
        val existingToken = settings.current().automationApiToken
        val token = if (enabled && existingToken.isNullOrBlank()) generateToken() else existingToken
        settings.setAutomationApi(enabled, token)
    }

    fun regenerateAutomationToken() = launch {
        settings.setAutomationApi(uiState.value.automationApiEnabled, generateToken())
        eventsInternal.emit(SettingsEvent.Message(R.string.settings_automation_token_regenerated))
    }

    // Backup & restore (AUTO-01)
    fun exportBackup(uri: Uri, passphrase: String?) = launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val payload = backupManager.exportJson(passphrase?.takeIf { it.isNotBlank() })
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot write backup")
            }.isSuccess
        }
        eventsInternal.emit(
            SettingsEvent.Message(if (ok) R.string.settings_backup_exported else R.string.settings_backup_failed),
        )
    }

    fun importBackup(uri: Uri, passphrase: String?) = launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val raw = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Cannot read backup")
                backupManager.importJson(raw, passphrase?.takeIf { it.isNotBlank() })
            }
        }
        result.onSuccess { summary ->
            eventsInternal.emit(SettingsEvent.BackupRestored(summary.restoredDownloads, summary.restoredQueues))
        }.onFailure {
            eventsInternal.emit(SettingsEvent.Message(R.string.settings_backup_failed))
        }
    }

    // Diagnostics & reset (SET-02, BG-07)
    fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = appContext.getSystemService(PowerManager::class.java)
        return pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
    }

    fun buildDiagnosticsReport(): String {
        val prefs = uiState.value
        val freeSpace = TimeUtils.formatBytes(storageManager.freeBytesAtPrivateDir())
        return buildString {
            appendLine("Dragon Download Manager (DDM) Diagnostics (Redacted)")
            appendLine("Android SDK: ${Build.VERSION.SDK_INT} (${Build.MANUFACTURER} ${Build.MODEL})")
            appendLine("Ignoring Battery Optimizations: ${isIgnoringBatteryOptimizations()}")
            appendLine("Free Storage: $freeSpace")
            appendLine("Network Policy: ${prefs.networkPolicy.name}, Honor Data Saver: ${prefs.honorDataSaver}")
            appendLine("DNS Mode: ${prefs.dnsMode}, Block Cleartext HTTP: ${prefs.blockCleartextHttp}")
            appendLine("Proxy Mode: ${prefs.proxy.mode.name} (${prefs.proxy.type.name})")
            appendLine("Max Active: ${prefs.maxActiveDownloads}, Default Connections: ${prefs.defaultConnections}")
            appendLine("Torrent: DHT=${prefs.torrentEnableDht}, PeX=${prefs.torrentEnablePex}, uTP=${prefs.torrentEnableUtp}, Encryption=${prefs.torrentEncryptionMode}, VPNKillSwitch=${prefs.torrentRequireVpn}")
        }
    }

    fun resetAllSettings() = launch {
        settings.resetAllToDefaults()
        eventsInternal.emit(SettingsEvent.SettingsReset)
    }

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

    private fun generateToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
