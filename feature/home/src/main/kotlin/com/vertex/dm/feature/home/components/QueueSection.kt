package com.vertex.dm.feature.home.components

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Pause
import com.vertex.dm.core.common.R as CommonR
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.designsystem.components.FileTypeIcon
import com.vertex.dm.core.designsystem.theme.VertexComponentSize
import com.vertex.dm.feature.home.R

private val QUEUE_ROW_HEIGHT = 96.dp

/**
 * Queue list with drag-to-reorder (long-press the drag handle) plus explicit
 * up/down buttons and a priority cycler. Reorder events swap adjacent items.
 */
@Composable
fun QueueSection(
    queued: List<Download>,
    onMoveUp: (Long) -> Unit,
    onMoveDown: (Long) -> Unit,
    onPriorityCycle: (Long, DownloadPriority) -> Unit,
    onPause: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onClick: (Long) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.home_section_queue, queued.size),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            queued.forEachIndexed { index, item ->
                ReorderableQueueRow(
                    item = item,
                    isFirst = index == 0,
                    isLast = index == queued.size - 1,
                    onMoveUp = { onMoveUp(item.id) },
                    onMoveDown = { onMoveDown(item.id) },
                    onPriorityCycle = { onPriorityCycle(item.id, item.priority) },
                    onPause = { onPause(item.id) },
                    onCancel = { onCancel(item.id) },
                    onClick = { onClick(item.id) },
                )
            }
        }
    }
}

@Composable
private fun ReorderableQueueRow(
    item: Download,
    isFirst: Boolean,
    isLast: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onPriorityCycle: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onClick: () -> Unit,
) {
    var dragOffset by remember(item.id) { mutableFloatStateOf(0f) }
    val rowHeightPx = with(LocalDensity.current) { QUEUE_ROW_HEIGHT.toPx() }

    // 1.12.9 two-line row: the old single 64 dp row held a drag handle, an
    // icon and FIVE 48 dp buttons, leaving ~0 dp for the filename on a
    // 360 dp phone (see 1.12.8 before renders — the name wrapped to
    // one-letter lines). Primary actions (pause/cancel) stay on line 1 at
    // the 48 dp target; the secondary reorder/priority actions move to a
    // 40 dp second line, so the filename finally has room. All six
    // controls keep their handlers and content descriptions.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = dragOffset }
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.DragIndicator,
                contentDescription = stringResource(R.string.queue_drag_handle),
                modifier = Modifier
                    .size(40.dp)
                    .pointerInput(item.id, isFirst, isLast) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragOffset = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                val next = dragOffset + amount.y
                                // Crossing the previous row upward.
                                if (next < -rowHeightPx * 0.7f && !isFirst) {
                                    onMoveUp()
                                    dragOffset = next + rowHeightPx
                                } else if (next > rowHeightPx * 0.7f && !isLast) {
                                    onMoveDown()
                                    dragOffset = next - rowHeightPx
                                } else {
                                    dragOffset = next.coerceIn(-rowHeightPx, rowHeightPx)
                                }
                            },
                            onDragEnd = { dragOffset = 0f },
                            onDragCancel = { dragOffset = 0f },
                        )
                    },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FileTypeIcon(category = item.category, size = 32.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.queue_position_prefix) +
                        priorityLabel(item.priority),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onPause, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Outlined.Pause,
                    contentDescription = stringResource(CommonR.string.action_pause),
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = stringResource(CommonR.string.action_cancel),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = onPriorityCycle,
                modifier = Modifier.size(VertexComponentSize.compactTouchTarget),
            ) {
                Icon(
                    Icons.Outlined.Flag,
                    contentDescription = stringResource(R.string.queue_priority),
                    modifier = Modifier.size(18.dp),
                    tint = when (item.priority) {
                        DownloadPriority.HIGH -> MaterialTheme.colorScheme.error
                        DownloadPriority.NORMAL -> MaterialTheme.colorScheme.onSurfaceVariant
                        DownloadPriority.LOW -> MaterialTheme.colorScheme.outline
                    },
                )
            }
            IconButton(
                onClick = onMoveUp,
                enabled = !isFirst,
                modifier = Modifier.size(VertexComponentSize.compactTouchTarget),
            ) {
                Icon(
                    Icons.Outlined.ArrowUpward,
                    contentDescription = stringResource(R.string.queue_move_up),
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = !isLast,
                modifier = Modifier.size(VertexComponentSize.compactTouchTarget),
            ) {
                Icon(
                    Icons.Outlined.ArrowDownward,
                    contentDescription = stringResource(R.string.queue_move_down),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun priorityLabel(priority: DownloadPriority): String = when (priority) {
    DownloadPriority.HIGH -> stringResource(R.string.priority_high)
    DownloadPriority.NORMAL -> stringResource(R.string.priority_normal)
    DownloadPriority.LOW -> stringResource(R.string.priority_low)
}
