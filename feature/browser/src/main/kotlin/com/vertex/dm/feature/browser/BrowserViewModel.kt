package com.vertex.dm.feature.browser

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.CookieStore
import com.vertex.dm.core.datastore.SettingsDataStore
import com.vertex.dm.core.downloader.media.MediaManifestDownloader
import com.vertex.dm.core.network.di.ProbeClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

data class BrowserTab(
    val id: Int,
    val title: String = "New Tab",
    val url: String = "",
    val isIncognito: Boolean = false,
)

data class BrowserEntry(
    val title: String,
    val url: String,
    val timestamp: Long = System.currentTimeMillis(),
)

data class DetectedMedia(
    val url: String,
    val fileName: String,
    val isManifest: Boolean,
    val manifestKind: MediaManifestDownloader.Kind? = null,
)

data class BrowserUiState(
    val tabs: List<BrowserTab> = listOf(BrowserTab(id = 1)),
    val activeTabId: Int = 1,
    val progress: Int = 100,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val lastError: String? = null,
    val desktopMode: Boolean = false,
    val adBlockEnabled: Boolean = true,
    val whitelistedHosts: Set<String> = emptySet(),
    val searchEnginePrefix: String = "https://duckduckgo.com/?q=",
    val bookmarks: List<BrowserEntry> = emptyList(),
    val history: List<BrowserEntry> = emptyList(),
    val detectedMedia: List<DetectedMedia> = emptyList(),
    val variantPickerMedia: DetectedMedia? = null,
    val loadingVariants: Boolean = false,
    val variants: List<MediaManifestDownloader.MediaVariant> = emptyList(),
    val grabbedLinks: List<String> = emptyList(),
) {
    val activeTab: BrowserTab get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
}

