package com.vertex.dm.core.designsystem.theme

import androidx.compose.ui.unit.dp

/** Single spacing scale used by Vertex UI. */
object VertexSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
    val section = 28.dp
}

object VertexComponentSize {
    val minTouchTarget = 48.dp
    /**
     * Compact touch target (Material 3 IconButton default size). Used only
     * where a 48 dp row physically cannot fit every preserved control —
     * the queue row's secondary reorder/priority actions (1.12.9). Primary
     * actions (pause/cancel, filter chips) stay at 48 dp.
     */
    val compactTouchTarget = 40.dp
    val compactIcon = 40.dp
    val icon = 48.dp
    val fab = 56.dp
    val topBar = 64.dp
    val navBar = 80.dp
    val progressTrack = 4.dp
    val progressRing = 72.dp
    val border = 1.dp
}
