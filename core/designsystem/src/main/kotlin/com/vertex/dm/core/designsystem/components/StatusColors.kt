package com.vertex.dm.core.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.designsystem.theme.VertexTheme
import com.vertex.dm.core.designsystem.theme.StatusActive
import com.vertex.dm.core.designsystem.theme.StatusCompletedColor
import com.vertex.dm.core.designsystem.theme.StatusFailedColor
import com.vertex.dm.core.designsystem.theme.StatusPausedColor

/** Accent color for a download status, aligned with the Vertex palette. */
@Composable
fun statusColorFor(status: DownloadStatus): Color = when {
    status.isActive -> StatusActive
    status == DownloadStatus.COMPLETED -> StatusCompletedColor
    status == DownloadStatus.FAILED ||
        status == DownloadStatus.CORRUPTED ||
        status == DownloadStatus.EXPIRED -> StatusFailedColor
    status == DownloadStatus.PAUSED -> StatusPausedColor
    status.isWaiting -> StatusPausedColor
    else -> Color.Gray
}
