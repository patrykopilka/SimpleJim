package com.simplejim.tracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize

@Composable
internal fun ProgressLine(
    metric: ProgressMetric,
    window: ProgressWindow,
    current: Int,
    onOpenPoint: ((Int) -> Unit)?,
    onSelect: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ink = colors.secondary
    val star = rememberVectorPainter(Icons.Filled.Star)
    val style = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val scale = metric.scale
    val labels = remember(metric, measurer, style) {
        scale.ticks.map { value -> measurer.measure(metric.format(value), style) }
    }
    val segments = remember(metric, window) { metric.segments(window.indices) }
    val selected by rememberUpdatedState(current)
    val select by rememberUpdatedState(onSelect)
    val openPoint by rememberUpdatedState(onOpenPoint)
    val gutter = with(LocalDensity.current) { labels.maxOf { it.size.width }.toDp() + 12.dp }
    val height = with(LocalDensity.current) {
        maxOf(160.dp, (labels.first().size.height.toDp() + 4.dp) * labels.size)
    }
    // The axis labels are outside the touch target. The session arrows offer the same
    // selection without precise gestures, including for tightly packed all-time charts.
    Canvas(
        Modifier.fillMaxWidth().absolutePadding(top = 14.dp, left = gutter).height(height)
            .semantics {
                contentDescription = buildString {
                    append("${metric.label} line chart, oldest to newest, one step per session.")
                    if (onOpenPoint != null) append(" Tap a point to open the workout in the calendar.")
                    if (metric.points.size > 1) append(" Use the session buttons to read each value.")
                }
            }
            .pointerInput(metric, window) {
                detectTapGestures { tap ->
                    val plot = ProgressPlot(metric, window, size.toSize(), this)
                    val open = openPoint
                    val hit = if (open == null) null else plot.hitTest(tap, selected)
                    select(hit ?: plot.indexAt(tap.x))
                    if (hit != null) open?.invoke(hit)
                }
            }
            .pointerInput(metric, window) {
                detectHorizontalDragGestures { change, _ ->
                    val plot = ProgressPlot(metric, window, size.toSize(), this)
                    select(plot.indexAt(change.position.x))
                }
            },
    ) {
        val plot = ProgressPlot(metric, window, size, this)

        for ((index, tick) in scale.ticks.withIndex()) {
            val y = plot.y(tick)
            val label = labels[index]
            drawText(label, topLeft = Offset(-label.size.width - 4.dp.toPx(), y - label.size.height / 2f))
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        val selectedX = plot.x(current)
        drawLine(ink.copy(alpha = .35f), Offset(selectedX, plot.inset), Offset(selectedX, plot.bottom), 1.dp.toPx())

        val area = Brush.verticalGradient(listOf(ink.copy(alpha = .19f), ink.copy(alpha = .015f)))
        val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        for (segment in segments) {
            val path = Path()
            for (index in segment) {
                val point = plot.location(index)
                if (index == segment.first) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
            }
            drawPath(path, ink, style = stroke)
            path.lineTo(plot.x(segment.last), plot.bottom)
            path.lineTo(plot.x(segment.first), plot.bottom)
            path.close()
            drawPath(path, area)
            for (index in segment) {
                val radius = plot.markerRadius(index, current)
                if (radius == 0f) continue
                val position = plot.location(index)
                if (index == current) drawCircle(ink.copy(alpha = .2f), 11.dp.toPx(), position)
                if (index == metric.recordIndex) {
                    drawCircle(colors.surface, radius, position)
                    translate(position.x - radius, position.y - radius) {
                        with(star) { draw(Size(radius * 2, radius * 2), colorFilter = ColorFilter.tint(ink)) }
                    }
                } else {
                    drawCircle(ink, radius, position)
                    drawCircle(colors.surface, radius / 2, position)
                }
            }
        }
    }
}
