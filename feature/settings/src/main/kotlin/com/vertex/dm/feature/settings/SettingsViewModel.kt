package com.vertex.dm.feature.settings

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.AtelierAccent
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
import com.vertex.dm.core.common.cache.CacheLocationMode
import com.vertex.dm.core.common.cache.CacheLocationResolver
import com.vertex.dm.core.common.cache.CacheLocationSetting
import com.vertex.dm.core.common.cache.CacheMaintenance
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.datastore.CacheLocationProvider
import com.vertex.dm.core.datastore.ThemeModePref
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.storage.PartStore
import com.vertex.dm.core.storage.SafHelper
import com.vertex.dm.core.data.scheduler.DownloadScheduleWorker
import com.vertex.dm.core.datastore.CookieStore
import com.vertex.dm.core.datastore.PinCredentialStore
import com.vertex.dm.core.datastore.AppLockMode
import com.vertex.dm.core.common.update.AppUpdateController
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface SettingsEvent {
    data object HistoryCleared : SettingsEvent
    data class CookiesImported(val count: Int) : SettingsEvent
    data class CacheNotice(val message: String) : SettingsEvent
    data class Error(val messageRes: Int) : SettingsEvent
}

/** Display model for the cache-location block in Battery & Storage. */
data class CacheVolumeInfo(val path: String, val freeBytes: Long)

data class CacheInfo(
    val mode: CacheLocationMode = CacheLocationMode.INTERNAL,
    val customPath: String? = null,
    val customUsable: Boolean = true,
    val rootPath: String = "",
    val rootFreeBytes: Long = 0L,
    val volumes: List<CacheVolumeInfo> = emptyList(),
    /** SAF tree Uri of the user-picked folder for direct-download parts, if any. */
    val customFolderUri: String? = null,
    /** Display name derived from [customFolderUri], e.g. `Downloads/MyCache`. */
    val customFolderDisplayName: String? = null,
)

