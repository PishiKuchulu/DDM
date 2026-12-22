package com.vertex.dm.feature.browser

import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.designsystem.theme.VertexTheme
import com.vertex.dm.core.storage.MimeTypeMapper
import org.json.JSONArray
import java.io.ByteArrayInputStream

/**
 * Built-in browser with multi-tab browsing, bookmarks & history, incognito & desktop-site
 * modes, AdBlock + popup blocker, file chooser upload, media sniffer with HLS/DASH quality
 * picker, cookie/header forwarding, and batch Link Grabber.
 *
 * Does NOT bypass DRM, paywalls, or authentication.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    onCatchDownload: (String) -> Unit,
    onCatchBulkDownloads: (List<String>) -> Unit = { urls -> urls.firstOrNull()?.let(onCatchDownload) },
    initialUrl: String? = null,
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var urlInput by rememberSaveable { mutableStateOf(initialUrl ?: "") }
    var caughtUrl by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var pendingFileChooser by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val themeBackgroundArgb = VertexTheme.backgroundArgb()

    val fileChooserLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        pendingFileChooser?.onReceiveValue(uris.toTypedArray())
        pendingFileChooser = null
    }

    val currentHost = remember(urlInput) { AdBlockEngine.extractHost(urlInput) }
    val isBookmarked = remember(state.bookmarks, urlInput) {
        state.bookmarks.any { it.url == urlInput }
    }

    val handoffDownload: (String) -> Unit = { url ->
        val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        viewModel.persistWebViewCookies(url, cookies)
        onCatchDownload(url)
    }

    BackHandler(enabled = state.canGoBack) {
        webView?.goBack()
    }

    // Sync WebView when user switches tabs or toggles desktop mode.
    LaunchedEffect(state.activeTabId) {
        val target = state.activeTab.url
        urlInput = target
        if (target.isNotBlank() && webView?.url != target) {
            webView?.loadUrl(target)
        } else if (target.isBlank()) {
            webView?.loadUrl("about:blank")
        }
    }

    LaunchedEffect(state.desktopMode) {
        webView?.let { wv ->
            wv.settings.userAgentString = if (state.desktopMode) DESKTOP_USER_AGENT else null
            wv.settings.useWideViewPort = state.desktopMode
            wv.settings.loadWithOverviewMode = state.desktopMode
            if (!wv.url.isNullOrBlank() && wv.url != "about:blank") wv.reload()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.browser_title)) },
                actions = {
                    if (state.detectedMedia.isNotEmpty()) {
                        IconButton(onClick = { showMediaSheet = true }) {
                            BadgedBox(badge = { Badge { Text(state.detectedMedia.size.toString()) } }) {
                                Icon(Icons.Outlined.Download, contentDescription = stringResource(R.string.browser_media_detected))
                            }
                        }
                    }
                    IconButton(onClick = { webView?.goBack() }, enabled = state.canGoBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.browser_back))
                    }
                    IconButton(onClick = { webView?.goForward() }, enabled = state.canGoForward) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = stringResource(R.string.browser_forward))
                    }
                    IconButton(onClick = { webView?.reload() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.browser_refresh))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(CommonR.string.action_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (isBookmarked) R.string.browser_remove_bookmark else R.string.browser_add_bookmark)) },
                                leadingIcon = { Icon(if (isBookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.toggleBookmark(state.activeTab.title, urlInput)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.browser_bookmarks)) },
                                leadingIcon = { Icon(Icons.Outlined.Bookmark, null) },
                                onClick = { menuOpen = false; showBookmarksDialog = true },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.browser_history)) },
                                leadingIcon = { Icon(Icons.Outlined.History, null) },
                                onClick = { menuOpen = false; showHistoryDialog = true },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.browser_link_grabber)) },
                                leadingIcon = { Icon(Icons.Outlined.Link, null) },
                                onClick = {
                                    menuOpen = false
                                    webView?.evaluateJavascript(LINK_GRABBER_JS) { raw ->
                                        val links = parseGrabbedJsArray(raw)
                                        viewModel.setGrabbedLinks(links)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.browser_desktop_site) +
                                            if (state.desktopMode) " ✓" else "",
                                    )
                                },
                                leadingIcon = { Icon(Icons.Outlined.DesktopWindows, null) },
                                onClick = { menuOpen = false; viewModel.toggleDesktopMode() },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.browser_adblock) +
                                            if (state.adBlockEnabled) " ✓" else "",
                                    )
                                },
                                leadingIcon = { Icon(Icons.Outlined.Shield, null) },
                                onClick = { menuOpen = false; viewModel.toggleAdBlockGlobal() },
                            )
                            if (currentHost != null) {
                                val whitelisted = currentHost in state.whitelistedHosts
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                if (whitelisted) R.string.browser_enable_adblock_site
                                                else R.string.browser_pause_adblock_site,
                                                currentHost,
                                            ),
                                        )
                                    },
                                    onClick = { menuOpen = false; viewModel.toggleWhitelistForHost(currentHost) },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.browser_new_incognito_tab)) },
                                leadingIcon = { Icon(Icons.Outlined.VisibilityOff, null) },
                                onClick = { menuOpen = false; viewModel.addTab(incognito = true) },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Compact multi-tab strip (BROWSER-01)
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(state.tabs, key = { it.id }) { tab ->
                    FilterChip(
                        selected = tab.id == state.activeTabId,
                        onClick = { viewModel.selectTab(tab.id) },
                        leadingIcon = if (tab.isIncognito) {
                            { Icon(Icons.Outlined.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        label = { Text(tab.title.take(18), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = {
                            IconButton(onClick = { viewModel.closeTab(tab.id) }, modifier = Modifier.size(20.dp)) {
                                Icon(Icons.Outlined.Close, contentDescription = stringResource(CommonR.string.action_close), modifier = Modifier.size(14.dp))
                            }
                        },
                    )
                }
                item {
                    IconButton(onClick = { viewModel.addTab(incognito = false) }) {
                        Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.browser_new_tab))
                    }
                }
            }

            // URL / search bar
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                leadingIcon = { Icon(Icons.Outlined.Public, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.browser_url_hint)) },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(
                    onGo = {
                        val resolved = viewModel.resolveInputToUrl(urlInput)
                        urlInput = resolved
                        viewModel.onProgress(0)
                        viewModel.clearDetectedMedia()
                        webView?.loadUrl(resolved)
                    },
                ),
            )

            if (state.progress in 1..99) {
                LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
            }

            caughtUrl?.let { url ->
                CatchBanner(
                    url = url,
                    onDownload = {
                        handoffDownload(url)
                        caughtUrl = null
                    },
                    onDismiss = { caughtUrl = null },
                )
            }

            DisposableEffect(Unit) {
                onDispose { webView?.destroy() }
            }

            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.allowFileAccessFromFileURLs = false
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.safeBrowsingEnabled = true
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.setSupportMultipleWindows(true)
                        setBackgroundColor(themeBackgroundArgb)

                        setDownloadListener { url, _, _, _, _ ->
                            caughtUrl = url
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                viewModel.onProgress(newProgress)
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?,
                            ): Boolean {
                                pendingFileChooser?.onReceiveValue(null)
                                pendingFileChooser = filePathCallback
                                fileChooserLauncher.launch("*/*")
                                return true
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?,
                            ): Boolean {
                                // Block unsolicited popups when AdBlock is enabled (BROWSER-05).
                                return if (viewModel.uiState.value.adBlockEnabled && !isUserGesture) {
                                    false
                                } else {
                                    false
                                }
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest,
                            ): WebResourceResponse? {
                                val reqUrl = request.url.toString()
                                val ui = viewModel.uiState.value
                                val pageHost = AdBlockEngine.extractHost(ui.activeTab.url)
                                if (!request.isForMainFrame && AdBlockEngine.shouldBlock(
                                        requestUrl = reqUrl,
                                        enabled = ui.adBlockEnabled,
                                        whitelistedHosts = ui.whitelistedHosts,
                                        pageHost = pageHost,
                                    )
                                ) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        204,
                                        "No Content",
                                        emptyMap(),
                                        ByteArrayInputStream(ByteArray(0)),
                                    )
                                }
                                viewModel.onMediaSniffed(reqUrl)
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean {
                                val url = request.url.toString()
                                if (url.startsWith("magnet:", ignoreCase = true)) {
                                    caughtUrl = url
                                    return true
                                }
                                if (isDirectDownloadUrl(url)) {
                                    caughtUrl = url
                                    return true
                                }
                                return false
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                urlInput = url
                                viewModel.onNavigated(
                                    url = url,
                                    title = view.title,
                                    canGoBack = view.canGoBack(),
                                    canGoForward = view.canGoForward(),
                                )
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: android.webkit.WebResourceError,
                            ) {
                                if (request.isForMainFrame) {
                                    viewModel.onPageError(error.description?.toString())
                                }
                            }
                        }

                        val normalized = UrlValidator.normalize(urlInput)
                        loadUrl(normalized ?: "about:blank")
                        webView = this
                    }
                },
                update = { view -> view.setBackgroundColor(themeBackgroundArgb) },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }

    if (showMediaSheet) {
        AlertDialog(
            onDismissRequest = { showMediaSheet = false },
            title = { Text(stringResource(R.string.browser_media_detected)) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.detectedMedia, key = { it.url }) { media ->
                        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(media.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (media.isManifest) (media.manifestKind?.name ?: "STREAM") else media.url.take(48),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (media.isManifest) {
                                    TextButton(onClick = {
                                        showMediaSheet = false
                                        viewModel.openVariantPicker(media)
                                    }) { Text(stringResource(R.string.browser_pick_quality)) }
                                } else {
                                    TextButton(onClick = {
                                        showMediaSheet = false
                                        handoffDownload(media.url)
                                    }) { Text(stringResource(R.string.browser_download_short)) }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMediaSheet = false }) { Text(stringResource(CommonR.string.action_close)) }
            },
        )
    }

    state.variantPickerMedia?.let { media ->
        AlertDialog(
            onDismissRequest = viewModel::dismissVariantPicker,
            title = { Text(stringResource(R.string.browser_pick_quality)) },
            text = {
                when {
                    state.loadingVariants -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.browser_loading_variants))
                    }
                    state.variants.isEmpty() -> Text(stringResource(R.string.browser_no_variants_fallback))
                    else -> LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.variants, key = { it.url }) { v ->
                            TextButton(
                                onClick = {
                                    viewModel.dismissVariantPicker()
                                    handoffDownload(v.url)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(v.label, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.dismissVariantPicker()
                    handoffDownload(media.url)
                }) { Text(stringResource(R.string.browser_download_best)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissVariantPicker) { Text(stringResource(CommonR.string.action_cancel)) }
            },
        )
    }

    if (state.grabbedLinks.isNotEmpty()) {
        var selected by remember(state.grabbedLinks) { mutableStateOf(state.grabbedLinks.toSet()) }
        AlertDialog(
            onDismissRequest = viewModel::clearGrabbedLinks,
            title = { Text(stringResource(R.string.browser_link_grabber_title, state.grabbedLinks.size)) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(state.grabbedLinks, key = { it }) { link ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = link in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + link else selected - link
                                },
                            )
                            Text(link, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosen = selected.toList()
                        viewModel.clearGrabbedLinks()
                        if (chosen.isNotEmpty()) onCatchBulkDownloads(chosen)
                    },
                    enabled = selected.isNotEmpty(),
                ) { Text(stringResource(R.string.browser_download_selected, selected.size)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::clearGrabbedLinks) { Text(stringResource(CommonR.string.action_cancel)) }
            },
        )
    }

    if (showBookmarksDialog) {
        EntryListDialog(
            title = stringResource(R.string.browser_bookmarks),
            entries = state.bookmarks,
            onSelect = { entry ->
                showBookmarksDialog = false
                urlInput = entry.url
                webView?.loadUrl(entry.url)
            },
            onDismiss = { showBookmarksDialog = false },
        )
    }

    if (showHistoryDialog) {
        EntryListDialog(
            title = stringResource(R.string.browser_history),
            entries = state.history,
            onSelect = { entry ->
                showHistoryDialog = false
                urlInput = entry.url
                webView?.loadUrl(entry.url)
            },
            onClear = viewModel::clearHistory,
            onDismiss = { showHistoryDialog = false },
        )
    }
}

