package com.simplejim.tracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.strength.ExerciseStrengthHistory
import com.simplejim.tracker.strength.StrengthChart
import com.simplejim.tracker.strength.StrengthChartDot
import com.simplejim.tracker.strength.StrengthChartPages
import com.simplejim.tracker.strength.xFraction
import com.simplejim.tracker.strength.yFraction
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun StrengthChartBrowser(history: ExerciseStrengthHistory) {
    val pages = remember(history) { StrengthChartPages(history) }
    var page by rememberSaveable(history) { mutableIntStateOf(0) }
    val index = page.coerceIn(0, pages.lastPage)
    val chart = remember(pages, index) { pages.chart(index) }
    if (pages.lastPage == 0) {
        StrengthChartPanel(chart)
        return
    }
    StrengthChartContent(chart) {
        val format = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val first = format.format(Date(chart.observed.first().sourceSet.performedAt))
        val last = format.format(Date(chart.observed.last().sourceSet.performedAt))
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(
                "Sessions ${chart.ordinals.first} to ${chart.ordinals.last} of ${history.sessions.size}",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(if (first == last) first else "$first – $last", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val padding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            OutlinedButton(
                onClick = { page = index + 1 }, enabled = index < pages.lastPage,
                modifier = Modifier.weight(1f), contentPadding = padding,
            ) { Text("Older") }
            OutlinedButton(
                onClick = { page = index - 1 }, enabled = index > 0,
                modifier = Modifier.weight(1f), contentPadding = padding,
            ) { Text("Newer") }
        }
    }
}

@Composable
internal fun StrengthChartPanel(chart: StrengthChart) = StrengthChartContent(chart, navigation = null)

@Composable
private fun StrengthChartContent(chart: StrengthChart, navigation: (@Composable () -> Unit)?) {
    val foreground = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.onErrorContainer
    val top = if (chart.maximumKg in .01..1e7) NumberFormat.getNumberInstance().apply {
        maximumFractionDigits = 2
    }.format(chart.maximumKg) else chart.maximumKg.toString()
    val scale = if (chart.maximumKg == 0.0) "All observed loads are 0 kg."
        else if (navigation != null) "All sessions use the same scale from 0 to about $top kg."
        else "Shared scale in kg, from 0 to about $top."
    val range = if (chart.ordinals.first == chart.ordinals.last) "Session ${chart.ordinals.first}."
        else "Sessions ${chart.ordinals.first} to ${chart.ordinals.last}, oldest to newest."
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Strength chart", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (navigation == null) {
            Text(range)
            if (chart.ordinals.first != chart.ordinals.last) {
                Text("Even spacing shows session order, not time between workouts.")
            }
        } else {
            navigation()
            Text("One slot per session, oldest to newest.")
        }
        Text(scale)
        Text("Observed heaviest load")
        StrengthDots(chart, chart.observed, foreground, estimate = false)
        Text("Provisional estimated 1RM")
        if (chart.estimated.isEmpty()) {
            Text("No qualifying estimates in these sessions.")
        } else {
            StrengthDots(chart, chart.estimated, accent, estimate = true)
            Text("A blank session has no qualifying estimate.")
        }
        Text("Values, dates, and source sets are listed below.")
    }
}

@Composable
private fun StrengthDots(chart: StrengthChart, dots: List<StrengthChartDot>, ink: Color, estimate: Boolean) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val baseline = MaterialTheme.colorScheme.outline
    Canvas(Modifier.fillMaxWidth().height(72.dp).clearAndSetSemantics { }) {
        val inset = 8.dp.toPx()
        val availableX = (size.width - inset * 2).coerceAtLeast(0f)
        val availableY = size.height - inset * 2
        for (ordinal in chart.ordinals) {
            val x = inset + availableX * chart.xFraction(ordinal)
            drawLine(grid, Offset(x, inset), Offset(x, size.height - inset), strokeWidth = 1.dp.toPx())
        }
        // Both panels use identical guide positions; avoid implying a range for an all-zero history.
        val guides = if (chart.maximumKg > 0.0) listOf(0f, .5f, 1f) else listOf(1f)
        for (fraction in guides) {
            val y = inset + availableY * fraction
            drawLine(
                if (fraction == 1f) baseline else grid,
                Offset(inset, y),
                Offset(inset + availableX, y),
                strokeWidth = 1.dp.toPx(),
            )
        }
        for (dot in dots) {
            val x = inset + availableX * chart.xFraction(dot.ordinal)
            val y = inset + availableY * chart.yFraction(dot.kilograms)
            if (estimate) {
                drawLine(ink, Offset(x - 5.dp.toPx(), y), Offset(x + 5.dp.toPx(), y), strokeWidth = 3.dp.toPx())
            } else {
                drawCircle(ink, radius = 4.dp.toPx(), center = Offset(x, y))
            }
        }
    }
}
