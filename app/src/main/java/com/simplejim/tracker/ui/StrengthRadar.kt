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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplejim.tracker.ui.theme.Design
import com.simplejim.tracker.ui.theme.LocalDesign
import kotlin.math.ceil

internal data class RadarAxis(val label: String, val level: Double?, val previous: Double? = null)

@Composable
internal fun radarPrimaryColor(): Color =
    if (LocalDesign.current != Design.Classic) MaterialTheme.colorScheme.secondary
    else if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF56E3A9) else Color(0xFF008055)

@Composable
internal fun radarPreviousColor(): Color =
    if (LocalDesign.current != Design.Classic) MaterialTheme.colorScheme.tertiary
    else if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF90BFFF) else Color(0xFF2455BE)

private fun Double.validScore() = isFinite() && this > 0.0

/** One linear scale for both dates. Bound the grid density even for exceptionally large estimates. */
internal data class RadarScale(val maximum: Double, val rings: Int) {
    fun fraction(score: Double?): Float? =
        score?.takeIf { it.validScore() }?.let { (it / maximum).toFloat() }
}

internal fun radarScale(axes: List<RadarAxis>): RadarScale {
    val peak = axes.flatMap { listOfNotNull(it.level, it.previous) }.filter { it.validScore() }
        .maxOrNull()?.coerceAtLeast(120.0) ?: 120.0
    val step = when {
        peak <= 160 -> 20.0
        peak <= 200 -> 25.0
        peak <= 400 -> 50.0
        peak <= 800 -> 100.0
        else -> return RadarScale(peak, 6)
    }
    val rings = ceil(peak / step).toInt()
    return RadarScale(rings * step, rings)
}

// A regular hexagon has half-width sqrt(3) / 2 times the distance to its top vertex.
private const val SIDE = 0.8660254f
private val directions = listOf(
    Offset(0f, -1f), Offset(SIDE, -0.5f), Offset(SIDE, 0.5f),
    Offset(0f, 1f), Offset(-SIDE, 0.5f), Offset(-SIDE, -0.5f),
)