@Composable
private fun EntryListDialog(
    title: String,
    entries: List<BrowserEntry>,
    onSelect: (BrowserEntry) -> Unit,
    onClear: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (entries.isEmpty()) {
                Text(stringResource(R.string.browser_list_empty))
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    items(entries, key = { "${it.url}_${it.timestamp}" }) { entry ->
                        TextButton(onClick = { onSelect(entry) }, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    entry.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(CommonR.string.action_close)) } },
        dismissButton = onClear?.let { clear ->
            { TextButton(onClick = { clear(); onDismiss() }) { Text(stringResource(R.string.browser_clear_history)) } }
        },
    )
}

@Composable
private fun CatchBanner(url: String, onDownload: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = stringResource(R.string.browser_file_detected), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(
                text = url.substringBefore('?').substringAfterLast('/').ifBlank { url },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDownload) { Text(stringResource(R.string.browser_download)) }
                TextButton(onClick = onDismiss) { Text(stringResource(CommonR.string.action_dismiss)) }
            }
        }
    }
}

private val WEB_PAGE_EXTENSIONS = setOf(
    "html", "htm", "xhtml", "php", "asp", "aspx", "jsp", "cgi", "cfm",
    "xml", "json", "js", "css", "svg", "shtml",
)

/**
 * Strips query/fragment before checking extension and explicitly excludes normal
 * web pages (.html, .htm, .php, etc.) so browsing is never hijacked (DEF-008).
 */
