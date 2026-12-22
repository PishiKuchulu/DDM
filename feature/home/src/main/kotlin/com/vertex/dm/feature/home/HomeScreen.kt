package com.vertex.dm.feature.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.NetworkType
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.designsystem.components.EmptyState
import com.vertex.dm.core.designsystem.components.Sparkline
import com.vertex.dm.core.designsystem.components.VertexCard
import com.vertex.dm.core.designsystem.components.VertexMetricPill
import com.vertex.dm.core.designsystem.components.VertexSectionHeader
import com.vertex.dm.core.designsystem.theme.VertexSpacing
import com.vertex.dm.feature.home.components.DownloadCard
import com.vertex.dm.feature.home.components.QueueSection

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onAddDownload: () -> Unit,
    onOpenDetails: (Long) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var searchVisible by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var overflowMenuOpen by remember { mutableStateOf(false) }
    var statsDialogOpen by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            val content = viewModel.exportLinksText()
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                viewModel.notifyMessage(R.string.home_exported_links)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.ShowMessage -> snackbar.showSnackbar(context.getString(event.messageRes))
            }
        }
    }

    BackHandler(enabled = state.isSelectionMode || searchVisible) {
        if (state.isSelectionMode) {
            viewModel.clearSelection()
        } else {
            searchVisible = false
            viewModel.setQuery("")
        }
    }

    val copyUrl: (String) -> Unit = { url ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("url", url))
        viewModel.notifyMessage(R.string.home_link_copied)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (state.isSelectionMode) {
                TopAppBar(
                    title = { Text(stringResource(R.string.home_selected_count, state.selectedIds.size)) },
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearSelection) {
                            Icon(Icons.Outlined.Close, stringResource(CommonR.string.action_close))
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::pauseSelected) {
                            Icon(Icons.Outlined.Pause, stringResource(CommonR.string.action_pause))
                        }
                        IconButton(onClick = viewModel::resumeSelected) {
                            Icon(Icons.Outlined.PlayArrow, stringResource(CommonR.string.action_resume))
                        }
                        IconButton(onClick = viewModel::deleteSelected) {
                            Icon(Icons.Outlined.DeleteOutline, stringResource(CommonR.string.action_delete))
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Text(stringResource(R.string.home_title), style = MaterialTheme.typography.titleLarge)
                    },
                    actions = {
                        IconButton(onClick = {
                            searchVisible = !searchVisible
                            if (!searchVisible) viewModel.setQuery("")
                        }) {
                            Icon(
                                if (searchVisible) Icons.Outlined.Close else Icons.Outlined.Search,
                                contentDescription = stringResource(R.string.home_search_hint),
                            )
                        }
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = stringResource(R.string.home_sort_title))
                            }
                            DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                                HomeSort.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(sortLabel(option)) },
                                        onClick = {
                                            viewModel.setSort(option)
                                            sortMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                        Box {
                            IconButton(onClick = { overflowMenuOpen = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(CommonR.string.action_more))
                            }
                            DropdownMenu(expanded = overflowMenuOpen, onDismissRequest = { overflowMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_stats_title)) },
                                    leadingIcon = { Icon(Icons.Outlined.BarChart, null) },
                                    onClick = {
                                        overflowMenuOpen = false
                                        statsDialogOpen = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_export_links)) },
                                    leadingIcon = { Icon(Icons.Outlined.FileUpload, null) },
                                    onClick = {
                                        overflowMenuOpen = false
                                        exportLauncher.launch("vertex-links.txt")
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!state.isSelectionMode) {
                ExtendedFloatingActionButton(
                    onClick = onAddDownload,
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.home_add_download)) },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(VertexSpacing.sm),
        ) {
            item {
                HomeSearchAndFilters(
                    state = state,
                    searchVisible = searchVisible || state.query.isNotEmpty(),
                    onQueryChange = viewModel::setQuery,
                    onFilterChange = viewModel::setFilter,
                )
            }
            item { SpeedHeader(state, viewModel::pauseAll, viewModel::resumeAll) }
            if (!state.networkStatus.isOnline) item { OfflineBanner() }

            val active = state.filtered(state.active)
            val waiting = state.filtered(state.waiting)
            val queued = state.filtered(state.queued, preserveQueueOrder = true)
            val failed = state.filtered(state.failed)
            val paused = state.filtered(state.paused)
            val recent = if (state.query.isBlank() && state.filter == HomeFilter.ALL) {
                state.filtered(state.recentCompleted)
            } else {
                state.filtered(state.completed)
            }

            val cardClick: (Long) -> Unit = { id ->
                if (state.isSelectionMode) viewModel.toggleSelection(id) else onOpenDetails(id)
            }

            if (active.isNotEmpty()) {
                item { VertexSectionHeader(stringResource(R.string.home_section_active)) }
                items(active, key = { "active_${it.id}" }) { d ->
                    DownloadCard(
                        download = d,
                        onPause = { viewModel.pause(d.id) },
                        onResume = { viewModel.resume(d.id) },
                        onCancel = { viewModel.cancel(d.id) },
                        onClick = { cardClick(d.id) },
                        onLongClick = { viewModel.toggleSelection(d.id) },
                        selected = d.id in state.selectedIds,
                        onRestart = { viewModel.restart(d.id) },
                        onCopyLink = { copyUrl(d.url) },
                    )
                }
            }
            if (waiting.isNotEmpty()) {
                item { VertexSectionHeader(stringResource(R.string.home_section_waiting)) }
                items(waiting, key = { "waiting_${it.id}" }) { d ->
                    DownloadCard(
                        download = d,
                        onPause = { viewModel.pause(d.id) },
                        onResume = { viewModel.resume(d.id) },
                        onCancel = { viewModel.cancel(d.id) },
                        onClick = { cardClick(d.id) },
                        onLongClick = { viewModel.toggleSelection(d.id) },
                        selected = d.id in state.selectedIds,
                        onForceStart = { viewModel.forceStart(d.id) },
                        onCopyLink = { copyUrl(d.url) },
                    )
                }
            }
            if (queued.isNotEmpty()) {
                item {
                    QueueSection(
                        queued = queued,
                        onMoveUp = viewModel::moveUp,
                        onMoveDown = viewModel::moveDown,
                        onPriorityCycle = viewModel::cyclePriority,
                        onPause = viewModel::pause,
                        onCancel = viewModel::cancel,
                        onClick = cardClick,
                    )
                }
            }
            if (failed.isNotEmpty()) {
                item {
                    VertexSectionHeader(
                        stringResource(R.string.home_section_failed),
                        action = {
                            TextButton(onClick = viewModel::retryAllFailed) {
                                Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(stringResource(R.string.home_retry_all))
                            }
                        },
                    )
                }
                items(failed, key = { "failed_${it.id}" }) { d ->
                    DownloadCard(
                        download = d,
                        onPause = {},
                        onResume = { viewModel.retry(d.id) },
                        onCancel = { viewModel.cancel(d.id) },
                        onClick = { cardClick(d.id) },
                        onLongClick = { viewModel.toggleSelection(d.id) },
                        selected = d.id in state.selectedIds,
                        onRestart = { viewModel.restart(d.id) },
                        onCopyLink = { copyUrl(d.url) },
                    )
                }
            }
            if (paused.isNotEmpty()) {
                item { VertexSectionHeader(stringResource(R.string.home_section_paused)) }
                items(paused, key = { "paused_${it.id}" }) { d ->
                    DownloadCard(
                        download = d,
                        onPause = {},
                        onResume = { viewModel.resume(d.id) },
                        onCancel = { viewModel.cancel(d.id) },
                        onClick = { cardClick(d.id) },
                        onLongClick = { viewModel.toggleSelection(d.id) },
                        selected = d.id in state.selectedIds,
                        onRestart = { viewModel.restart(d.id) },
                        onCopyLink = { copyUrl(d.url) },
                    )
                }
            }
            if (recent.isNotEmpty()) {
                item { VertexSectionHeader(stringResource(R.string.home_section_recent)) }
                items(recent, key = { "recent_${it.id}" }) { d ->
                    DownloadCard(
                        download = d,
                        onPause = {},
                        onResume = {},
                        onCancel = {},
                        onClick = { cardClick(d.id) },
                        onLongClick = { viewModel.toggleSelection(d.id) },
                        selected = d.id in state.selectedIds,
                        onRestart = { viewModel.restart(d.id) },
                        onCopyLink = { copyUrl(d.url) },
                    )
                }
            }
            if (!state.loading && active.isEmpty() && waiting.isEmpty() && queued.isEmpty() &&
                failed.isEmpty() && paused.isEmpty() && recent.isEmpty()
            ) {
                item {
                    EmptyState(
                        stringResource(R.string.home_empty_title),
                        message = stringResource(R.string.home_empty_message),
                    )
                }
            }
        }
    }

    if (statsDialogOpen) {
        HomeStatsDialog(stats = state.stats, onDismiss = { statsDialogOpen = false })
    }
}

