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
import androidx.compose.runtime.remember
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

@Composable
internal fun ProgressLine(metric: ProgressMetric, window: ProgressWindow, current: Int, onSelect: (Int) -> Unit) {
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
    val showAllDots = window.indices.last - window.indices.first < 31
    val gutter = with(LocalDensity.current) { labels.maxOf { it.size.width }.toDp() + 12.dp }
    val height = with(LocalDensity.current) {
        maxOf(160.dp, (labels.first().size.height.toDp() + 4.dp) * labels.size)
    }
    // The axis labels are outside the touch target. The session arrows offer the same
    // selection without precise gestures, including for tightly packed all-time charts.
    Canvas(
        Modifier.fillMaxWidth().absolutePadding(top = 14.dp, left = gutter).height(height)
            .semantics {
                contentDescription = "${metric.label} line chart, oldest to newest, one step per session. " +
                    if (metric.points.size > 1) "Use the session buttons to read each value." else ""
            }
            .pointerInput(metric, window) {
                val inset = 12.dp.toPx()
                detectTapGestures { onSelect(window.indexAt((it.x - inset) / (size.width - inset * 2).coerceAtLeast(1f))) }
            }
            .pointerInput(metric, window) {
                val inset = 12.dp.toPx()
                detectHorizontalDragGestures { change, _ ->
                    onSelect(window.indexAt((change.position.x - inset) / (size.width - inset * 2).coerceAtLeast(1f)))
                }
            },
    ) {
        val inset = 12.dp.toPx()
        val bottom = size.height - inset
        val width = (size.width - inset * 2).coerceAtLeast(0f)
        fun x(index: Int) = inset + window.xFraction(index) * width
        fun y(value: Double) = inset + scale.yFraction(value) * (bottom - inset)
        fun location(index: Int) = Offset(x(index), y(checkNotNull(metric.points[index].value)))

        for ((index, tick) in scale.ticks.withIndex()) {
            val y = y(tick)
            val label = labels[index]
            drawText(label, topLeft = Offset(-label.size.width - 4.dp.toPx(), y - label.size.height / 2f))
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        val selectedX = x(current)
        drawLine(ink.copy(alpha = .35f), Offset(selectedX, inset), Offset(selectedX, bottom), 1.dp.toPx())

        val area = Brush.verticalGradient(listOf(ink.copy(alpha = .19f), ink.copy(alpha = .015f)))
        val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        for (segment in segments) {
            val path = Path()
            for (index in segment) {
                val point = location(index)
                if (index == segment.first) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
            }
            drawPath(path, ink, style = stroke)
            path.lineTo(x(segment.last), bottom)
            path.lineTo(x(segment.first), bottom)
            path.close()
            drawPath(path, area)
            for (index in segment) {
                val position = location(index)
                if (index == current) drawCircle(ink.copy(alpha = .2f), 11.dp.toPx(), position)
                if (index == metric.recordIndex) {
                    val radius = 10.dp.toPx()
                    drawCircle(colors.surface, radius, position)
                    translate(position.x - radius, position.y - radius) {
                        with(star) { draw(Size(radius * 2, radius * 2), colorFilter = ColorFilter.tint(ink)) }
                    }
                } else if (index == current || showAllDots || segment.first == segment.last) {
                    drawCircle(ink, (if (index == current) 6.dp else 4.dp).toPx(), position)
                    drawCircle(colors.surface, (if (index == current) 3.dp else 2.dp).toPx(), position)
                }
            }
        }
    }
}
