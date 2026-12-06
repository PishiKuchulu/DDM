package com.vertex.dm.feature.browser

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import android.webkit.SslErrorHandler
import android.net.http.SslError
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.designsystem.theme.VertexTheme
import com.vertex.dm.core.storage.MimeTypeMapper

/**
 * Simple built-in browser acting as a link catcher: it detects direct file
 * URLs (by extension) and the WebView download listener, then offers the
 * Vertex add-download flow. It does NOT bypass paywalls, DRM or
 * authentication — protected content is out of scope by policy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    onCatchDownload: (String) -> Unit,
    initialUrl: String? = null,
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var urlInput by rememberSaveable { mutableStateOf(initialUrl ?: "") }
    var caughtUrl by remember { mutableStateOf<String?>(null) }
    var caughtName by remember { mutableStateOf<String?>(null) }
    var caughtInfo by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    val themeBackgroundArgb = VertexTheme.backgroundArgb()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.browser_title)) },
                actions = {
                    IconButton(
                        onClick = { webView?.goBack() },
                        enabled = state.canGoBack,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.browser_back),
                        )
                    }
                    IconButton(
                        onClick = { webView?.goForward() },
                        enabled = state.canGoForward,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = stringResource(R.string.browser_forward),
                        )
                    }
                    IconButton(onClick = { webView?.reload() }) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.browser_refresh),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            // URL bar
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 12.dp),
                leadingIcon = { Icon(Icons.Outlined.Public, contentDescription = null) },
                trailingIcon = if (urlInput.isNotEmpty()) {
                    {
                        IconButton(onClick = { urlInput = "" }) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.browser_clear),
                            )
                        }
                    }
                } else null,
                placeholder = { Text(stringResource(R.string.browser_address_hint)) },
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(
                    onGo = {
                        val normalized = UrlValidator.normalize(urlInput)
                        if (normalized != null) {
                            urlInput = normalized
                            viewModel.onProgress(0)
                            webView?.loadUrl(normalized)
                        }
                    },
                ),
            )

            if (state.progress in 1..99) {
                LinearProgressIndicator(
                    progress = { state.progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.lastError?.let { error ->
                ErrorBanner(
                    message = error,
                    onRetry = {
                        viewModel.clearError()
                        webView?.reload()
                    },
                    onDismiss = viewModel::clearError,
                )
            }

            caughtUrl?.let { url ->
                CatchBanner(
                    url = url,
                    displayName = caughtName,
                    info = caughtInfo,
                    onDownload = {
                        onCatchDownload(url)
                        caughtUrl = null
                        caughtName = null
                        caughtInfo = null
                    },
                    onDismiss = {
                        caughtUrl = null
                        caughtName = null
                        caughtInfo = null
                    },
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
                        settings.supportZoom()

                        // Bridge the app theme into the WebView so dark/OLED
                        // modes don't flash a white page background.
                        setBackgroundColor(themeBackgroundArgb)

                        setDownloadListener { url, _, contentDisposition, mimetype, contentLength ->
                            caughtUrl = url
                            caughtName = filenameFromContentDisposition(contentDisposition)
                                ?: url.substringAfterLast('/').ifBlank { null }
                            caughtInfo = listOfNotNull(
                                mimetype,
                                if (contentLength > 0) {
                                    TimeUtils.formatBytes(contentLength)
                                } else {
                                    null
                                },
                            ).joinToString(" · ").ifBlank { null }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                viewModel.onProgress(newProgress)
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean {
                                val url = request.url.toString()
                                val segment = url.substringAfterLast('/')
                                val ext = MimeTypeMapper.extensionOf(segment)
                                if (ext != null &&
                                    MimeTypeMapper.categoryForExtension(ext) !=
                                    DownloadCategory.OTHER
                                ) {
                                    caughtUrl = url
                                    caughtName = segment.ifBlank { null }
                                    caughtInfo = null
                                    return true
                                }
                                return false
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                urlInput = url
                                viewModel.onNavigated(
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

                            override fun onReceivedHttpError(
                                view: WebView,
                                request: WebResourceRequest,
                                errorResponse: WebResourceResponse,
                            ) {
                                if (request.isForMainFrame) {
                                    viewModel.onPageError(
                                        view.context.getString(
                                            R.string.browser_http_error,
                                            errorResponse.statusCode,
                                        ),
                                    )
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView,
                                handler: SslErrorHandler,
                                error: SslError,
                            ) {
                                // Never proceed past an SSL error; report it
                                // and cancel the load.
                                handler.cancel()
                                viewModel.onPageError(
                                    view.context.getString(R.string.browser_ssl_error),
                                )
                            }
                        }

                        val initialNormalized = UrlValidator.normalize(urlInput)
                        if (initialNormalized != null) {
                            loadUrl(initialNormalized)
                        } else {
                            loadUrl("about:blank")
                        }
                        webView = this
                    }
                },
                update = { view ->
                    // Re-apply when the user switches Light/Dark/OLED at runtime.
                    view.setBackgroundColor(themeBackgroundArgb)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = stringResource(R.string.browser_page_error),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onRetry) {
                    Text(stringResource(CommonR.string.action_retry))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(CommonR.string.action_dismiss))
                }
            }
        }
    }
}

/** Server filename from a Content-Disposition header, if one is present. */
private fun filenameFromContentDisposition(contentDisposition: String?): String? {
    if (contentDisposition.isNullOrBlank()) return null
    val encoded = Regex("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)")
        .find(contentDisposition)?.groupValues?.getOrNull(1)?.trim()
    if (!encoded.isNullOrBlank()) {
        return runCatching {
            java.net.URLDecoder.decode(encoded, Charsets.UTF_8.name())
        }.getOrNull()?.trim()?.trim('"')?.ifBlank { null } ?: encoded.trim('"')
    }
    return Regex("filename\\s*=\\s*\"?([^\";]+)\"?")
        .find(contentDisposition)?.groupValues?.getOrNull(1)?.trim()?.ifBlank { null }
}

@Composable
private fun CatchBanner(
    url: String,
    displayName: String?,
    info: String?,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = stringResource(R.string.browser_file_detected),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = displayName ?: url.substringAfterLast('/').ifBlank { url },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!info.isNullOrBlank()) {
                Text(
                    text = info,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDownload) {
                    Text(stringResource(R.string.browser_download))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(CommonR.string.action_dismiss))
                }
            }
        }
    }
}
