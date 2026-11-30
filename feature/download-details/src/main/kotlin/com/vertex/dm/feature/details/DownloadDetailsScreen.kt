package com.vertex.dm.feature.details

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.designsystem.components.VertexCard
import com.vertex.dm.core.designsystem.components.EmptyState
import com.vertex.dm.core.designsystem.components.ProgressRing
import com.vertex.dm.core.designsystem.components.Sparkline
import com.vertex.dm.core.designsystem.components.statusColorFor
import com.vertex.dm.feature.details.components.ChunkVisualization
import com.vertex.dm.feature.details.components.ChecksumSection
import com.vertex.dm.core.common.R as CommonR

/**
 * Full details: progress ring, chunk map, speed graph, metadata grid, error
 * log, checksum verification and every action the spec requires.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadDetailsScreen(
    onBack: () -> Unit,
    viewModel: DownloadDetailsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showDeleteDialog by remember { mutableStateOf(false) }

    val copiedMsg = stringResource(R.string.details_copied)
    val checksumOk = stringResource(R.string.details_checksum_ok)
    val checksumFail = stringResource(R.string.details_checksum_fail)
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is DetailsEvent.CopyToClipboard -> {
                    val clipboard = context.getSystemService(
                        android.content.ClipboardManager::class.java,
                    )
                    clipboard?.setPrimaryClip(
                        android.content.ClipData.newPlainText("Vertex", event.text),
                    )
                    snackbar.showSnackbar(copiedMsg)
                }

                DetailsEvent.Deleted -> onBack()
                is DetailsEvent.ChecksumVerified -> {
                    snackbar.showSnackbar(if (event.match) checksumOk else checksumFail)
                }

                is DetailsEvent.OpenFailed -> Unit
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        (state as? DetailsUiState.Ready)?.download?.displayName
                            ?: stringResource(R.string.details_title),
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.details_back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(CommonR.string.action_delete),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when (val s = state) {
            DetailsUiState.Loading -> Unit
            DetailsUiState.NotFound -> EmptyState(
                title = stringResource(R.string.details_not_found),
                message = stringResource(R.string.details_not_found_msg),
            )

            is DetailsUiState.Ready -> DetailsContent(
                download = s.download,
                onPause = viewModel::pause,
                onResume = viewModel::resume,
                onRestart = viewModel::restart,
                onRetry = viewModel::retry,
                onCopyLink = viewModel::copyLink,
                onCopyPath = viewModel::copyPath,
                onVerify = viewModel::verifyChecksum,
                modifier = Modifier.padding(padding),
            )
        }
    }

    if (showDeleteDialog && state is DetailsUiState.Ready) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.details_delete_title)) },
            text = { Text(stringResource(R.string.details_delete_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteDialog = false
                    viewModel.delete(deleteFile = true)
                }) { Text(stringResource(R.string.details_delete_file)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showDeleteDialog = false
                        viewModel.delete(deleteFile = false)
                    }) { Text(stringResource(R.string.details_delete_entry_only)) }
                    TextButton(onClick = { showDeleteDialog = false }) {
                        Text(stringResource(CommonR.string.action_cancel))
                    }
                }
            },
        )
    }
}

@Composable
private fun DetailsContent(
    download: com.vertex.dm.core.data.model.Download,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onRetry: () -> Unit,
    onCopyLink: (String) -> Unit,
    onCopyPath: (String) -> Unit,
    onVerify: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = statusColorFor(download.status)
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp,
        ),
    ) {
        // Header ring + status
        item {
            VertexCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressRing(
                        progress = download.fraction,
                        indeterminate = download.totalBytes <= 0 && download.isActive,
                        ringColor = statusColor,
                        label = "${(download.fraction * 100).toInt()}%",
                        size = 92.dp,
                    )
                    Spacer(Modifier.width(18.dp))
                    Column {
                        Text(
                            text = statusText(download.status),
                            style = MaterialTheme.typography.titleMedium,
                            color = statusColor,
                        )
                        Spacer(Modifier.height(4.dp))
                        InfoRow(
                            label = stringResource(R.string.details_size),
                            value = if (download.totalBytes > 0) {
                                TimeUtils.formatBytes(download.totalBytes)
                            } else {
                                stringResource(R.string.details_unknown)
                            },
                        )
                        InfoRow(
                            label = stringResource(R.string.details_downloaded),
                            value = TimeUtils.formatBytes(download.downloadedBytes),
                        )
                        if (download.isActive && download.speedBps > 0) {
                            InfoRow(
                                label = stringResource(R.string.details_speed),
                                value = TimeUtils.formatSpeed(download.speedBps),
                            )
                            InfoRow(
                                label = stringResource(R.string.details_eta),
                                value = TimeUtils.formatEta(download.etaSeconds),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        download.isActive -> OutlinedButton(onClick = onPause) {
                            Icon(Icons.Outlined.Pause, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(CommonR.string.action_pause))
                        }

                        download.status == DownloadStatus.PAUSED ||
                            download.status == DownloadStatus.QUEUED ||
                            download.status.isWaiting -> {
                            Button(onClick = onResume) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(CommonR.string.action_resume))
                            }
                        }

                        download.isFailed -> Button(onClick = onRetry) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(CommonR.string.action_retry))
                        }
                    }
                    OutlinedButton(onClick = onRestart) {
                        Text(stringResource(CommonR.string.action_restart))
                    }
                }
            }
        }

        // Chunk map
        if (download.chunks.isNotEmpty()) {
            item {
                VertexCard {
                    Text(
                        stringResource(R.string.details_chunks, download.chunks.size),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    ChunkVisualization(chunks = download.chunks)
                }
            }
        }

        // Speed graph
        if (download.speedSamples.size > 1) {
            item {
                VertexCard {
                    Text(
                        stringResource(R.string.details_speed_graph),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    Sparkline(
                        samples = download.speedSamples,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(80.dp),
                    )
                }
            }
        }

        // Metadata
        item {
            VertexCard {
                Text(
                    stringResource(R.string.details_info),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(8.dp))
                CollapsibleInfoRow(
                    label = stringResource(R.string.details_url),
                    value = download.url,
                )
                download.finalFileUri?.let {
                    CollapsibleInfoRow(
                        label = stringResource(R.string.details_path),
                        value = it,
                    )
                }
                InfoRow(
                    label = stringResource(R.string.details_category),
                    value = categoryText(download),
                )
                InfoRow(
                    label = stringResource(R.string.details_connections),
                    value = download.connectionCount.toString(),
                )
                InfoRow(
                    label = stringResource(R.string.details_retries),
                    value = "${download.retryCount} / ${download.maxRetries}",
                )
                download.startedAt?.let {
                    InfoRow(
                        label = stringResource(R.string.details_started),
                        value = TimeUtils.formatRelativeTime(it),
                    )
                }
                download.completedAt?.let {
                    InfoRow(
                        label = stringResource(R.string.details_completed_at),
                        value = TimeUtils.formatRelativeTime(it),
                    )
                }
                InfoRow(
                    label = stringResource(R.string.details_resume_support),
                    value = stringResource(
                        if (download.supportsResume) {
                            R.string.details_yes
                        } else {
                            R.string.details_no
                        },
                    ),
                )
            }
        }

        // Error log
        if (!download.errorLog.isNullOrBlank() || download.lastError != null) {
            item {
                VertexCard {
                    Text(
                        stringResource(R.string.details_error_log),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = download.errorLog ?: download.lastError ?: "",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Checksum
        if (download.isCompleted) {
            item {
                ChecksumSection(
                    actualChecksum = download.actualChecksum,
                    expectedChecksum = download.expectedChecksum,
                    algorithm = download.checksumAlgorithm ?: "SHA-256",
                    onVerify = onVerify,
                )
            }
        }

        // Secondary actions
        item {
            VertexCard {
                Text(
                    stringResource(R.string.details_actions),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onCopyLink(download.url) }) {
                        Text(stringResource(CommonR.string.action_copy_link))
                    }
                    download.finalFileUri?.let { uri ->
                        TextButton(onClick = { onCopyPath(uri) }) {
                            Text(stringResource(CommonR.string.action_copy_path))
                        }
                        TextButton(onClick = {
                            val shareableUri = shareableUri(context, uri)
                            if (shareableUri != null) {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(
                                                shareableUri,
                                                download.mimeType ?: "*/*",
                                            )
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        },
                                    )
                                }
                            }
                        }) { Text(stringResource(CommonR.string.action_open)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(0.6f),
        )
    }
}

