package com.simplejim.tracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.standards.LiftRating
import com.simplejim.tracker.standards.MuscleEstimate
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.standards.standardNumber
import java.text.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProgressLegend(range: StrengthRange, today: LocalDate, hasPrior: Boolean) {
    val date = range.cutoff(today)?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
    ) {
        SeriesKey("Current", previous = false)
        if (hasPrior) {
            SeriesKey(date ?: "First day per group", previous = true)
        } else {
            Text("No ratings by $date", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun SeriesKey(label: String, previous: Boolean) {
    val color = if (previous) radarPreviousColor() else radarPrimaryColor()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(26.dp, 12.dp)) {
            val width = 2.dp.toPx()
            val left = Offset(0f, center.y)
            val right = Offset(size.width, center.y)
            if (previous) {
                drawLine(color, left, left + Offset(6.dp.toPx(), 0f), width)
                drawLine(color, right, right - Offset(6.dp.toPx(), 0f), width)
                drawCircle(color, 3.5.dp.toPx(), style = Stroke(width))
            } else {
                drawLine(color, left, right, width)
                drawCircle(color, 4.dp.toPx())
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@Composable
internal fun ProgressSummary(axes: List<RadarAxis>, hasPrior: Boolean) {
    val summary = if (hasPrior) {
        val changes = axes.mapNotNull { axis -> axis.previous?.let { axis.level?.compareTo(it) } }
        val counts = listOf(
            changes.count { it > 0 } to "higher",
            changes.count { it == 0 } to "unchanged",
            changes.count { it < 0 } to "lower",
            axes.count { it.level != null && it.previous == null } to "new",
        ).filter { it.first > 0 }
        if (counts.size == 1) {
            val (count, change) = counts.single()
            val groups = if (count == 1) "1 group" else "$count groups"
            if (change == "unchanged") "$groups unchanged" else "$groups rated $change"
        } else {
            counts.joinToString("   ·   ") { (count, label) -> "$count $label" }
        }
    } else {
        "Only your current levels are shown"
    }
    Text(
        summary,
        Modifier.padding(top = 5.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun ScoreChange(previous: MuscleEstimate?, estimate: MuscleEstimate) {
    val style = MaterialTheme.typography.labelMedium
    val color = radarPreviousColor()
    if (previous == null) {
        Text("No earlier rating", style = style, color = color)
        return
    }
    val before = standardNumber(previous.score)
    val current = standardNumber(estimate.score)
    val delta = estimate.score - previous.score
    val amount = standardNumber(kotlin.math.abs(delta))
    val (change, spoken) = when {
        delta > 0 -> "+$amount" to "up $amount"
        delta < 0 -> "-$amount" to "down $amount"
        else -> "unchanged" to "unchanged"
    }
    Text(
        "$before → $current  ($change)",
        Modifier.semantics { stateDescription = "Previously $before, now $current, $spoken" },
        style = style, color = color,
    )
}

@Composable
internal fun PreviousLifts(range: StrengthRange, estimate: MuscleEstimate) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val blue = radarPreviousColor()
    Surface(Modifier.widthIn(max = 570.dp).fillMaxWidth(), color = blue.copy(alpha = 0.08f)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val label = if (range == StrengthRange.ALL_TIME) "First rated day" else range.label
            Text("$label  ·  ${estimate.band}  ·  ${standardNumber(estimate.score)}/5", style = type.titleSmall, color = blue)
            val ratings = listOfNotNull(
                estimate.weight?.let { "Weight" to it },
                estimate.age?.let { "Age" to it },
                estimate.overall?.let { "Overall" to it },
            )
            // Both tables often point to exactly the same set. Show its date and load once.
            val bySet = ratings.groupBy { (_, lift) -> lift.setDescription() }
            for ((description, sources) in bySet) {
                Text(description, style = type.bodyMedium)
                Text(
                    sources.joinToString("  ·  ") { (name, lift) -> "$name ${lift.level}/5" },
                    style = type.bodySmall, color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

private fun LiftRating.setDescription(): String {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(performedAt))
    return "$exercise  ·  ${performance()}  ·  $date"
}
