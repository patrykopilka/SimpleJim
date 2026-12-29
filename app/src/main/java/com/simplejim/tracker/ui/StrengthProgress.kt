package com.simplejim.tracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.ScoreChange
import com.simplejim.tracker.scoring.StrengthGroup
import com.simplejim.tracker.scoring.StrengthLevel
import com.simplejim.tracker.standards.StrengthRange
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal val StrengthGroup.label: String get() = when (this) {
    StrengthGroup.CHEST -> "Chest"
    StrengthGroup.BACK -> "Back"
    StrengthGroup.SHOULDERS -> "Shoulders"
    StrengthGroup.ARMS -> "Arms"
    StrengthGroup.QUADS -> "Quads"
    StrengthGroup.GLUTES_HAMSTRINGS -> "Glutes and hamstrings"
}

internal val Lift.title: String get() = when (this) {
    Lift.BENCH -> "Paused Bench Press"
    Lift.PULL_UP -> "Pull Ups"
    Lift.ROW -> "Pendlay Row"
    Lift.OVERHEAD_PRESS -> "Overhead Press"
    Lift.STRICT_CURL -> "Strict Curl"
    Lift.CLOSE_GRIP_BENCH -> "Close Grip Bench Press"
    Lift.SQUAT -> "Squat"
    Lift.DEADLIFT -> "Deadlift"
}

internal val Lift.detailTitle: String get() = when (this) {
    Lift.STRICT_CURL -> "Biceps · $title"
    Lift.CLOSE_GRIP_BENCH -> "Triceps · $title"
    else -> title
}

internal val StrengthLevel.title: String get() =
    name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercaseChar() }

internal fun LocalDate.display(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProgressLegend(range: StrengthRange, today: LocalDate, hasPrior: Boolean) {
    val date = range.cutoff(today)?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
    ) {
        SeriesKey("All-time best", previous = false)
        if (hasPrior) {
            SeriesKey(date ?: "First day per group", previous = true)
        } else {
            Text(if (date == null) "No earlier scores" else "No scores on $date", style = MaterialTheme.typography.labelMedium)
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
internal fun ProgressSummary(changes: Collection<ScoreChange?>) {
    val summary = changes.filterNotNull().groupingBy { it.summary }.eachCount()
        .entries.joinToString("  ·  ") { (text, count) -> "$count $text" }
    if (summary.isNotEmpty()) {
        Text(
            summary,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ChangeLabel(change: ScoreChange) {
    Text(change.label, color = radarPreviousColor(), style = MaterialTheme.typography.labelMedium)
}