@Composable
private fun CollapsibleInfoRow(label: String, value: String) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.4f),
            )
            Text(
                text = if (expanded) value else value.take(40) + "…",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                ),
                modifier = Modifier.weight(0.6f),
                maxLines = if (expanded) 6 else 1,
            )
        }
        TextButton(onClick = { expanded = !expanded }) {
            Text(
                stringResource(
                    if (expanded) R.string.details_show_less else R.string.details_show_more,
                ),
            )
        }
    }
}

@Composable
private fun statusText(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> stringResource(CommonR.string.status_queued)
    DownloadStatus.PREPARING -> stringResource(CommonR.string.status_preparing)
    DownloadStatus.DOWNLOADING -> stringResource(CommonR.string.status_downloading)
    DownloadStatus.PAUSED -> stringResource(CommonR.string.status_paused)
    DownloadStatus.WAITING_FOR_NETWORK ->
        stringResource(CommonR.string.status_waiting_network)
    DownloadStatus.WAITING_FOR_WIFI ->
        stringResource(CommonR.string.status_waiting_wifi)
    DownloadStatus.WAITING_FOR_STORAGE ->
        stringResource(CommonR.string.status_waiting_storage)
    DownloadStatus.WAITING_FOR_SCHEDULE -> stringResource(CommonR.string.status_waiting_schedule)
    DownloadStatus.WAITING_FOR_BATTERY ->
        stringResource(CommonR.string.status_waiting_battery)
    DownloadStatus.COMPLETED -> stringResource(CommonR.string.status_completed)
    DownloadStatus.FAILED -> stringResource(CommonR.string.status_failed)
    DownloadStatus.CANCELED -> stringResource(CommonR.string.status_canceled)
    DownloadStatus.CORRUPTED -> stringResource(CommonR.string.status_corrupted)
    DownloadStatus.EXPIRED -> stringResource(CommonR.string.status_expired)
}

