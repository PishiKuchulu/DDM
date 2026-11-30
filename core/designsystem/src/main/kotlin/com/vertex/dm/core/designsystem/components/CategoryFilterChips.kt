package com.vertex.dm.core.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.vertex.dm.core.designsystem.theme.VertexSpacing

/**
 * Horizontally scrollable filter chips. Labels are pre-localized by the caller
 * so the component stays free of feature resources.
 */
@Composable
fun CategoryFilterChips(
    selected: String,
    options: List<Pair<String, String>>, // id to label
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = VertexSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(VertexSpacing.xs),
    ) {
        items(options, key = { it.first }) { (id, label) ->
            FilterChip(
                selected = selected == id,
                onClick = { onSelect(id) },
                label = { Text(label) },
            )
        }
    }
}
