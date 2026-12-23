package com.simplejim.tracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

internal data class RadarAxis(val label: String, val level: Double?, val previous: Double? = null)

@Composable
internal fun radarPrimaryColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF56E3A9) else Color(0xFF008055)

@Composable
internal fun radarPreviousColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF90BFFF) else Color(0xFF2455BE)

private val directions = List(10) { index ->
    val angle = index * 2 * PI / 10
    Offset(sin(angle).toFloat(), -cos(angle).toFloat())
}

/** Supply all ten axes clockwise from the top. The accompanying list provides the text alternative. */
@Composable
internal fun StrengthRadar(axes: List<RadarAxis>, modifier: Modifier = Modifier) {
    if (axes.size != directions.size) return
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val primary = radarPrimaryColor()
    val previous = radarPreviousColor()
    val grid = colors.onSurfaceVariant.copy(alpha = if (dark) 0.22f else 0.18f)
    val style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.1.sp)
    val measurer = rememberTextMeasurer(cacheSize = axes.size)
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = if (constraints.hasBoundedWidth) maxWidth else 340.dp
        val halfWidth = with(density) { width.toPx() / 2 }
        val gap = with(density) { 8.dp.toPx() }
        val inset = with(density) { 2.dp.toPx() }
        if (halfWidth <= gap) return@BoxWithConstraints
        val labels = axes.map { axis ->
            measurer.measure(
                text = axis.label,
                style = style.copy(
                    color = if (axis.level == null && axis.previous == null) colors.onSurfaceVariant else colors.onSurface,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = (halfWidth - gap).toInt()),
            )
        }
        // The four side labels set the radius. Stagger the diagonal and end labels
        // vertically so larger fonts never collide with the next row of names.
        val side = directions[2]
        val diagonal = directions[1]
        val sideWidth = listOf(2, 3, 7, 8).maxOf { labels[it].size.width }
        val line = labels.maxOf { it.size.height }.toFloat()
        val availableY = constraints.maxHeight / 2f - inset - gap - line
        val radius = minOf(
            (halfWidth - inset - gap - sideWidth) / side.x,
            availableY,
            (availableY - line - inset) / abs(diagonal.y),
        ).coerceIn(0f, with(density) { 142.dp.toPx() })
        val sideY = maxOf(abs(side.y) * radius, line / 2 + inset)
        val diagonalY = maxOf(abs(diagonal.y) * radius + gap + line / 2, sideY + line + inset)
        val endY = maxOf(radius + gap + line / 2, diagonalY + line + inset)
        val height = with(density) { (2 * (endY + line / 2 + inset)).toDp() }

        Canvas(Modifier.size(width, height).clearAndSetSemantics { }) {
            if (radius > 0f) drawRadar(axes, radius, grid, primary, previous, colors.surface)
            labels.forEachIndexed { i, label ->
                val direction = directions[i]
                val half = label.size.width / 2f
                val position = when (i) {
                    0, 5 -> Offset(0f, endY)
                    2, 3, 7, 8 -> Offset(side.x * radius + gap + half, sideY)
                    else -> Offset(
                        (diagonal.x * radius + half * 0.7f).coerceIn(half + inset, halfWidth - half - inset),
                        diagonalY,
                    )
                }
                val x = center.x + direction.x.sign * position.x - half
                val y = center.y + direction.y.sign * position.y - label.size.height / 2f
                drawText(label, topLeft = Offset(x, y))
            }
        }
    }
}

private fun DrawScope.drawRadar(
    axes: List<RadarAxis>,
    radius: Float,
    grid: Color,
    primary: Color,
    previous: Color,
    surface: Color,
) {
    val tips = directions.map { it * radius }
    for (tip in tips) drawLine(grid, center, center + tip, strokeWidth = 0.9.dp.toPx())
    for (ring in 1..5) {
        val polygon = Path()
        tips.forEachIndexed { index, tip ->
            val point = center + tip * (ring / 5f)
            if (index == 0) polygon.moveTo(point.x, point.y) else polygon.lineTo(point.x, point.y)
        }
        polygon.close()
        drawPath(polygon, grid, style = Stroke(if (ring == 5) 1.5.dp.toPx() else 1.dp.toPx()))
    }

    fun point(index: Int, score: Double?): Offset? {
        if (score == null || score !in 0.0..5.0) return null
        // Keep zero visible on its own spoke, inside the first half-step at 10%.
        return center + tips[index] * (if (score == 0.0) 0.06f else score.toFloat() / 5f)
    }
    val current = axes.mapIndexed { i, axis -> point(i, axis.level) }
    val past = axes.mapIndexed { i, axis -> point(i, axis.previous) }
    drawSeries(current, primary, dashed = false)
    drawSeries(past, previous, dashed = true)

    // Cap the halos for adjacent spokes, and again for two nearby marks on one spoke.
    // Equal scores share a single marker with a solid dot inside the historical ring.
    for (i in axes.indices) {
        val dot = current[i]
        val ring = past[i]
        val limit = if (dot != null && ring != null && dot != ring) {
            (dot - ring).getDistance() * 0.47f
        } else Float.POSITIVE_INFINITY
        if (dot != null && dot != ring) {
            val halo = minOf(5.dp.toPx(), (dot - center).getDistance() * 0.29f, limit)
            drawCircle(surface, halo, dot)
            drawCircle(primary, halo * 0.72f, dot)
        }
        if (ring != null) {
            val size = if (ring == dot) 6.5.dp else 5.5.dp
            val halo = minOf(size.toPx(), (ring - center).getDistance() * 0.29f, limit)
            drawCircle(surface, halo, ring)
            drawCircle(previous, halo * 0.75f, ring, style = Stroke(width = halo * 0.32f))
            if (ring == dot) drawCircle(primary, halo * 0.43f, ring)
        }
    }
}

private fun DrawScope.drawSeries(points: List<Offset?>, color: Color, dashed: Boolean) {
    val count = points.count { it != null }
    if (count == 0) return
    val sparse = count < 3
    val fill = if (dashed) null else Path()
    val stroke = Path()
    for (i in points.indices) {
        val point = points[i] ?: continue
        val next = points[(i + 1) % points.size]
        val previous = points[(i + points.lastIndex) % points.size]
        if (sparse || (previous == null && next == null)) {
            stroke.moveTo(center.x, center.y)
            stroke.lineTo(point.x, point.y)
        } else if (next != null) {
            // Only neighboring observations enclose a sector. Missing axes stay completely clear.
            if (fill != null) {
                fill.moveTo(center.x, center.y)
                fill.lineTo(point.x, point.y)
                fill.lineTo(next.x, next.y)
                fill.close()
            }
            stroke.moveTo(point.x, point.y)
            stroke.lineTo(next.x, next.y)
        }
    }
    if (fill != null) drawPath(fill, color.copy(alpha = 0.2f))
    val pattern = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())) else null
    drawPath(
        stroke, color,
        style = Stroke(
            width = if (dashed) 2.dp.toPx() else 2.4.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = pattern,
        ),
    )
}