@Composable
private fun HomeStatsDialog(stats: HomeStats, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_stats_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.home_stats_total_bytes, TimeUtils.formatBytes(stats.totalBytesDownloaded)))
                Text(stringResource(R.string.home_stats_completed, stats.completedCount))
                Text(stringResource(R.string.home_stats_failed, stats.failedCount))
                Text(stringResource(R.string.home_stats_torrents, stats.torrentCount))
                Text(stringResource(R.string.home_stats_speed, TimeUtils.formatSpeed(stats.activeSpeedBps)))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CommonR.string.action_close)) }
        },
    )
}

@Composable
private fun HomeSearchAndFilters(
    state: HomeUiState,
    searchVisible: Boolean,
    onQueryChange: (String) -> Unit,
    onFilterChange: (HomeFilter) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VertexSpacing.md),
        verticalArrangement = Arrangement.spacedBy(VertexSpacing.xs),
    ) {
        if (searchVisible) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = if (state.query.isNotEmpty()) {
                    {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.home_clear_search))
                        }
                    }
                } else null,
                placeholder = { Text(stringResource(R.string.home_search_hint)) },
                shape = MaterialTheme.shapes.large,
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(VertexSpacing.xs)) {
            items(HomeFilter.entries, key = { it.name }) { filter ->
                FilterChip(
                    selected = state.filter == filter,
                    onClick = { onFilterChange(filter) },
                    label = { Text(filterLabel(filter)) },
                )
            }
        }
    }
}

