package com.vertex.dm.feature.home.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.designsystem.components.FileTypeIcon
import com.vertex.dm.core.designsystem.components.statusColorFor
import com.vertex.dm.feature.home.R

/**
 * Compact, state-first download item with swipe-to-pause/resume, long-press
 * selection support, and protocol kind badge.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DownloadCard(
    download: Download,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    onRestart: (() -> Unit)? = null,
    onCopyLink: (() -> Unit)? = null,
    onForceStart: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val canSwipeToggle = download.isActive ||
        download.status == DownloadStatus.PAUSED ||
        download.status == DownloadStatus.QUEUED ||
        download.status.isWaiting

    if (!canSwipeToggle) {
        DownloadCardContent(
            download = download,
            onPause = onPause,
            onResume = onResume,
            onCancel = onCancel,
            onClick = onClick,
            onLongClick = onLongClick,
            selected = selected,
            onRestart = onRestart,
            onCopyLink = onCopyLink,
            onForceStart = onForceStart,
            modifier = modifier,
        )
        return
    }

    val swipeState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    if (download.isActive) onPause() else onResume()
                    false
                }
                else -> false
            }
        },
    )

    SwipeToDismissBox(
        state = swipeState,
        enableDismissFromEndToStart = false,
        modifier = modifier,
        backgroundContent = {
            val isPause = download.isActive
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        if (isPause) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = stringResource(if (isPause) CommonR.string.action_pause else CommonR.string.action_resume),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        },
        content = {
            DownloadCardContent(
                download = download,
                onPause = onPause,
                onResume = onResume,
                onCancel = onCancel,
                onClick = onClick,
                onLongClick = onLongClick,
                selected = selected,
                onRestart = onRestart,
                onCopyLink = onCopyLink,
                onForceStart = onForceStart,
            )
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadCardContent(
    download: Download,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    selected: Boolean,
    onRestart: (() -> Unit)?,
    onCopyLink: (() -> Unit)?,
    onForceStart: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val statusColor = statusColorFor(download.status)
    var menuOpen by remember { mutableStateOf(false) }
    val canCancel = download.isActive || download.status.isWaiting ||
        download.status == DownloadStatus.PAUSED ||
        download.status == DownloadStatus.QUEUED ||
        download.isFailed

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp).padding(8.dp),
                    )
                } else {
                    FileTypeIcon(category = download.category, size = 44.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        download.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(statusLabel(download.status), style = MaterialTheme.typography.labelSmall, color = statusColor)
                        kindBadgeLabel(download.kind, download.url)?.let { badge ->
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }

                when {
                    download.isActive -> IconButton(onClick = onPause) {
                        Icon(Icons.Outlined.Pause, stringResource(CommonR.string.action_pause))
                    }
                    download.isFailed -> IconButton(onClick = onResume) {
                        Icon(Icons.Outlined.Refresh, stringResource(CommonR.string.action_retry), tint = statusColor)
                    }
                    download.status == DownloadStatus.PAUSED ||
                        download.status == DownloadStatus.QUEUED ||
                        download.status.isWaiting -> IconButton(onClick = onResume) {
                        Icon(Icons.Outlined.PlayArrow, stringResource(CommonR.string.action_resume))
                    }
                }

                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, stringResource(CommonR.string.action_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        onForceStart?.let { force ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.home_action_force_start)) },
                                onClick = { menuOpen = false; force() },
                            )
                        }
                        if (canCancel) {
                            DropdownMenuItem(
                                text = { Text(stringResource(CommonR.string.action_cancel)) },
                                onClick = { menuOpen = false; onCancel() },
                            )
                        }
                        onRestart?.let { restart ->
                            DropdownMenuItem(
                                text = { Text(stringResource(CommonR.string.action_restart)) },
                                onClick = { menuOpen = false; restart() },
                            )
                        }
                        onCopyLink?.let { copy ->
                            DropdownMenuItem(
                                text = { Text(stringResource(CommonR.string.action_copy_link)) },
                                onClick = { menuOpen = false; copy() },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { download.fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                color = statusColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when {
                        download.totalBytes > 0 -> "${TimeUtils.formatBytes(download.downloadedBytes)} / ${TimeUtils.formatBytes(download.totalBytes)}"
                        download.downloadedBytes > 0 -> TimeUtils.formatBytes(download.downloadedBytes)
                        else -> "—"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                if (download.isActive && download.speedBps > 0) {
                    Text(TimeUtils.formatSpeed(download.speedBps), style = MaterialTheme.typography.labelSmall, color = statusColor)
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (download.isActive && download.etaSeconds > 0) {
                        stringResource(R.string.card_eta, TimeUtils.formatEta(download.etaSeconds))
                    } else {
                        "${(download.fraction * 100).toInt()}%"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (download.isFailed && download.lastError != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                    Text(
                        download.lastError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun kindBadgeLabel(kind: DownloadKind, url: String): String? = when (kind) {
    DownloadKind.HLS -> "HLS"
    DownloadKind.DASH -> "DASH"
    DownloadKind.TORRENT -> "TORRENT"
    DownloadKind.DIRECT -> when {
        url.startsWith("ftps://", ignoreCase = true) -> "FTPS"
        url.startsWith("ftp://", ignoreCase = true) -> "FTP"
        else -> null
    }
}

@Composable
private fun statusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> stringResource(CommonR.string.status_queued)
    DownloadStatus.PREPARING -> stringResource(CommonR.string.status_preparing)
    DownloadStatus.DOWNLOADING -> stringResource(CommonR.string.status_downloading)
    DownloadStatus.PAUSED -> stringResource(CommonR.string.status_paused)
    DownloadStatus.WAITING_FOR_NETWORK -> stringResource(CommonR.string.status_waiting_network)
    DownloadStatus.WAITING_FOR_WIFI -> stringResource(CommonR.string.status_waiting_wifi)
    DownloadStatus.WAITING_FOR_STORAGE -> stringResource(CommonR.string.status_waiting_storage)
    DownloadStatus.WAITING_FOR_BATTERY -> stringResource(CommonR.string.status_waiting_battery)
    DownloadStatus.WAITING_FOR_SCHEDULE -> stringResource(CommonR.string.status_waiting_schedule)
    DownloadStatus.COMPLETED -> stringResource(CommonR.string.status_completed)
    DownloadStatus.FAILED -> stringResource(CommonR.string.status_failed)
    DownloadStatus.CANCELED -> stringResource(CommonR.string.status_canceled)
    DownloadStatus.CORRUPTED -> stringResource(CommonR.string.status_corrupted)
    DownloadStatus.EXPIRED -> stringResource(CommonR.string.status_expired)
}