@HiltViewModel
class BrowserViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val dataStore: SettingsDataStore,
    private val cookieStore: CookieStore,
    private val manifestDownloader: MediaManifestDownloader,
    @ProbeClient private val okHttpClient: OkHttpClient,
) : ViewModel() {

    private val nextTabId = AtomicInteger(2)
    private val stateInternal = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = stateInternal.asStateFlow()

    init {
        viewModelScope.launch {
            settings.preferences.collect { prefs ->
                stateInternal.update {
                    it.copy(
                        adBlockEnabled = prefs.browserAdBlockEnabled,
                        searchEnginePrefix = prefs.browserSearchEngine.ifBlank { "https://duckduckgo.com/?q=" },
                    )
                }
            }
        }
        viewModelScope.launch {
            val bookmarks = parseEntries(dataStore.browserBookmarksJson().first())
            val history = parseEntries(dataStore.browserHistoryJson().first())
            stateInternal.update { it.copy(bookmarks = bookmarks, history = history) }
        }
    }

    fun resolveInputToUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "about:blank"
        if (!trimmed.contains(' ') && (trimmed.contains("://") || trimmed.contains('.'))) {
            val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            UrlValidator.normalize(candidate)?.let { return it }
        }
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        return stateInternal.value.searchEnginePrefix + encoded
    }

    fun addTab(incognito: Boolean = false, initialUrl: String = "") {
        val tab = BrowserTab(id = nextTabId.getAndIncrement(), url = initialUrl, isIncognito = incognito)
        stateInternal.update {
            it.copy(
                tabs = it.tabs + tab,
                activeTabId = tab.id,
                detectedMedia = emptyList(),
                lastError = null,
            )
        }
    }

    fun selectTab(tabId: Int) {
        stateInternal.update {
            if (it.tabs.none { t -> t.id == tabId }) it
            else it.copy(activeTabId = tabId, detectedMedia = emptyList(), lastError = null)
        }
    }

    fun closeTab(tabId: Int) {
        stateInternal.update { state ->
            val remaining = state.tabs.filterNot { it.id == tabId }
            if (remaining.isEmpty()) {
                val fresh = BrowserTab(id = nextTabId.getAndIncrement())
                state.copy(tabs = listOf(fresh), activeTabId = fresh.id, detectedMedia = emptyList())
            } else {
                val nextActive = if (state.activeTabId == tabId) remaining.last().id else state.activeTabId
                state.copy(tabs = remaining, activeTabId = nextActive, detectedMedia = emptyList())
            }
        }
    }

    fun onProgress(progress: Int) {
        stateInternal.update { it.copy(progress = progress) }
    }

    fun onNavigated(url: String, title: String?, canGoBack: Boolean, canGoForward: Boolean) {
        val active = stateInternal.value.activeTab
        stateInternal.update { state ->
            state.copy(
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                lastError = null,
                tabs = state.tabs.map { t ->
                    if (t.id == state.activeTabId) {
                        t.copy(url = url, title = title?.takeIf { it.isNotBlank() } ?: t.title)
                    } else t
                },
            )
        }
        if (!active.isIncognito && url.startsWith("http", ignoreCase = true)) {
            recordHistory(title?.ifBlank { url } ?: url, url)
        }
    }

    fun onPageError(message: String?) {
        stateInternal.update { it.copy(lastError = message) }
    }

    fun toggleDesktopMode() {
        stateInternal.update { it.copy(desktopMode = !it.desktopMode) }
    }

    fun toggleAdBlockGlobal() {
        val next = !stateInternal.value.adBlockEnabled
        viewModelScope.launch { settings.setBrowserAdBlockEnabled(next) }
    }

    fun toggleWhitelistForHost(host: String) {
        val lower = host.lowercase()
        stateInternal.update { state ->
            val updated = if (lower in state.whitelistedHosts) {
                state.whitelistedHosts - lower
            } else {
                state.whitelistedHosts + lower
            }
            state.copy(whitelistedHosts = updated)
        }
    }

    fun toggleBookmark(title: String, url: String) {
        if (!url.startsWith("http", ignoreCase = true)) return
        val existing = stateInternal.value.bookmarks
        val updated = if (existing.any { it.url == url }) {
            existing.filterNot { it.url == url }
        } else {
            (listOf(BrowserEntry(title.ifBlank { url }, url)) + existing).take(200)
        }
        stateInternal.update { it.copy(bookmarks = updated) }
        viewModelScope.launch { dataStore.setBrowserBookmarksJson(serializeEntries(updated)) }
    }

    fun clearHistory() {
        stateInternal.update { it.copy(history = emptyList()) }
        viewModelScope.launch { dataStore.setBrowserHistoryJson(null) }
    }

    private fun recordHistory(title: String, url: String) {
        val updated = (listOf(BrowserEntry(title, url)) +
            stateInternal.value.history.filterNot { it.url == url }).take(200)
        stateInternal.update { it.copy(history = updated) }
        viewModelScope.launch { dataStore.setBrowserHistoryJson(serializeEntries(updated)) }
    }

    /** Captures a detected media resource from `shouldInterceptRequest` (BROWSER-02). */
    fun onMediaSniffed(url: String) {
        val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
        val manifestKind = when {
            cleanPath.endsWith(".m3u8") -> MediaManifestDownloader.Kind.HLS
            cleanPath.endsWith(".mpd") -> MediaManifestDownloader.Kind.DASH
            else -> null
        }
        val isDirectMedia = manifestKind != null || MEDIA_EXTENSIONS.any { cleanPath.endsWith(it) }
        if (!isDirectMedia) return

        val fileName = cleanPath.substringAfterLast('/').ifBlank { "media" }
        val entry = DetectedMedia(
            url = url,
            fileName = fileName,
            isManifest = manifestKind != null,
            manifestKind = manifestKind,
        )
        stateInternal.update { state ->
            if (state.detectedMedia.any { it.url == url }) state
            else state.copy(detectedMedia = (listOf(entry) + state.detectedMedia).take(40))
        }
    }

    fun clearDetectedMedia() {
        stateInternal.update { it.copy(detectedMedia = emptyList()) }
    }

    /** Lists selectable HLS/DASH variants for the Media Quality Picker (BROWSER-03, STREAM-01). */
    fun openVariantPicker(media: DetectedMedia) {
        val kind = media.manifestKind ?: return
        stateInternal.update {
            it.copy(variantPickerMedia = media, loadingVariants = true, variants = emptyList())
        }
        viewModelScope.launch {
            val variants = runCatching {
                manifestDownloader.listVariants(okHttpClient, media.url, kind)
            }.getOrDefault(emptyList())
            stateInternal.update { it.copy(loadingVariants = false, variants = variants) }
        }
    }

    fun dismissVariantPicker() {
        stateInternal.update { it.copy(variantPickerMedia = null, loadingVariants = false, variants = emptyList()) }
    }

    fun setGrabbedLinks(urls: List<String>) {
        val valid = urls.mapNotNull { UrlValidator.normalize(it) }.distinct()
        stateInternal.update { it.copy(grabbedLinks = valid) }
    }

    fun clearGrabbedLinks() {
        stateInternal.update { it.copy(grabbedLinks = emptyList()) }
    }

    /** Syncs WebView cookies for the download host into Vertex's encrypted CookieStore (BROWSER-04). */
    fun persistWebViewCookies(url: String, cookieHeader: String?) {
        if (cookieHeader.isNullOrBlank()) return
        val host = runCatching { Uri.parse(url).host }.getOrNull() ?: return
        viewModelScope.launch {
            cookieStore.importCookieHeader(host, cookieHeader)
        }
    }

    private fun parseEntries(json: String?): List<BrowserEntry> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url")
                    if (url.isNotBlank()) {
                        add(BrowserEntry(obj.optString("title", url), url, obj.optLong("ts", 0L)))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeEntries(entries: List<BrowserEntry>): String {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(JSONObject().apply {
                put("title", e.title)
                put("url", e.url)
                put("ts", e.timestamp)
            })
        }
        return arr.toString()
    }

    companion object {
        private val MEDIA_EXTENSIONS = listOf(
            ".mp4", ".webm", ".mkv", ".mov", ".m4v",
            ".mp3", ".m4a", ".aac", ".ogg", ".opus", ".flac", ".wav",
        )
    }
}
