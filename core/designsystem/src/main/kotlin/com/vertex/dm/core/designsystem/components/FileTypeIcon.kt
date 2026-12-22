package com.vertex.dm.core.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.designsystem.theme.CategoryApk
import com.vertex.dm.core.designsystem.theme.CategoryArchive
import com.vertex.dm.core.designsystem.theme.CategoryDocument
import com.vertex.dm.core.designsystem.theme.CategoryImage
import com.vertex.dm.core.designsystem.theme.CategoryMusic
import com.vertex.dm.core.designsystem.theme.CategoryOther
import com.vertex.dm.core.designsystem.theme.VertexComponentSize
import com.vertex.dm.core.designsystem.theme.CategoryVideo

/** Icon for a download category. */
fun categoryIcon(category: DownloadCategory): ImageVector = when (category) {
    DownloadCategory.VIDEO -> Icons.Outlined.Movie
    DownloadCategory.MUSIC -> Icons.Outlined.AudioFile
    DownloadCategory.IMAGE -> Icons.Outlined.Image
    DownloadCategory.DOCUMENT -> Icons.Outlined.Description
    DownloadCategory.ARCHIVE -> Icons.Outlined.Archive
    DownloadCategory.APK -> Icons.Outlined.Android
    DownloadCategory.OTHER -> Icons.Outlined.InsertDriveFile
}

/** Accent color for a download category. */
@Composable
fun categoryColor(category: DownloadCategory): Color = when (category) {
    DownloadCategory.VIDEO -> CategoryVideo
    DownloadCategory.MUSIC -> CategoryMusic
    DownloadCategory.IMAGE -> CategoryImage
    DownloadCategory.DOCUMENT -> CategoryDocument
    DownloadCategory.ARCHIVE -> CategoryArchive
    DownloadCategory.APK -> CategoryApk
    DownloadCategory.OTHER -> CategoryOther
}

/**
 * Circular, tinted file-type badge used in lists and cards.
 */
@Composable
fun FileTypeIcon(
    category: DownloadCategory,
    modifier: Modifier = Modifier,
    size: Dp = VertexComponentSize.icon,
) {
    val color = categoryColor(category)
    Box(
        modifier = modifier
            .size(size)
            .background(color.copy(alpha = 0.12f), MaterialTheme.shapes.medium)
            .border(1.dp, color.copy(alpha = 0.20f), MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = categoryIcon(category),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}
