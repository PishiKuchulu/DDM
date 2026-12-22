package com.vertex.dm.feature.details

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.database.entity.TorrentFileEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.designsystem.components.EmptyState
import com.vertex.dm.core.designsystem.components.ProgressRing
import com.vertex.dm.core.designsystem.components.Sparkline
import com.vertex.dm.core.designsystem.components.VertexCard
import com.vertex.dm.core.designsystem.components.statusColorFor
import com.vertex.dm.core.storage.FileNameParser
import com.vertex.dm.core.torrent.engine.TorrentEngine
import com.vertex.dm.feature.details.components.ChecksumSection
import com.vertex.dm.feature.details.components.ChunkVisualization
import java.io.File
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Full details screen: progress ring, chunk map, speed graph, metadata, priority & speed-limit
 * controls, expired-link refresh, manual ZIP extract, APK safety dialog, checksum + VirusTotal
 * hash lookup, and dedicated 5-tab BitTorrent inspection view (Overview / Files / Peers /
 * Trackers / Pieces).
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
    var showRefreshDialog by remember { mutableStateOf(false) }
    var refreshUrlInput by remember { mutableStateOf("") }
    var pendingSizeMismatch by remember { mutableStateOf<DetailsEvent.RefreshSizeMismatch?>(null) }
    var showSpeedLimitDialog by remember { mutableStateOf(false) }
    var speedLimitInput by remember { mutableStateOf("") }
    var showAddTrackerDialog by remember { mutableStateOf(false) }
    var trackerInput by remember { mutableStateOf("") }
    var pendingExecutableOpen by remember { mutableStateOf<Download?>(null) }

    val copiedMsg = stringResource(R.string.details_copied)
    val checksumOk = stringResource(R.string.details_checksum_ok)
    val checksumFail = stringResource(R.string.details_checksum_fail)

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is DetailsEvent.CopyToClipboard -> {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("DDM", event.text))
                    snackbar.showSnackbar(copiedMsg)
                }
                DetailsEvent.Deleted -> onBack()
                is DetailsEvent.ChecksumVerified ->
                    snackbar.showSnackbar(if (event.match) checksumOk else checksumFail)
                is DetailsEvent.Message ->
                    snackbar.showSnackbar(context.getString(event.messageRes))
                is DetailsEvent.Extracted ->
                    snackbar.showSnackbar(context.getString(R.string.details_extracted, event.entries))
                is DetailsEvent.RefreshSizeMismatch ->
                    pendingSizeMismatch = event
            }
        }
    }

    val openDownloadFile: (Download) -> Unit = { dl ->
        dl.finalFileUri?.let { uriStr ->
            shareableUri(context, uriStr)?.let { contentUri ->
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(contentUri, dl.mimeType ?: "*/*")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        },
                    )
                }
            }
        }
    }

    val shareDownloadFile: (Download) -> Unit = { dl ->
        dl.finalFileUri?.let { uriStr ->
            shareableUri(context, uriStr)?.let { contentUri ->
                runCatching {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = dl.mimeType ?: "application/octet-stream"
                        putExtra(Intent.EXTRA_STREAM, contentUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(share, dl.displayName))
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
                        overflow = TextOverflow.Ellipsis,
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
                    val ready = state as? DetailsUiState.Ready
                    if (ready?.download?.finalFileUri != null) {
                        IconButton(onClick = { shareDownloadFile(ready.download) }) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(CommonR.string.action_share))
                        }
                    }
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(Icons.Outlined.Delete, contentDescription = stringResource(CommonR.string.action_delete))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when (val s = state) {
            DetailsUiState.Loading -> Unit
            DetailsUiState.NotFound -> Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    title = stringResource(R.string.details_not_found),
                    message = stringResource(R.string.details_not_found_msg),
                )
            }

            is DetailsUiState.Ready -> {
                if (s.download.kind == DownloadKind.TORRENT) {
                    TorrentDetailsShell(
                        state = s,
                        viewModel = viewModel,
                        onOpenSpeedLimit = {
                            speedLimitInput = if (s.download.speedLimitBps > 0) (s.download.speedLimitBps / 1024L).toString() else ""
                            showSpeedLimitDialog = true
                        },
                        onOpenAddTracker = {
                            trackerInput = ""
                            showAddTrackerDialog = true
                        },
                        onOpenFile = {
                            if (FileNameParser.isExecutableOrScript(s.download.fileName)) {
                                pendingExecutableOpen = s.download
                            } else {
                                openDownloadFile(s.download)
                            }
                        },
                        modifier = Modifier.padding(padding),
                    )
                } else {
                    DetailsContent(
                        download = s.download,
                        onPause = viewModel::pause,
                        onResume = viewModel::resume,
                        onCancel = viewModel::cancel,
                        onRestart = viewModel::restart,
                        onRetry = viewModel::retry,
                        onForceStart = viewModel::forceStart,
                        onSetPriority = viewModel::setPriority,
                        onOpenSpeedLimit = {
                            speedLimitInput = if (s.download.speedLimitBps > 0) (s.download.speedLimitBps / 1024L).toString() else ""
                            showSpeedLimitDialog = true
                        },
                        onOpenRefreshLink = {
                            refreshUrlInput = s.download.url
                            showRefreshDialog = true
                        },
                        onExtractZip = viewModel::extractZip,
                        onCopyLink = viewModel::copyLink,
                        onCopyPath = viewModel::copyPath,
                        onOpenFile = {
                            if (FileNameParser.isExecutableOrScript(s.download.fileName)) {
                                pendingExecutableOpen = s.download
                            } else {
                                openDownloadFile(s.download)
                            }
                        },
                        onVerify = viewModel::verifyChecksum,
                        modifier = Modifier.padding(padding),
                    )
                }
            }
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

    if (showRefreshDialog) {
        AlertDialog(
            onDismissRequest = { showRefreshDialog = false },
            title = { Text(stringResource(R.string.details_refresh_link_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.details_refresh_link_body), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = refreshUrlInput,
                        onValueChange = { refreshUrlInput = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRefreshDialog = false
                        viewModel.refreshLink(refreshUrlInput)
                    },
                    enabled = refreshUrlInput.isNotBlank(),
                ) { Text(stringResource(R.string.details_refresh_link_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showRefreshDialog = false }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    pendingSizeMismatch?.let { mismatch ->
        AlertDialog(
            onDismissRequest = { pendingSizeMismatch = null },
            title = { Text(stringResource(R.string.details_size_mismatch_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.details_size_mismatch_body,
                        TimeUtils.formatBytes(mismatch.expectedBytes),
                        TimeUtils.formatBytes(mismatch.newBytes),
                    ),
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingSizeMismatch = null
                    viewModel.refreshLink(mismatch.newUrl, allowSizeMismatchRestart = true)
                }) { Text(stringResource(CommonR.string.action_restart)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingSizeMismatch = null }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    if (showSpeedLimitDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedLimitDialog = false },
            title = { Text(stringResource(R.string.details_speed_limit_title)) },
            text = {
                OutlinedTextField(
                    value = speedLimitInput,
                    onValueChange = { speedLimitInput = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.details_speed_limit_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    showSpeedLimitDialog = false
                    viewModel.setSpeedLimitKbps(speedLimitInput.toIntOrNull() ?: 0)
                }) { Text(stringResource(CommonR.string.action_done)) }
            },
            dismissButton = {
                TextButton(onClick = { showSpeedLimitDialog = false }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    if (showAddTrackerDialog) {
        AlertDialog(
            onDismissRequest = { showAddTrackerDialog = false },
            title = { Text(stringResource(R.string.details_torrent_add_tracker)) },
            text = {
                OutlinedTextField(
                    value = trackerInput,
                    onValueChange = { trackerInput = it },
                    placeholder = { Text("https://tracker.example.org/announce") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAddTrackerDialog = false
                        viewModel.addTorrentTracker(trackerInput)
                    },
                    enabled = trackerInput.isNotBlank(),
                ) { Text(stringResource(CommonR.string.action_done)) }
            },
            dismissButton = {
                TextButton(onClick = { showAddTrackerDialog = false }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    pendingExecutableOpen?.let { dl ->
        AlertDialog(
            onDismissRequest = { pendingExecutableOpen = null },
            title = { Text(stringResource(R.string.details_executable_warning_title)) },
            text = { Text(stringResource(R.string.details_executable_warning_body, dl.fileName)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingExecutableOpen = null
                    openDownloadFile(dl)
                }) { Text(stringResource(R.string.details_open_anyway)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingExecutableOpen = null }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TorrentDetailsShell(
    state: DetailsUiState.Ready,
    viewModel: DownloadDetailsViewModel,
    onOpenSpeedLimit: () -> Unit,
    onOpenAddTracker: () -> Unit,
    onOpenFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        R.string.details_tab_overview,
        R.string.details_tab_files,
        R.string.details_tab_peers,
        R.string.details_tab_trackers,
        R.string.details_tab_pieces,
    )

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, labelRes ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(stringResource(labelRes)) },
                )
            }
        }

        when (selectedTab) {
            0 -> TorrentOverviewTab(
                download = state.download,
                meta = state.torrentMetadata,
                live = state.torrentDetails,
                viewModel = viewModel,
                onOpenSpeedLimit = onOpenSpeedLimit,
                onOpenFile = onOpenFile,
            )
            1 -> TorrentFilesTab(
                files = state.torrentFiles,
                onPriorityChange = viewModel::setTorrentFilePriority,
            )
            2 -> TorrentPeersTab(peers = state.torrentDetails?.peers.orEmpty())
            3 -> TorrentTrackersTab(
                trackers = state.torrentDetails?.trackers.orEmpty(),
                persistedTrackers = state.torrentMetadata?.trackersJson.orEmpty(),
                onAddTracker = onOpenAddTracker,
                onForceReannounce = viewModel::forceReannounceTorrent,
            )
            4 -> TorrentPiecesTab(
                pieceCount = state.torrentDetails?.pieceCount ?: state.torrentMetadata?.pieceCount ?: 0,
                piecesCompleted = state.torrentDetails?.piecesCompleted ?: BooleanArray(0),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TorrentOverviewTab(
    download: Download,
    meta: TorrentMetadataEntity?,
    live: TorrentEngine.DetailsSnapshot?,
    viewModel: DownloadDetailsViewModel,
    onOpenSpeedLimit: () -> Unit,
    onOpenFile: () -> Unit,
) {
    val statusColor = statusColorFor(download.status)
    val sequential = live?.sequential ?: meta?.sequentialDownload ?: false
    val isPrivate = live?.isPrivate ?: meta?.isPrivate ?: false

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(16.dp),
    ) {
        item {
            VertexCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressRing(
                        progress = download.fraction,
                        indeterminate = download.totalBytes <= 0 && download.isActive,
                        ringColor = statusColor,
                        label = "${(download.fraction * 100).toInt()}%",
                        size = 88.dp,
                    )
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(statusText(download.status), style = MaterialTheme.typography.titleMedium, color = statusColor)
                        if (isPrivate) {
                            Text(
                                stringResource(R.string.details_torrent_private),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        InfoRow(stringResource(R.string.details_torrent_seeds), (live?.seeds ?: download.seeds).toString())
                        InfoRow(stringResource(R.string.details_torrent_peers), (live?.peers?.size ?: download.activeConnections).toString())
                        InfoRow(stringResource(R.string.details_speed), TimeUtils.formatSpeed(download.speedBps))
                        InfoRow(stringResource(R.string.details_torrent_upload_speed), TimeUtils.formatSpeed(live?.uploadRateBps ?: download.uploadSpeedBps))
                        InfoRow(stringResource(R.string.details_torrent_ratio), "%.2f".format(live?.shareRatio ?: download.shareRatio))
                    }
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (download.isActive) {
                        OutlinedButton(onClick = viewModel::pause) { Text(stringResource(CommonR.string.action_pause)) }
                    } else {
                        Button(onClick = viewModel::resume) { Text(stringResource(CommonR.string.action_resume)) }
                    }
                    OutlinedButton(onClick = viewModel::forceStart) { Text(stringResource(R.string.details_force_start)) }
                    OutlinedButton(onClick = viewModel::forceRecheckTorrent) { Text(stringResource(R.string.details_torrent_recheck)) }
                    OutlinedButton(onClick = onOpenSpeedLimit) { Text(stringResource(R.string.details_speed_limit_title)) }
                    if (download.finalFileUri != null) {
                        OutlinedButton(onClick = onOpenFile) { Text(stringResource(CommonR.string.action_open)) }
                    }
                }
            }
        }

        item {
            VertexCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.details_torrent_sequential), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.details_torrent_sequential_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = sequential, onCheckedChange = viewModel::setTorrentSequential)
                }
            }
        }

        item {
            VertexCard {
                Text(stringResource(R.string.details_info), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                (meta?.infoHashV1 ?: meta?.infoHashV2)?.let { InfoRow(stringResource(R.string.details_torrent_infohash), it) }
                InfoRow(stringResource(R.string.details_size), TimeUtils.formatBytes(download.totalBytes.coerceAtLeast(0L)))
                InfoRow(stringResource(R.string.details_downloaded), TimeUtils.formatBytes(download.downloadedBytes))
                live?.magnetUri?.let { magnet ->
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { viewModel.copyLink(magnet) }) {
                        Text(stringResource(R.string.details_torrent_copy_magnet))
                    }
                }
            }
        }
    }
}

@Composable
private fun TorrentFilesTab(
    files: List<TorrentFileEntity>,
    onPriorityChange: (Int, Int) -> Unit,
) {
    if (files.isEmpty()) {
        EmptyState(
            title = stringResource(R.string.details_torrent_no_files),
            message = stringResource(R.string.details_torrent_no_files_msg),
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(files, key = { it.fileIndex }) { file ->
            VertexCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = file.priority > 0,
                        onCheckedChange = { checked ->
                            onPriorityChange(file.fileIndex, if (checked) 4 else 0)
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.path, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            TimeUtils.formatBytes(file.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilterChip(
                        selected = file.priority > 4,
                        onClick = {
                            val next = when (file.priority) {
                                0 -> 4
                                4 -> 6
                                6 -> 7
                                else -> 0
                            }
                            onPriorityChange(file.fileIndex, next)
                        },
                        label = {
                            Text(
                                stringResource(
                                    when {
                                        file.priority <= 0 -> R.string.details_torrent_prio_skip
                                        file.priority <= 4 -> R.string.details_torrent_prio_normal
                                        file.priority <= 6 -> R.string.details_torrent_prio_high
                                        else -> R.string.details_torrent_prio_max
                                    },
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TorrentPeersTab(peers: List<TorrentEngine.PeerSnapshot>) {
    if (peers.isEmpty()) {
        EmptyState(
            title = stringResource(R.string.details_torrent_no_peers),
            message = stringResource(R.string.details_torrent_no_peers_msg),
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(peers, key = { it.ip }) { peer ->
            VertexCard {
                Text(peer.ip, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                Text(
                    "${peer.client.ifBlank { "Unknown" }} · ↓ ${TimeUtils.formatSpeed(peer.downloadRateBps)} · ↑ ${TimeUtils.formatSpeed(peer.uploadRateBps)} · ${(peer.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TorrentTrackersTab(
    trackers: List<TorrentEngine.TrackerSnapshot>,
    persistedTrackers: String,
    onAddTracker: () -> Unit,
    onForceReannounce: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddTracker) { Text(stringResource(R.string.details_torrent_add_tracker)) }
                OutlinedButton(onClick = onForceReannounce) { Text(stringResource(R.string.details_torrent_reannounce)) }
            }
        }
        if (trackers.isNotEmpty()) {
            items(trackers, key = { "${it.tier}_${it.url}" }) { tracker ->
                VertexCard {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(tracker.url, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    }
                    Text(
                        "Tier ${tracker.tier} · " + stringResource(
                            if (tracker.verified) R.string.details_torrent_tracker_ok else R.string.details_torrent_tracker_pending,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (persistedTrackers.isNotBlank()) {
            item {
                VertexCard {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(persistedTrackers, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    }
                }
            }
        }
    }
}

@Composable
private fun TorrentPiecesTab(pieceCount: Int, piecesCompleted: BooleanArray) {
    val doneColor = MaterialTheme.colorScheme.primary
    val missingColor = MaterialTheme.colorScheme.surfaceVariant
    val doneCount = piecesCompleted.count { it }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            VertexCard {
                Text(
                    stringResource(R.string.details_torrent_pieces_summary, doneCount, pieceCount),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(10.dp))
                if (piecesCompleted.isEmpty()) {
                    Text(
                        stringResource(R.string.details_torrent_pieces_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Canvas(modifier = Modifier.fillMaxWidth().height(200.dp)) {
                        val total = piecesCompleted.size
                        val cols = ceil(sqrt(total.toDouble() * (size.width / size.height.coerceAtLeast(1f)))).toInt().coerceAtLeast(1)
                        val rows = ceil(total.toDouble() / cols).toInt().coerceAtLeast(1)
                        val cellW = size.width / cols
                        val cellH = size.height / rows
                        val pad = 1.dp.toPx().coerceAtMost(minOf(cellW, cellH) * 0.25f)
                        for (i in 0 until total) {
                            val r = i / cols
                            val c = i % cols
                            drawRect(
                                color = if (piecesCompleted[i]) doneColor else missingColor,
                                topLeft = Offset(c * cellW + pad, r * cellH + pad),
                                size = Size((cellW - pad * 2).coerceAtLeast(1f), (cellH - pad * 2).coerceAtLeast(1f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailsContent(
    download: Download,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRestart: () -> Unit,
    onRetry: () -> Unit,
    onForceStart: () -> Unit,
    onSetPriority: (DownloadPriority) -> Unit,
    onOpenSpeedLimit: () -> Unit,
    onOpenRefreshLink: () -> Unit,
    onExtractZip: () -> Unit,
    onCopyLink: (String) -> Unit,
    onCopyPath: (String) -> Unit,
    onOpenFile: () -> Unit,
    onVerify: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor = statusColorFor(download.status)
    val canCancel = download.isActive || download.status.isWaiting ||
        download.status == DownloadStatus.PAUSED || download.status == DownloadStatus.QUEUED
    val isZip = download.isCompleted &&
        (download.fileName.endsWith(".zip", ignoreCase = true) || download.mimeType.equals("application/zip", ignoreCase = true))

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
    ) {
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
                        Text(statusText(download.status), style = MaterialTheme.typography.titleMedium, color = statusColor)
                        Spacer(Modifier.height(4.dp))
                        InfoRow(
                            label = stringResource(R.string.details_size),
                            value = if (download.totalBytes > 0) TimeUtils.formatBytes(download.totalBytes) else stringResource(R.string.details_unknown),
                        )
                        InfoRow(label = stringResource(R.string.details_downloaded), value = TimeUtils.formatBytes(download.downloadedBytes))
                        if (download.isActive && download.speedBps > 0) {
                            InfoRow(label = stringResource(R.string.details_speed), value = TimeUtils.formatSpeed(download.speedBps))
                            InfoRow(label = stringResource(R.string.details_eta), value = TimeUtils.formatEta(download.etaSeconds))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when {
                        download.isActive -> OutlinedButton(onClick = onPause) {
                            Icon(Icons.Outlined.Pause, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(CommonR.string.action_pause))
                        }
                        download.status == DownloadStatus.PAUSED ||
                            download.status == DownloadStatus.QUEUED ||
                            download.status.isWaiting -> Button(onClick = onResume) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(CommonR.string.action_resume))
                        }
                        download.isFailed -> Button(onClick = onRetry) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(CommonR.string.action_retry))
                        }
                    }
                    if (download.status == DownloadStatus.QUEUED || download.status.isWaiting) {
                        OutlinedButton(onClick = onForceStart) { Text(stringResource(R.string.details_force_start)) }
                    }
                    if (canCancel) {
                        OutlinedButton(onClick = onCancel) {
                            Icon(Icons.Outlined.Close, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(CommonR.string.action_cancel))
                        }
                    }
                    OutlinedButton(onClick = onRestart) { Text(stringResource(CommonR.string.action_restart)) }
                    if (!download.isCompleted) {
                        OutlinedButton(onClick = onOpenRefreshLink) {
                            Icon(Icons.Outlined.Link, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.details_refresh_link_action))
                        }
                    }
                }
            }
        }

        // Priority & per-download speed limit controls
        if (!download.isCompleted) {
            item {
                VertexCard {
                    Text(stringResource(R.string.details_priority_and_limit), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadPriority.entries.forEach { p ->
                            FilterChip(
                                selected = download.priority == p,
                                onClick = { onSetPriority(p) },
                                label = { Text(p.name) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onOpenSpeedLimit) {
                        val limitLabel = if (download.speedLimitBps > 0) {
                            TimeUtils.formatSpeed(download.speedLimitBps)
                        } else {
                            stringResource(R.string.details_unlimited)
                        }
                        Text(stringResource(R.string.details_speed_limit_current, limitLabel))
                    }
                }
            }
        }

        if (download.chunks.isNotEmpty()) {
            item {
                VertexCard {
                    Text(stringResource(R.string.details_chunks, download.chunks.size), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    ChunkVisualization(chunks = download.chunks)
                }
            }
        }

        if (download.speedSamples.size > 1) {
            item {
                VertexCard {
                    Text(stringResource(R.string.details_speed_graph), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    Sparkline(
                        samples = download.speedSamples,
                        modifier = Modifier.fillMaxWidth().height(80.dp),
                        contentDescription = stringResource(
                            R.string.details_sparkline_desc,
                            TimeUtils.formatSpeed(download.speedBps),
                        ),
                    )
                }
            }
        }

        item {
            VertexCard {
                Text(stringResource(R.string.details_info), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                CollapsibleInfoRow(label = stringResource(R.string.details_url), value = download.url)
                download.finalFileUri?.let {
                    CollapsibleInfoRow(label = stringResource(R.string.details_path), value = it)
                }
                InfoRow(label = stringResource(R.string.details_category), value = categoryText(download))
                InfoRow(label = stringResource(R.string.details_connections), value = download.connectionCount.toString())
                InfoRow(label = stringResource(R.string.details_retries), value = "${download.retryCount} / ${download.maxRetries}")
                download.startedAt?.let {
                    InfoRow(label = stringResource(R.string.details_started), value = TimeUtils.formatRelativeTime(it))
                }
                download.completedAt?.let {
                    InfoRow(label = stringResource(R.string.details_completed_at), value = TimeUtils.formatRelativeTime(it))
                }
                InfoRow(
                    label = stringResource(R.string.details_resume_support),
                    value = stringResource(if (download.supportsResume) R.string.details_yes else R.string.details_no),
                )
                download.headersJson?.takeIf { it.isNotBlank() }?.let {
                    CollapsibleInfoRow(label = stringResource(R.string.details_headers), value = it)
                }
            }
        }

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
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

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

        item {
            VertexCard {
                Text(stringResource(R.string.details_actions), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onCopyLink(download.url) }) {
                        Text(stringResource(CommonR.string.action_copy_link))
                    }
                    download.finalFileUri?.let { uri ->
                        TextButton(onClick = { onCopyPath(uri) }) {
                            Text(stringResource(CommonR.string.action_copy_path))
                        }
                        TextButton(onClick = onOpenFile) {
                            Text(stringResource(CommonR.string.action_open))
                        }
                    }
                    if (isZip) {
                        TextButton(onClick = onExtractZip) {
                            Text(stringResource(R.string.details_extract_zip))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f),
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.6f))
    }
}

@Composable
private fun CollapsibleInfoRow(label: String, value: String) {
    val isLong = value.length > 42
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.35f),
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = if (!isLong || expanded) value else value.take(40) + "…",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.weight(0.65f),
                    maxLines = if (expanded) 8 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isLong) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.details_show_less else R.string.details_show_more))
            }
        }
    }
}

@Composable
private fun statusText(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> stringResource(CommonR.string.status_queued)
    DownloadStatus.PREPARING -> stringResource(CommonR.string.status_preparing)
    DownloadStatus.DOWNLOADING -> stringResource(CommonR.string.status_downloading)
    DownloadStatus.PAUSED -> stringResource(CommonR.string.status_paused)
    DownloadStatus.WAITING_FOR_NETWORK -> stringResource(CommonR.string.status_waiting_network)
    DownloadStatus.WAITING_FOR_WIFI -> stringResource(CommonR.string.status_waiting_wifi)
    DownloadStatus.WAITING_FOR_STORAGE -> stringResource(CommonR.string.status_waiting_storage)
    DownloadStatus.WAITING_FOR_SCHEDULE -> stringResource(CommonR.string.status_waiting_schedule)
    DownloadStatus.WAITING_FOR_BATTERY -> stringResource(CommonR.string.status_waiting_battery)
    DownloadStatus.COMPLETED -> stringResource(CommonR.string.status_completed)
    DownloadStatus.FAILED -> stringResource(CommonR.string.status_failed)
    DownloadStatus.CANCELED -> stringResource(CommonR.string.status_canceled)
    DownloadStatus.CORRUPTED -> stringResource(CommonR.string.status_corrupted)
    DownloadStatus.EXPIRED -> stringResource(CommonR.string.status_expired)
}

@Composable
private fun categoryText(download: Download): String = stringResource(
    when (download.category) {
        DownloadCategory.VIDEO -> CommonR.string.category_video
        DownloadCategory.MUSIC -> CommonR.string.category_music
        DownloadCategory.IMAGE -> CommonR.string.category_image
        DownloadCategory.DOCUMENT -> CommonR.string.category_document
        DownloadCategory.ARCHIVE -> CommonR.string.category_archive
        DownloadCategory.APK -> CommonR.string.category_apk
        DownloadCategory.OTHER -> CommonR.string.category_other
    },
)

private fun shareableUri(context: Context, storedUri: String): Uri? {
    val uri = Uri.parse(storedUri)
    if (uri.scheme != "file") return uri
    val path = uri.path ?: return null
    return runCatching {
        val file = File(path)
        if (!file.isFile || !file.exists()) return@runCatching null
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
}
