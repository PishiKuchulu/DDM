package com.vertex.dm.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SignalWifi4Bar
import androidx.compose.material.icons.outlined.SignalWifiOff
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Scaffold
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.NetworkType
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.designsystem.components.VertexCard
import com.vertex.dm.core.designsystem.components.VertexMetricPill
import com.vertex.dm.core.designsystem.components.VertexSectionHeader
import com.vertex.dm.core.designsystem.components.EmptyState
import com.vertex.dm.core.designsystem.components.Sparkline
import com.vertex.dm.core.designsystem.theme.VertexSpacing
import com.vertex.dm.feature.home.components.DownloadCard
import com.vertex.dm.feature.home.components.QueueSection
import com.vertex.dm.core.common.R as CommonR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onAddDownload: () -> Unit,
    onOpenDetails: (Long) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val copiedMsg = stringResource(R.string.home_copied)

    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.ShowMessage -> snackbar.showSnackbar(context.getString(event.messageRes))
                is HomeEvent.CopyToClipboard -> {
                    val clipboard = context.getSystemService(
                        android.content.ClipboardManager::class.java,
                    )
                    clipboard?.setPrimaryClip(
                        android.content.ClipData.newPlainText("Dragon", event.text),
                    )
                    snackbar.showSnackbar(copiedMsg)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.home_title), style = MaterialTheme.typography.titleLarge)
                        Text(
                            stringResource(R.string.home_total_speed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        // 1.12.9: Extended FAB at Start — the shell circular "+" FAB is at
        // End (VertexApp), so the two "Add download" entries no longer
        // overlap each other, the bottom nav, or the list.
        floatingActionButtonPosition = FabPosition.Start,
        floatingActionButton = {
            androidx.compose.material3.ExtendedFloatingActionButton(
                onClick = onAddDownload,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.home_add_download)) },
            )
        },
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
    ) { padding ->
        val active = state.filtered(state.active)
        val waiting = state.filtered(state.waiting)
        val queued = state.filtered(state.queued)
        val failed = state.filtered(state.failed)
        val paused = state.filtered(state.paused)
        val recent = if (state.query.isBlank()) {
            state.filtered(state.recentCompleted)
        } else {
            state.filtered(state.completed)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            // Bottom 96 dp clears both FABs (56 dp + margin) above the
            // bottom nav so the last card is never hidden behind them.
            contentPadding = PaddingValues(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(VertexSpacing.xs),
        ) {
            item { HomeSearchAndFilters(state, viewModel::setQuery, viewModel::setFilter) }
            item {
                SpeedHeader(
                    state,
                    viewModel::pauseAll,
                    viewModel::resumeAll,
                    canResumeAll = paused.isNotEmpty() || waiting.isNotEmpty(),
                )
            }
            if (!state.networkStatus.isOnline) item { OfflineBanner() }

            if (active.isNotEmpty()) {
                item { VertexSectionHeader(stringResource(R.string.home_section_active)) }
                items(active, key = { "active_${it.id}" }) { d ->
                    DownloadCard(d, { viewModel.pause(d.id) }, { viewModel.resume(d.id) }, { viewModel.cancel(d.id) }, { onOpenDetails(d.id) }, onRestart = { viewModel.restart(d.id) }, onCopyLink = { viewModel.copyLink(d.url) })
                }
            }
            if (waiting.isNotEmpty()) {
                item { VertexSectionHeader(stringResource(R.string.home_section_waiting)) }
                items(waiting, key = { "waiting_${it.id}" }) { d ->
                    DownloadCard(d, { viewModel.pause(d.id) }, { viewModel.resume(d.id) }, { viewModel.cancel(d.id) }, { onOpenDetails(d.id) }, onRestart = { viewModel.restart(d.id) }, onCopyLink = { viewModel.copyLink(d.url) })
                }
            }
            if (queued.isNotEmpty()) {
                item { QueueSection(queued, viewModel::moveUp, viewModel::moveDown, viewModel::cyclePriority, viewModel::pause, viewModel::cancel, onOpenDetails) }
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
                    DownloadCard(d, {}, { viewModel.retry(d.id) }, { viewModel.cancel(d.id) }, { onOpenDetails(d.id) }, onRestart = { viewModel.restart(d.id) }, onCopyLink = { viewModel.copyLink(d.url) })
                }
            }
            if (paused.isNotEmpty()) {
                item { VertexSectionHeader(stringResource(R.string.home_section_paused)) }
                items(paused, key = { "paused_${it.id}" }) { d ->
                    DownloadCard(d, {}, { viewModel.resume(d.id) }, { viewModel.cancel(d.id) }, { onOpenDetails(d.id) }, onRestart = { viewModel.restart(d.id) }, onCopyLink = { viewModel.copyLink(d.url) })
                }
            }
            if (recent.isNotEmpty()) {
                item { VertexSectionHeader(stringResource(R.string.home_section_recent)) }
                items(recent, key = { "recent_${it.id}" }) { d ->
                    DownloadCard(d, {}, {}, {}, { onOpenDetails(d.id) }, onRestart = { viewModel.restart(d.id) }, onCopyLink = { viewModel.copyLink(d.url) })
                }
            }
            if (!state.loading && active.isEmpty() && waiting.isEmpty() && queued.isEmpty() && failed.isEmpty() && paused.isEmpty() && recent.isEmpty()) item { EmptyState(stringResource(R.string.home_empty_title), message = stringResource(R.string.home_empty_message)) }
        }
    }
}