@Composable
private fun categoryText(download: com.vertex.dm.core.data.model.Download): String =
    stringResource(
        when (download.category) {
            com.vertex.dm.core.common.DownloadCategory.VIDEO ->
                CommonR.string.category_video
            com.vertex.dm.core.common.DownloadCategory.MUSIC ->
                CommonR.string.category_music
            com.vertex.dm.core.common.DownloadCategory.IMAGE ->
                CommonR.string.category_image
            com.vertex.dm.core.common.DownloadCategory.DOCUMENT ->
                CommonR.string.category_document
            com.vertex.dm.core.common.DownloadCategory.ARCHIVE ->
                CommonR.string.category_archive
            com.vertex.dm.core.common.DownloadCategory.APK ->
                CommonR.string.category_apk
            com.vertex.dm.core.common.DownloadCategory.OTHER ->
                CommonR.string.category_other
        },
    )


/**
 * Converts app-private file:// URIs to grantable content:// URIs. SAF/MediaStore
 * URIs are already safe to pass through unchanged.
 */
private fun shareableUri(context: android.content.Context, storedUri: String): Uri? {
    val uri = Uri.parse(storedUri)
    if (uri.scheme != "file") return uri
    val path = uri.path ?: return null
    return runCatching {
        val file = java.io.File(path)
        if (!file.isFile || !file.exists()) return@runCatching null
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
    }.getOrNull()
}