internal fun isDirectDownloadUrl(url: String): Boolean {
    val cleanPath = url.substringBefore('?').substringBefore('#')
    val segment = cleanPath.substringAfterLast('/')
    if (segment.isBlank() || !segment.contains('.')) return false
    val ext = MimeTypeMapper.extensionOf(segment)?.lowercase() ?: return false
    if (ext in WEB_PAGE_EXTENSIONS) return false
    if (ext in setOf("torrent", "m3u8", "mpd")) return true
    return MimeTypeMapper.categoryForExtension(ext) != DownloadCategory.OTHER
}

private fun parseGrabbedJsArray(raw: String?): List<String> {
    if (raw.isNullOrBlank() || raw == "null") return emptyList()
    return runCatching {
        val unquoted = if (raw.startsWith("\"") && raw.endsWith("\"")) {
            org.json.JSONTokener(raw).nextValue().toString()
        } else raw
        val arr = JSONArray(unquoted)
        buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.startsWith("http", ignoreCase = true) || s.startsWith("magnet:", ignoreCase = true)) {
                    add(s)
                }
            }
        }
    }.getOrDefault(emptyList())
}

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private const val LINK_GRABBER_JS =
    "(function(){var u=[];document.querySelectorAll('a[href],video source[src],audio source[src]').forEach(function(e){var h=e.href||e.src;if(h&&u.indexOf(h)<0)u.push(h);});return JSON.stringify(u.slice(0,200));})();"