@Composable
private fun HomeSearchAndFilters(
    state: HomeUiState,
    onQueryChange: (String) -> Unit,
    onFilterChange: (HomeFilter) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VertexSpacing.md),
        verticalArrangement = Arrangement.spacedBy(VertexSpacing.xs),
    ) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = if (state.query.isNotEmpty()) {
                { androidx.compose.material3.IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Outlined.Close, stringResource(R.string.home_clear_search)) } }
            } else null,
            placeholder = { Text(stringResource(R.string.home_search_hint)) },
            shape = MaterialTheme.shapes.large,
        )
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(VertexSpacing.xs),
        ) {
            items(HomeFilter.entries, key = { it.name }) { filter ->
                FilterChip(
                    selected = state.filter == filter,
                    onClick = { onFilterChange(filter) },
                    label = { Text(filterLabel(filter)) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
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
}

@Composable
private fun SpeedHeader(
    state: HomeUiState,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    canResumeAll: Boolean,
) {
    VertexCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VertexSpacing.md),
        contentPadding = PaddingValues(VertexSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.home_total_speed), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(TimeUtils.formatSpeed(state.totalSpeedBps), style = MaterialTheme.typography.headlineMedium)
            }
            if (state.anyActive) {
                androidx.compose.material3.FilledTonalIconButton(onClick = onPauseAll) { Icon(Icons.Outlined.Pause, stringResource(CommonR.string.action_pause_all)) }
            } else if (canResumeAll) {
                androidx.compose.material3.FilledIconButton(onClick = onResumeAll) { Icon(Icons.Outlined.PlayArrow, stringResource(CommonR.string.action_resume_all)) }
            }
        }
        Spacer(Modifier.height(VertexSpacing.xs))
        val speedGraphDesc = stringResource(R.string.home_speed_graph_desc)
        Sparkline(
            samples = state.active.flatMap { it.speedSamples.takeLast(30) }.takeLast(60).ifEmpty { List(60) { 0L } },
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = speedGraphDesc
                },
        )
        Spacer(Modifier.height(VertexSpacing.xs))
        Row(horizontalArrangement = Arrangement.spacedBy(VertexSpacing.xs)) {
            val networkLabel = when (state.networkStatus.type) {
                NetworkType.WIFI -> stringResource(R.string.net_wifi)
                NetworkType.CELLULAR -> if (state.networkStatus.isMetered) stringResource(R.string.net_mobile_data) else stringResource(R.string.net_cellular)
                NetworkType.ETHERNET -> stringResource(R.string.net_ethernet)
                else -> stringResource(R.string.net_offline)
            }
            VertexMetricPill(networkLabel, if (state.networkStatus.isOnline) stringResource(R.string.home_online) else stringResource(R.string.home_offline), Modifier.weight(1f))
            VertexMetricPill(stringResource(R.string.home_section_active), state.active.size.toString(), Modifier.weight(1f))
            if (state.freeBytes >= 0) VertexMetricPill(stringResource(R.string.home_free_label), TimeUtils.formatBytes(state.freeBytes), Modifier.weight(1.35f))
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
        Row(Modifier.padding(VertexSpacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VertexSpacing.sm)) {
            Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Text(stringResource(R.string.home_offline_banner), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}
