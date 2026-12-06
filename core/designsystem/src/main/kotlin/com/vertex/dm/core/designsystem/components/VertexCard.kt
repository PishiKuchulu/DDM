package com.vertex.dm.core.designsystem.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vertex.dm.core.designsystem.theme.VertexTheme
import com.vertex.dm.core.designsystem.theme.VertexSpacing

/**
 * Vertex's restrained surface: clear grouping, low elevation and a subtle
 * outline. This keeps dense download-management screens readable without
 * turning every element into a floating pill.
 */
@Composable
fun VertexCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(VertexSpacing.sm),
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = VertexTheme.extras.elevatedSurface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}
