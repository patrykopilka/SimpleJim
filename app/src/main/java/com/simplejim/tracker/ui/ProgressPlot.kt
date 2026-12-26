package com.simplejim.tracker.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/** Drawing and touch coordinates both start inside the axis label gutter. */
internal class ProgressPlot(
    private val metric: ProgressMetric,
    private val window: ProgressWindow,
    size: Size,
    private val density: Density,
) {
    val inset = with(density) { 12.dp.toPx() }
    val bottom = size.height - inset
    private val width = (size.width - inset * 2).coerceAtLeast(0f)
    private val showAllDots = window.indices.last - window.indices.first < 31

    fun x(index: Int) = inset + window.xFraction(index) * width
    fun y(value: Double) = inset + metric.scale.yFraction(value) * (bottom - inset)
    fun location(index: Int) = Offset(x(index), y(checkNotNull(metric.points[index].value)))
    fun indexAt(x: Float) = window.indexAt((x - inset) / width.coerceAtLeast(1f))

    private fun gap(index: Int) = index !in window.indices || metric.points[index].value == null

    fun markerRadius(index: Int, current: Int): Float = with(density) {
        when {
            index == metric.recordIndex -> 10.dp.toPx()
            index == current -> 6.dp.toPx()
            showAllDots || (gap(index - 1) && gap(index + 1)) -> 4.dp.toPx()
            else -> 0f
        }
    }

    fun hitTest(tap: Offset, current: Int): Int? {
        if (gap(indexAt(tap.x))) return null
        val tolerance = with(density) { 20.dp.toPx() }
        val denseTolerance = with(density) { 6.dp.toPx() }
        var nearest: Int? = null
        var bestDistance = Float.POSITIVE_INFINITY
        var insideMarker = false
        for (index in indexAt(tap.x - tolerance)..indexAt(tap.x + tolerance)) {
            if (gap(index)) continue
            val radius = markerRadius(index, current)
            val limit = if (radius == 0f) denseTolerance else tolerance
            val distance = (location(index) - tap).getDistanceSquared()
            if (distance > limit * limit) continue
            // A tap directly on the star or a dot wins over a nearby unmarked vertex.
            val direct = radius > 0f && distance <= radius * radius
            if ((direct && !insideMarker) || (direct == insideMarker && distance < bestDistance)) {
                nearest = index
                bestDistance = distance
                insideMarker = direct
            }
        }
        return nearest
    }
}