/** Human-readable name for a picked SAF tree Uri, e.g. `Downloads/MyCache`. */
internal fun cacheFolderDisplayName(uriString: String?): String? {
    val raw = uriString?.let {
        runCatching { Uri.parse(it).lastPathSegment }.getOrNull()
    } ?: return null
    val decoded = Uri.decode(raw) ?: raw
    return decoded.substringAfter(':').ifBlank { decoded }.ifBlank { null }
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val downloadsRepository: com.vertex.dm.core.data.repository.DownloadRepository,
    private val fileRepository: com.vertex.dm.core.data.repository.FileRepository,
    private val safHelper: SafHelper,
    private val cookieStore: CookieStore,
    private val pinCredentialStore: PinCredentialStore,
    private val cacheLocation: CacheLocationProvider,
    private val partStore: PartStore,
    @ApplicationContext private val appContext: Context,
    val updateController: AppUpdateController,
) : ViewModel() {

    val uiState: StateFlow<UserPreferences> = settings.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    /** Cache-location display info, derived from preferences (never from the provider cache). */
    val cacheInfo: StateFlow<CacheInfo> = settings.preferences.map { prefs ->
        val setting = CacheLocationSetting(
            prefs.cacheLocationMode,
            prefs.cacheLocationCustomPath,
            prefs.cacheLocationCustomFolderUri,
        )
        val root = CacheLocationResolver.cacheRoot(appContext, setting)
        CacheInfo(
            mode = prefs.cacheLocationMode,
            customPath = prefs.cacheLocationCustomPath,
            customUsable = prefs.cacheLocationMode != CacheLocationMode.CUSTOM ||
                CacheLocationResolver.isCustomPathUsable(appContext, prefs.cacheLocationCustomPath),
            rootPath = root.absolutePath,
            rootFreeBytes = runCatching { root.usableSpace }.getOrDefault(0L),
            volumes = CacheLocationResolver.availableCustomRoots(appContext).map {
                CacheVolumeInfo(it.absolutePath, runCatching { it.usableSpace }.getOrDefault(0L))
            },
            customFolderUri = prefs.cacheLocationCustomFolderUri,
            customFolderDisplayName = cacheFolderDisplayName(prefs.cacheLocationCustomFolderUri),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CacheInfo())

    private val cacheSizeInternal = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = cacheSizeInternal.asStateFlow()

    /** True when a SAF folder is configured but currently unreachable: new parts fall back to internal storage. */
    private val cacheFolderFallbackInternal = MutableStateFlow(false)
    val cacheFolderFallbackActive: StateFlow<Boolean> = cacheFolderFallbackInternal.asStateFlow()

    /** Recomputes the managed-cache size on a background thread. */
    fun refreshCacheSize() = launch {
        val size = withContext(Dispatchers.IO) {
            // PartStore.totalSizeBytes already covers every File parts root
            // plus the SAF folder; only torrent roots are added here.
            partStore.totalSizeBytes() +
                CacheMaintenance.totalSizeBytes(cacheLocation.allTorrentRoots())
        }
        cacheSizeInternal.value = size
    }

    /** Re-reads whether the picked SAF folder is currently reachable. */
    fun refreshCacheFolderState() = launch {
        cacheFolderFallbackInternal.value = withContext(Dispatchers.IO) {
            partStore.isSafFallbackActive()
        }
    }

    /** Shared with the launch update dialog; Settings only observes it. */
    val updateState: StateFlow<AppUpdateController.State> = updateController.state

    private val eventsInternal = MutableSharedFlow<SettingsEvent>()
    val events: SharedFlow<SettingsEvent> = eventsInternal.asSharedFlow()

    // General
    fun setTheme(mode: ThemeModePref) = launch { settings.setThemeMode(mode) }
    fun setAccent(accent: AtelierAccent) = launch { settings.setAccent(accent) }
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
    fun setSeedEnabled(enabled: Boolean) = launch { settings.setSeedEnabled(enabled) }
    fun setSeedRatioLimit(ratio: Float) = launch { settings.setSeedRatioLimit(ratio) }
    fun setSeedTimeLimitMinutes(minutes: Long) = launch { settings.setSeedTimeLimitMinutes(minutes) }
    fun setTorrentDhtEnabled(enabled: Boolean) = launch { settings.setTorrentDhtEnabled(enabled) }
    fun setTorrentUploadLimitBps(bps: Long) = launch { settings.setTorrentUploadLimitBps(bps) }

    fun importCookies(uri: Uri) = launch {
        val text = withContext(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openInputStream(uri)?.bufferedReader()
                    ?.use { it.readText() }
            }.getOrNull()
        }
        if (text == null) {
            eventsInternal.emit(
                SettingsEvent.Error(com.vertex.dm.core.common.R.string.error_unknown),
            )
            return@launch
        }
        val count = cookieStore.importNetscape(text)
        eventsInternal.emit(SettingsEvent.CookiesImported(count))
    }

    fun importCookieHeader(domain: String, header: String) = launch {
        val count = cookieStore.importCookieHeader(domain, header)
        eventsInternal.emit(SettingsEvent.CookiesImported(count))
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

    // Cache location: the new choice applies to new downloads and torrents.
    // Running downloads keep their old temp dir (their part paths are
    // persisted); idle cache is moved best-effort, never blocking the switch.
    fun setCacheLocation(mode: CacheLocationMode) =
        setCacheLocation(mode, uiState.value.cacheLocationCustomPath)

    fun selectCustomCacheRoot(path: String) = setCacheLocation(CacheLocationMode.CUSTOM, path)

    private fun setCacheLocation(mode: CacheLocationMode, customPath: String?) = launch {
        val oldSetting = CacheLocationSetting(
            uiState.value.cacheLocationMode,
            uiState.value.cacheLocationCustomPath,
        )
        settings.setCacheLocationMode(mode)
        settings.setCacheLocationCustomPath(
            if (mode == CacheLocationMode.CUSTOM) customPath else null,
        )
        cacheLocation.refresh()
        val folderUri = settings.current().cacheLocationCustomFolderUri
        val outcome = withContext(Dispatchers.IO) {
            val (isActiveDownload, isActiveTorrent, isDirect) = activePredicates()
            // When a SAF folder is the current direct store, DIRECT entries
            // are the part store's job: skip them in the File migration so
            // each idle entry is counted as moved exactly once.
            val folderIsDirectStore = folderUri != null &&
                !partStore.isSafFallbackActive()
            val isActiveForFile: (Long) -> Boolean = { id ->
                isActiveDownload(id) || (folderIsDirectStore && isDirect(id))
            }
            val fileOutcome = CacheMaintenance.migrateIdle(
                fromParts = CacheLocationResolver.partsRoot(appContext, oldSetting),
                toParts = cacheLocation.partsRoot(),
                fromTorrents = CacheLocationResolver.torrentRoot(appContext, oldSetting),
                toTorrents = cacheLocation.torrentRoot(),
                isActiveDownload = isActiveForFile,
                isActiveTorrent = isActiveTorrent,
            )
            val safOutcome = partStore.migrateIdleDirectEntries(
                isActiveDownload,
                isDirect,
                useSaf = folderIsDirectStore,
            )
            CacheMaintenance.MoveOutcome(
                fileOutcome.moved + safOutcome.moved,
                maxOf(fileOutcome.skippedActive, safOutcome.skippedActive),
                fileOutcome.failed + safOutcome.failed,
            )
        }
        refreshCacheSize()
        val message = appContext.getString(
            R.string.settings_cache_switched,
            outcome.moved,
            outcome.skippedActive,
        ) + if (outcome.failed.isNotEmpty()) {
            appContext.getString(R.string.settings_cache_move_failed, outcome.failed.size)
        } else {
            ""
        }
        eventsInternal.emit(SettingsEvent.CacheNotice(message))
    }

    /**
     * Picks an arbitrary folder for DIRECT downloads' chunk parts. The
     * folder is saved only when it actually opens; a dead pick is rejected
     * with an error instead of silently falling back.
     */
    fun selectCustomCacheFolder(uri: Uri) = launch {
        safHelper.persistTreePermission(uri)
        settings.setCacheLocationCustomFolderUri(uri.toString())
        cacheLocation.refresh()
        val outcome = withContext(Dispatchers.IO) {
            if (partStore.isSafFallbackActive()) {
                null
            } else {
                val (isActiveDownload, _, isDirect) = activePredicates()
                partStore.migrateIdleDirectEntries(isActiveDownload, isDirect, useSaf = true)
            }
        }
        if (outcome == null) {
            settings.setCacheLocationCustomFolderUri(null)
            cacheLocation.refresh()
            refreshCacheFolderState()
            eventsInternal.emit(SettingsEvent.Error(R.string.settings_cache_folder_failed))
            return@launch
        }
        refreshCacheSize()
        refreshCacheFolderState()
        eventsInternal.emit(
            SettingsEvent.CacheNotice(
                appContext.getString(
                    R.string.settings_cache_switched,
                    outcome.moved,
                    outcome.skippedActive,
                ) + if (outcome.failed.isNotEmpty()) {
                    appContext.getString(R.string.settings_cache_move_failed, outcome.failed.size)
                } else {
                    ""
                },
            ),
        )
    }

    /**
     * Removes the picked folder: idle DIRECT parts move back to the volume
     * store. The move runs *before* the folder Uri is cleared, while the
     * SAF dir can still be opened; clearing first would strand the parts.
     */
    fun clearCustomCacheFolder() = launch {
        val outcome = withContext(Dispatchers.IO) {
            val (isActiveDownload, _, isDirect) = activePredicates()
            partStore.migrateIdleDirectEntries(isActiveDownload, isDirect, useSaf = false)
        }
        settings.setCacheLocationCustomFolderUri(null)
        cacheLocation.refresh()
        refreshCacheSize()
        refreshCacheFolderState()
        eventsInternal.emit(
            SettingsEvent.CacheNotice(
                appContext.getString(
                    R.string.settings_cache_switched,
                    outcome.moved,
                    outcome.skippedActive,
                ) + if (outcome.failed.isNotEmpty()) {
                    appContext.getString(R.string.settings_cache_move_failed, outcome.failed.size)
                } else {
                    ""
                },
            ),
        )
    }

    /** Deletes only idle cache: never a running, paused or seeding download's files. */
    fun clearCache() = launch {
        val outcome = withContext(Dispatchers.IO) {
            val (isActiveDownload, isActiveTorrent, _) = activePredicates()
            val safOutcome = partStore.clearIdleDirectEntries(isActiveDownload)
            val torrentOutcome = CacheMaintenance.clearIdle(
                partsRoots = emptyList(),
                torrentRoots = cacheLocation.allTorrentRoots(),
                isActiveDownload = isActiveDownload,
                isActiveTorrent = isActiveTorrent,
            )
            CacheMaintenance.ClearOutcome(
                safOutcome.deletedDirs + torrentOutcome.deletedDirs,
                safOutcome.freedBytes + torrentOutcome.freedBytes,
                maxOf(safOutcome.skippedActive, torrentOutcome.skippedActive),
            )
        }
        refreshCacheSize()
        eventsInternal.emit(
            SettingsEvent.CacheNotice(
                appContext.getString(
                    R.string.settings_cache_cleared,
                    Formatter.formatShortFileSize(appContext, outcome.freedBytes),
                ),
            ),
        )
    }

    /**
     * Idle means the download row is gone or terminal. A completed torrent
     * still counts as active while its seed snapshot exists.
     */
    private suspend fun activePredicates(): Triple<
        (Long) -> Boolean,
        (Long) -> Boolean,
        (Long) -> Boolean,
        > {
        val downloads = downloadsRepository.observeDownloads().first()
        val byId = downloads.associateBy { it.id }
        val seedingIds = byId.values
            .filter { it.kind == DownloadKind.TORRENT && it.status.isTerminal }
            .filter { downloadsRepository.observeSeedSnapshot(it.id).first() != null }
            .map { it.id }
            .toSet()
        val isActiveDownload: (Long) -> Boolean = { id ->
            val download = byId[id]
            download != null && !download.status.isTerminal
        }
        val isActiveTorrent: (Long) -> Boolean = { id ->
            val download = byId[id]
            download != null && download.kind == DownloadKind.TORRENT &&
                (!download.status.isTerminal || id in seedingIds)
        }
        val isDirect: (Long) -> Boolean = { id ->
            byId[id]?.kind == DownloadKind.DIRECT
        }
        return Triple(isActiveDownload, isActiveTorrent, isDirect)
    }

    // Privacy
    fun setClipboardSuggestion(enabled: Boolean) =
        launch { settings.setClipboardSuggestion(enabled) }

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
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                eventsInternal.emit(
                    SettingsEvent.Error(com.vertex.dm.core.common.R.string.error_unknown),
                )
            }
        }
    }
}