/** Supply six groups clockwise from Chest. The adjacent group list provides the text alternative. */
@Composable
internal fun StrengthRadar(axes: List<RadarAxis>, modifier: Modifier = Modifier) {
    if (axes.size != directions.size) return
    val colors = MaterialTheme.colorScheme
    val primary = radarPrimaryColor()
    val previous = radarPreviousColor()
    val scale = radarScale(axes)
    val style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.1.sp, textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer(cacheSize = axes.size + 1)
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = if (constraints.hasBoundedWidth) maxWidth else 340.dp
        val halfWidth = with(density) { width.toPx() / 2 }
        val gap = with(density) { 8.dp.toPx() }
        val inset = with(density) { 2.dp.toPx() }
        if (halfWidth <= gap) return@BoxWithConstraints
        val labels = axes.map { axis ->
            val muted = axis.level == null && axis.previous == null
            measurer.measure(
                text = axis.label.replace(" and ", " and\n"),
                style = style.copy(color = if (muted) colors.onSurfaceVariant else colors.onSurface),
                constraints = Constraints(maxWidth = (halfWidth - gap).toInt()),
            )
        }
        val reference = measurer.measure("100", style = style.copy(color = colors.onSurfaceVariant))
        val radius = minOf(
            halfWidth * 0.76f,
            (halfWidth - inset - 2 * gap - reference.size.width) / SIDE,
            with(density) { 142.dp.toPx() },
        ).coerceAtLeast(0f)
        // Put side labels outside the sloping edges, wrapping at large font sizes.
        // The nearest corner of either label must clear the edge y = r - x / sqrt(3).
        val sides = listOf(labels[1], labels[2], labels[4], labels[5])
        val sideWidth = sides.maxOf { it.size.width }.toFloat()
        val sideHeight = sides.maxOf { it.size.height }.toFloat()
        val innerX = minOf(halfWidth - inset - sideWidth, radius * SIDE + gap)
        val sideX = innerX + sideWidth / 2
        val sideY = maxOf(radius / 2, radius - innerX / (2 * SIDE) + gap + sideHeight / 2)
        val endHeight = maxOf(labels[0].size.height, labels[3].size.height).toFloat()
        val endWidth = maxOf(labels[0].size.width, labels[3].size.width)
        val endY = if (innerX < endWidth / 2f + gap) {
            maxOf(radius, sideY + sideHeight / 2) + gap + endHeight / 2
        } else radius + gap + endHeight / 2
        val halfHeight = maxOf(endY + endHeight / 2, sideY + sideHeight / 2) + inset
        val height = with(density) { (2 * halfHeight).toDp() }

        Canvas(Modifier.size(width, height).clearAndSetSemantics { }) {
            if (radius <= 0f) return@Canvas
            val tips = directions.map { it * radius }
            val grid = colors.onSurfaceVariant.copy(alpha = 0.19f)
            val benchmark = colors.onSurfaceVariant.copy(alpha = 0.55f)
            for (tip in tips) drawLine(grid, center, center + tip, strokeWidth = 1.dp.toPx())
            val hundred = (100.0 / scale.maximum).toFloat()
            for (ring in 1..scale.rings) {
                val fraction = ring.toFloat() / scale.rings
                if (fraction != hundred) drawRing(tips, fraction, grid, 1.dp.toPx())
            }
            drawRing(tips, hundred, benchmark, 1.5.dp.toPx())
            val markX = radius * SIDE
            drawLine(benchmark, center + Offset(markX * hundred, 0f), center + Offset(markX + gap, 0f), 1.dp.toPx())
            drawText(reference, topLeft = center + Offset(markX + gap + inset, -reference.size.height / 2f))

            fun point(i: Int, score: Double?) = scale.fraction(score)?.let { center + tips[i] * it }
            val current = axes.mapIndexed { i, axis -> point(i, axis.level) }
            val past = axes.mapIndexed { i, axis -> point(i, axis.previous) }
            drawSeries(current, primary, dashed = false)
            drawSeries(past, previous, dashed = true)
            for (i in axes.indices) {
                val dot = current[i]
                val ring = past[i]
                val close = dot != null && ring != null && (dot - ring).getDistance() < 9.dp.toPx()
                if (ring != null) {
                    val r = if (close) 5.5.dp.toPx() else 4.dp.toPx()
                    drawCircle(colors.surface, r + 1.dp.toPx(), ring)
                    drawCircle(previous, r, ring, style = Stroke(width = 2.dp.toPx()))
                }
                if (dot != null) {
                    if (!close) drawCircle(colors.surface, 5.5.dp.toPx(), dot)
                    drawCircle(primary, if (close) 3.dp.toPx() else 4.dp.toPx(), dot)
                }
            }
            labels.forEachIndexed { i, label ->
                val direction = directions[i]
                val x = if (direction.x == 0f) 0f else if (direction.x > 0) sideX else -sideX
                val y = if (direction.x == 0f) direction.y * endY else direction.y * 2 * sideY
                drawText(label, topLeft = center + Offset(x - label.size.width / 2f, y - label.size.height / 2f))
            }
        }
    }
}

private fun DrawScope.drawRing(tips: List<Offset>, fraction: Float, color: Color, width: Float) {
    val polygon = Path()
    tips.forEachIndexed { index, tip ->
        val point = center + tip * fraction
        if (index == 0) polygon.moveTo(point.x, point.y) else polygon.lineTo(point.x, point.y)
    }
    polygon.close()
    drawPath(polygon, color, style = Stroke(width))
}

private fun DrawScope.drawSeries(points: List<Offset?>, color: Color, dashed: Boolean) {
    // An isolated result gets a marker only. Missing groups never become zero-length spokes.
    val path = Path()
    if (points.all { it != null }) {
        points.filterNotNull().forEachIndexed { index, point ->
            if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        path.close()
        if (!dashed) drawPath(path, color.copy(alpha = 0.16f))
    } else {
        for (i in points.indices) {
            val point = points[i] ?: continue
            val next = points[(i + 1) % points.size] ?: continue
            path.moveTo(point.x, point.y)
            path.lineTo(next.x, next.y)
        }
    }
    val pattern = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())) else null
    drawPath(
        path, color,
        style = Stroke(
            width = if (dashed) 2.dp.toPx() else 2.4.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = pattern,
        ),
    )
}
