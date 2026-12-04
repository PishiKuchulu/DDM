package com.vertex.dm.feature.details

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import com.vertex.dm.core.data.domain.usecase.VerifyChecksumUseCase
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
    val torrentMetadata by viewModel.torrentMetadata.collectAsStateWithLifecycle()
    val torrentFiles by viewModel.torrentFiles.collectAsStateWithLifecycle()
    val fileSelections by viewModel.fileSelections.collectAsStateWithLifecycle()
    val fileProgress by viewModel.fileProgress.collectAsStateWithLifecycle()
    val trackers by viewModel.trackers.collectAsStateWithLifecycle()
    val seedSnapshot by viewModel.seedSnapshot.collectAsStateWithLifecycle()
    val verifying by viewModel.verifying.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showDeleteDialog by remember { mutableStateOf(false) }

    val copiedMsg = stringResource(R.string.details_copied)
    val checksumOk = stringResource(R.string.details_checksum_ok)
    val checksumFail = stringResource(R.string.details_checksum_fail)
    val checksumUnavailable = stringResource(R.string.details_checksum_unavailable)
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
                    snackbar.showSnackbar(
                        when (event.result) {
                            is VerifyChecksumUseCase.Result.Match -> checksumOk
                            is VerifyChecksumUseCase.Result.Mismatch -> checksumFail
                            VerifyChecksumUseCase.Result.FileUnavailable -> checksumUnavailable
                        },
                    )
                }

                is DetailsEvent.OpenFailed -> {
                    snackbar.showSnackbar(context.getString(event.messageRes))
                }
                is DetailsEvent.Error -> {
                    snackbar.showSnackbar(context.getString(event.messageRes))
                }
                DetailsEvent.TrackerInvalid -> {
                    snackbar.showSnackbar(
                        context.getString(R.string.details_tracker_invalid),
                    )
                }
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
            DetailsUiState.Loading -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            DetailsUiState.NotFound -> EmptyState(
                title = stringResource(R.string.details_not_found),
                message = stringResource(R.string.details_not_found_msg),
            )

            is DetailsUiState.Ready -> DetailsContent(
                download = s.download,
                torrentMetadata = torrentMetadata,
                torrentFiles = torrentFiles,
                fileSelections = fileSelections,
                fileProgress = fileProgress,
                trackers = trackers,
                seedSnapshot = seedSnapshot,
                onPause = viewModel::pause,
                onResume = viewModel::resume,
                onCancel = viewModel::cancel,
                onOpenFailed = { viewModel.openFailed(R.string.details_open_failed) },
                onRestart = viewModel::restart,
                onRetry = viewModel::retry,
                onSpeedLimitChange = viewModel::setSpeedLimit,
                onCopyLink = viewModel::copyLink,
                onCopyPath = viewModel::copyPath,
                onVerify = viewModel::verifyChecksum,
                verifying = verifying,
                onFileWantedChange = viewModel::setFileWanted,
                onFilePriorityChange = viewModel::setFilePriority,
                onAddTracker = viewModel::addTracker,
                onRemoveTracker = viewModel::removeTracker,
                onSeedEnabledChange = viewModel::setSeedEnabled,
                onSeedLimitsChange = viewModel::setSeedLimits,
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
    torrentMetadata: com.vertex.dm.core.database.entity.TorrentMetadataEntity?,
    torrentFiles: List<com.vertex.dm.core.torrent.model.TorrentFileDescriptor>,
    fileSelections: Map<Int, com.vertex.dm.core.torrent.model.TorrentFilePriority>,
    fileProgress: List<com.vertex.dm.core.torrent.engine.TorrentEngine.FileProgress>,
    trackers: List<String>,
    seedSnapshot: com.vertex.dm.core.torrent.engine.TorrentEngine.SeedSnapshot?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onOpenFailed: () -> Unit,
    onRestart: () -> Unit,
    onRetry: () -> Unit,
    onSpeedLimitChange: (Int) -> Unit,
    onCopyLink: (String) -> Unit,
    onCopyPath: (String) -> Unit,
    onVerify: (String, String) -> Unit,
    verifying: Boolean,
    onFileWantedChange: (Int, Boolean) -> Unit,
    onFilePriorityChange: (Int, com.vertex.dm.core.torrent.model.TorrentFilePriority) -> Unit,
    onAddTracker: (String) -> Unit,
    onRemoveTracker: (String) -> Unit = {},
    onSeedEnabledChange: (Boolean) -> Unit,
    onSeedLimitsChange: (Float, Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = statusColorFor(download.status)
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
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
                        download.isActive -> OutlinedButton(
                            onClick = onPause,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Pause, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(CommonR.string.action_pause))
                        }

                        download.status == DownloadStatus.PAUSED ||
                            download.status == DownloadStatus.QUEUED ||
                            download.status.isWaiting -> {
                            Button(
                                onClick = onResume,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(CommonR.string.action_resume))
                            }
                        }

                        download.isFailed -> Button(
                            onClick = onRetry,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(CommonR.string.action_retry))
                        }
                    }
                    OutlinedButton(
                        onClick = onRestart,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Text(stringResource(CommonR.string.action_restart))
                    }
                    val canCancel = download.isActive || download.status.isWaiting ||
                        download.status == DownloadStatus.PAUSED ||
                        download.status == DownloadStatus.QUEUED || download.isFailed
                    if (canCancel) {
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Text(stringResource(CommonR.string.action_cancel))
                        }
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
                    val speedGraphDesc = stringResource(R.string.details_speed_graph_desc)
                    Sparkline(
                        samples = download.speedSamples,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(80.dp)
                            .semantics(mergeDescendants = true) {
                                contentDescription = speedGraphDesc
                            },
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

        // Per-download speed limit; meaningless once finished.
        if (!download.isCompleted) {
            item {
                SpeedLimitSection(
                    speedLimitBps = download.speedLimitBps,
                    onSpeedLimitChange = onSpeedLimitChange,
                )
            }
        }

        // Torrent files, trackers and seeding. The file list only exists once
        // the engine has resolved the torrent metadata, so show a pending
        // note instead of silently omitting the section for magnets.
        if (download.kind == com.vertex.dm.core.common.DownloadKind.TORRENT) {
            if (torrentFiles.isNotEmpty()) {
                item {
                    TorrentFilesSection(
                        files = torrentFiles,
                        selections = fileSelections,
                        progress = fileProgress,
                        onWantedChange = onFileWantedChange,
                        onPriorityChange = onFilePriorityChange,
                    )
                }
            } else {
                item {
                    VertexCard {
                        Text(
                            stringResource(R.string.details_torrent_files),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.details_torrent_files_pending),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                TorrentTrackersSection(
                    trackers = trackers,
                    onAddTracker = onAddTracker,
                    onRemoveTracker = onRemoveTracker,
                )
            }
            if (download.isCompleted && torrentMetadata != null) {
                item {
                    TorrentSeedSection(
                        metadata = torrentMetadata,
                        snapshot = seedSnapshot,
                        onSeedEnabledChange = onSeedEnabledChange,
                        onSeedLimitsChange = onSeedLimitsChange,
                    )
                }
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
                    verifying = verifying,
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
                            if (shareableUri == null) {
                                onOpenFailed()
                                return@TextButton
                            }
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
                            }.onFailure { onOpenFailed() }
                        }) { Text(stringResource(CommonR.string.action_open)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedLimitSection(
    speedLimitBps: Long,
    onSpeedLimitChange: (Int) -> Unit,
) {
    // Commits on Done / focus loss only: intermediate keystrokes (including a
    // transient blank while editing) never reach the live limiter, and a
    // blank field restores the committed value instead of mapping to 0.
    val committedText = if (speedLimitBps == 0L) "" else (speedLimitBps / 1024).toString()
    var speedText by remember(speedLimitBps) { mutableStateOf(committedText) }
    var error by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    fun commit() {
        if (speedText.isBlank()) {
            speedText = committedText
            error = false
            return
        }
        val parsed = speedText.toIntOrNull()
        if (parsed == null || parsed < 0) {
            error = true
            return
        }
        error = false
        onSpeedLimitChange(parsed)
        focusManager.clearFocus()
    }
    VertexCard {
        Text(
            stringResource(R.string.details_speed_limit_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = speedText,
            onValueChange = {
                speedText = it
                error = false
            },
            label = { Text(stringResource(R.string.details_speed_limit)) },
            supportingText = {
                Text(
                    stringResource(
                        if (error) R.string.details_invalid_number
                        else R.string.details_speed_limit_hint,
                    ),
                )
            },
            isError = error,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { commit() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { if (!it.isFocused && speedText != committedText) commit() },
            singleLine = true,
        )
    }
}

@Composable
private fun TorrentFilesSection(
    files: List<com.vertex.dm.core.torrent.model.TorrentFileDescriptor>,
    selections: Map<Int, com.vertex.dm.core.torrent.model.TorrentFilePriority>,
    progress: List<com.vertex.dm.core.torrent.engine.TorrentEngine.FileProgress>,
    onWantedChange: (Int, Boolean) -> Unit,
    onPriorityChange: (Int, com.vertex.dm.core.torrent.model.TorrentFilePriority) -> Unit,
) {
    val shown = files.take(MAX_TORRENT_FILES_SHOWN)
    val progressByIndex = progress.associateBy { it.index }
    VertexCard {
        Text(
            stringResource(R.string.details_torrent_files),
            style = MaterialTheme.typography.titleSmall,
        )
        if (files.size > shown.size) {
            Text(
                stringResource(R.string.details_torrent_files_count, shown.size, files.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        shown.forEach { file ->
            val priority = selections[file.index]
                ?: com.vertex.dm.core.torrent.model.TorrentFilePriority.NORMAL
            val wanted = priority != com.vertex.dm.core.torrent.model.TorrentFilePriority.SKIP
            val done = progressByIndex[file.index]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Checkbox(
                    checked = wanted,
                    onCheckedChange = { onWantedChange(file.index, it) },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.path.substringAfterLast('/'),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                    Text(
                        text = if (done != null && file.sizeBytes > 0) {
                            "${TimeUtils.formatBytes(done.doneBytes)} / " +
                                TimeUtils.formatBytes(file.sizeBytes)
                        } else {
                            TimeUtils.formatBytes(file.sizeBytes)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PriorityMenu(
                    priority = priority,
                    enabled = wanted,
                    onPriorityChange = { onPriorityChange(file.index, it) },
                )
            }
        }
    }
}

@Composable
private fun PriorityMenu(
    priority: com.vertex.dm.core.torrent.model.TorrentFilePriority,
    enabled: Boolean,
    onPriorityChange: (com.vertex.dm.core.torrent.model.TorrentFilePriority) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 8.dp,
                vertical = 0.dp,
            ),
        ) {
            Text(
                text = stringResource(
                    when (priority) {
                        com.vertex.dm.core.torrent.model.TorrentFilePriority.SKIP ->
                            R.string.details_priority_skip
                        com.vertex.dm.core.torrent.model.TorrentFilePriority.LOW ->
                            R.string.details_priority_low
                        com.vertex.dm.core.torrent.model.TorrentFilePriority.NORMAL ->
                            R.string.details_priority_normal
                        com.vertex.dm.core.torrent.model.TorrentFilePriority.HIGH ->
                            R.string.details_priority_high
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        androidx.compose.material3.DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            com.vertex.dm.core.torrent.model.TorrentFilePriority.entries.forEach { option ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                when (option) {
                                    com.vertex.dm.core.torrent.model.TorrentFilePriority.SKIP ->
                                        R.string.details_priority_skip
                                    com.vertex.dm.core.torrent.model.TorrentFilePriority.LOW ->
                                        R.string.details_priority_low
                                    com.vertex.dm.core.torrent.model.TorrentFilePriority.NORMAL ->
                                        R.string.details_priority_normal
                                    com.vertex.dm.core.torrent.model.TorrentFilePriority.HIGH ->
                                        R.string.details_priority_high
                                },
                            ),
                        )
                    },
                    onClick = {
                        expanded = false
                        onPriorityChange(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun TorrentTrackersSection(
    trackers: List<String>,
    onAddTracker: (String) -> Unit,
    onRemoveTracker: (String) -> Unit,
) {
    var trackerText by remember { mutableStateOf("") }
    VertexCard {
        Text(
            stringResource(R.string.details_trackers),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(8.dp))
        if (trackers.isEmpty()) {
            Text(
                stringResource(R.string.details_trackers_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            trackers.forEach { tracker ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 2.dp),
                ) {
                    Text(
                        text = tracker,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onRemoveTracker(tracker) }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.details_tracker_remove),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = trackerText,
                onValueChange = { trackerText = it },
                label = { Text(stringResource(R.string.details_tracker_add)) },
                placeholder = { Text(stringResource(R.string.details_tracker_hint)) },
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                val url = trackerText.trim()
                if (url.isNotEmpty()) {
                    onAddTracker(url)
                    trackerText = ""
                }
            }) {
                Text(stringResource(R.string.details_tracker_add_button))
            }
        }
    }
}

@Composable
private fun TorrentSeedSection(
    metadata: com.vertex.dm.core.database.entity.TorrentMetadataEntity,
    snapshot: com.vertex.dm.core.torrent.engine.TorrentEngine.SeedSnapshot?,
    onSeedEnabledChange: (Boolean) -> Unit,
    onSeedLimitsChange: (Float, Long) -> Unit,
) {
    val ratioCommitted =
        if (metadata.seedRatioLimit > 0f) metadata.seedRatioLimit.toString() else ""
    val timeCommitted =
        if (metadata.seedTimeLimitMinutes > 0L) metadata.seedTimeLimitMinutes.toString() else ""
    var ratioText by remember(metadata.seedRatioLimit) { mutableStateOf(ratioCommitted) }
    var timeText by remember(metadata.seedTimeLimitMinutes) { mutableStateOf(timeCommitted) }
    var limitsError by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // Commits on Done / focus loss only: a blank field restores the persisted
    // value instead of mapping to 0, and editing never restarts the live
    // libtorrent seed session per keystroke.
    fun commitLimits() {
        val ratio = if (ratioText.isBlank()) {
            metadata.seedRatioLimit
        } else {
            ratioText.toFloatOrNull()
        }
        val time = if (timeText.isBlank()) {
            metadata.seedTimeLimitMinutes
        } else {
            timeText.toLongOrNull()
        }
        if (ratio == null || ratio < 0f || time == null || time < 0L) {
            limitsError = true
            return
        }
        limitsError = false
        onSeedLimitsChange(ratio, time)
        focusManager.clearFocus()
    }
    val seeding = snapshot != null || metadata.seedEnabled
    val seedStateDescription = stringResource(
        if (seeding) R.string.details_yes else R.string.details_no,
    )
    VertexCard {
        Text(
            stringResource(R.string.details_seed_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(R.string.details_seed_sub),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = seeding,
                    role = Role.Switch,
                    onValueChange = onSeedEnabledChange,
                )
                .semantics { stateDescription = seedStateDescription },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.details_seed_enable),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.Switch(
                checked = seeding,
                onCheckedChange = null,
            )
        }
        if (snapshot != null) {
            InfoRow(
                label = stringResource(R.string.details_seed_upload_rate),
                value = TimeUtils.formatSpeed(snapshot.uploadRateBps),
            )
            InfoRow(
                label = stringResource(R.string.details_seed_ratio),
                value = snapshot.ratio?.let { "%.2f".format(it) }
                    ?: stringResource(R.string.details_unknown),
            )
            InfoRow(
                label = stringResource(R.string.details_seed_duration),
                value = TimeUtils.formatEta(snapshot.seedingDurationSeconds),
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = ratioText,
            onValueChange = {
                ratioText = it
                limitsError = false
            },
            label = { Text(stringResource(R.string.details_seed_ratio_limit)) },
            supportingText = {
                Text(
                    stringResource(
                        if (limitsError) R.string.details_invalid_number
                        else R.string.details_seed_ratio_hint,
                    ),
                )
            },
            isError = limitsError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { commitLimits() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused &&
                        (ratioText != ratioCommitted || timeText != timeCommitted)
                    ) commitLimits()
                },
            singleLine = true,
        )
        OutlinedTextField(
            value = timeText,
            onValueChange = {
                timeText = it
                limitsError = false
            },
            label = { Text(stringResource(R.string.details_seed_time_limit)) },
            supportingText = {
                Text(
                    stringResource(
                        if (limitsError) R.string.details_invalid_number
                        else R.string.details_seed_time_hint,
                    ),
                )
            },
            isError = limitsError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { commitLimits() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused &&
                        (ratioText != ratioCommitted || timeText != timeCommitted)
                    ) commitLimits()
                },
            singleLine = true,
        )
    }
}

private const val MAX_TORRENT_FILES_SHOWN = 100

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
                    textDirection = TextDirection.Ltr,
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