@Composable
private fun filterLabel(filter: HomeFilter): String = when (filter) {
    HomeFilter.ALL -> stringResource(R.string.home_filter_all)
    HomeFilter.ACTIVE -> stringResource(R.string.home_filter_active)
    HomeFilter.QUEUED -> stringResource(R.string.home_filter_queued)
    HomeFilter.PAUSED -> stringResource(R.string.home_filter_paused)
    HomeFilter.FAILED -> stringResource(R.string.home_filter_failed)
    HomeFilter.COMPLETED -> stringResource(R.string.home_filter_completed)
    HomeFilter.TORRENTS -> stringResource(R.string.home_filter_torrents)
}

@Composable
private fun sortLabel(sort: HomeSort): String = when (sort) {
    HomeSort.DATE_DESC -> stringResource(R.string.home_sort_date)
    HomeSort.NAME_ASC -> stringResource(R.string.home_sort_name)
    HomeSort.SIZE_DESC -> stringResource(R.string.home_sort_size)
    HomeSort.PROGRESS_DESC -> stringResource(R.string.home_sort_progress)
}

@Composable
private fun SpeedHeader(state: HomeUiState, onPauseAll: () -> Unit, onResumeAll: () -> Unit) {
    VertexCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VertexSpacing.md),
        contentPadding = PaddingValues(VertexSpacing.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.home_total_speed),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(TimeUtils.formatSpeed(state.totalSpeedBps), style = MaterialTheme.typography.headlineMedium)
            }
            if (state.anyActive) {
                FilledTonalIconButton(onClick = onPauseAll) {
                    Icon(Icons.Outlined.Pause, stringResource(CommonR.string.action_pause_all))
                }
            } else {
                FilledIconButton(onClick = onResumeAll) {
                    Icon(Icons.Outlined.PlayArrow, stringResource(CommonR.string.action_resume_all))
                }
            }
        }
        Spacer(Modifier.height(VertexSpacing.sm))
        Sparkline(
            samples = state.aggregateSpeedSamples,
            modifier = Modifier.fillMaxWidth().height(44.dp),
            contentDescription = stringResource(
                R.string.home_sparkline_desc,
                TimeUtils.formatSpeed(state.totalSpeedBps),
            ),
        )
        Spacer(Modifier.height(VertexSpacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(VertexSpacing.xs)) {
            val networkLabel = when (state.networkStatus.type) {
                NetworkType.WIFI -> stringResource(R.string.net_wifi)
                NetworkType.CELLULAR -> if (state.networkStatus.isMetered) {
                    stringResource(R.string.net_mobile_data)
                } else {
                    stringResource(R.string.net_cellular)
                }
                NetworkType.ETHERNET -> stringResource(R.string.net_ethernet)
                NetworkType.VPN -> stringResource(R.string.net_vpn)
                else -> stringResource(R.string.net_offline)
            }
            VertexMetricPill(
                networkLabel,
                if (state.networkStatus.isOnline) stringResource(R.string.home_online) else stringResource(R.string.home_offline),
                Modifier.weight(1f),
            )
            VertexMetricPill(stringResource(R.string.home_section_active), state.active.size.toString(), Modifier.weight(1f))
            if (state.freeBytes >= 0) {
                VertexMetricPill(
                    stringResource(R.string.home_free_label),
                    TimeUtils.formatBytes(state.freeBytes),
                    Modifier.weight(1.35f),
                )
            }
        }
    }
}

@Composable
private fun OfflineBanner() {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VertexSpacing.md),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            Modifier.padding(VertexSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VertexSpacing.sm),
        ) {
            Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Text(
                stringResource(R.string.home_offline_banner),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}
