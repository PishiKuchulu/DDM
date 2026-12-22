package com.vertex.dm.core.designsystem.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Minimal canvas sparkline for live speed visualization. Accepts recent samples
 * (oldest first) and renders a smooth polyline with a soft gradient fill.
 */
@Composable
fun Sparkline(
    samples: List<Long>,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
    fill: Boolean = true,
    contentDescription: String? = null,
) {
    val fillColor = color.copy(alpha = 0.18f)
    val a11yDescription = contentDescription ?: if (samples.isEmpty()) {
        "Download speed graph: no data"
    } else {
        "Download speed graph: latest ${samples.last()} bytes per second"
    }
    Canvas(modifier = modifier.semantics { this.contentDescription = a11yDescription }) {
        if (samples.size < 2) return@Canvas
        val max = samples.max().coerceAtLeast(1L).toFloat()
        val stepX = size.width / (samples.size - 1)
        val points = samples.mapIndexed { index, value ->
            val fraction = (value.toFloat() / max).coerceIn(0f, 1f)
            Offset(x = index * stepX, y = size.height - fraction * size.height * 0.9f)
        }
        val linePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val curr = points[i]
                val midX = (prev.x + curr.x) / 2f
                cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
            }
        }
        if (fill) {
            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(points.last().x, size.height)
                lineTo(points.first().x, size.height)
                close()
            }
            drawPath(fillPath, fillColor)
        }
        drawPath(
            linePath,
            color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}
