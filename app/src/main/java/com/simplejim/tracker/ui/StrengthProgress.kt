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
import com.simplejim.tracker.scoring.FoundationalTimeline
import com.simplejim.tracker.scoring.GroupScore
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.LiftScore
import com.simplejim.tracker.scoring.LoggedLoad
import com.simplejim.tracker.scoring.MatchedProgress
import com.simplejim.tracker.scoring.Performance
import com.simplejim.tracker.scoring.RECENT_DAYS
import com.simplejim.tracker.scoring.ScoresOnDate
import com.simplejim.tracker.scoring.StrengthGroup
import com.simplejim.tracker.scoring.StrengthLevel
import com.simplejim.tracker.scoring.loggedLoad
import com.simplejim.tracker.scoring.sameTaskAs
import com.simplejim.tracker.scoring.strengthLevel
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.standards.standardNumber
import java.math.BigDecimal
import java.math.RoundingMode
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

internal fun Double.display(places: Int = 1): String =
    BigDecimal.valueOf(this).setScale(places, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

// An index just below a level cutoff must still read below it after formatting.
internal fun Double.scoreText(): String {
    val rounded = display()
    if (rounded == "0" && this > 0) return "<0.1"
    if (strengthLevel(rounded.toDouble()) == strengthLevel(this)) return rounded
    return BigDecimal.valueOf(this).setScale(2, RoundingMode.DOWN).toPlainString()
}

internal fun LocalDate.display(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

internal data class GroupReading(
    val day: LocalDate,
    val rating: GroupScore,
    val sources: List<LiftScore>,
) {
    val value = rating.score.scoreText()
    val flags = listOfNotNull(
        "Converted".takeIf { sources.any { it.substituted } },
        "Provisional".takeIf { rating.provisional },
        "Effort unknown".takeIf { sources.any { it.effortUnknown } },
        when (sources.count { it.estimatedBenchmark }) {
            0 -> null
            sources.size -> if (sources.size == 1) "Bench-based target" else "Bench-based targets"
            else -> "Includes bench-based targets"
        },
    ).joinToString(" · ")
    val hasOlderSource get() = sources.any { it.source.day < day.minusDays(RECENT_DAYS) }
}

internal fun ScoresOnDate.reading(group: StrengthGroup): GroupReading? =
    ratings.groups[group]?.let { GroupReading(day, it, group.lifts.mapNotNull(lifts::get)) }

internal fun ScoresOnDate.overallReading(): GroupReading? = ratings.overall?.let { rating ->
    GroupReading(day, rating, lifts.values.filter { it.lift !in StrengthGroup.ARMS.lifts })
}

internal fun FoundationalTimeline.previous(group: StrengthGroup, range: StrengthRange?): GroupReading? =
    when (range) {
        null -> null
        StrengthRange.ALL_TIME -> first[group]?.let { GroupReading(it.day, it.rating, it.sources) }
        else -> past[range]?.reading(group)
    }

private val Performance.loadUnit: String get() = when (movement.loggedLoad) {
    LoggedLoad.ADDED -> "lb added"
    LoggedLoad.EACH -> "lb each"
    LoggedLoad.TOTAL -> "lb"
}

internal val Performance.loggedSet: String get() = "${standardNumber(loggedLb)} $loadUnit × $reps"

internal fun MatchedProgress.loadChange(): String {
    val start = BigDecimal.valueOf(earlier.loggedLb)
    val diff = BigDecimal.valueOf(current.loggedLb) - start
    if (diff.signum() == 0) return "Same load"
    val sign = if (diff.signum() > 0) "+" else ""
    val change = "$sign${diff.stripTrailingZeros().toPlainString()} ${current.loadUnit}"
    if (start.signum() == 0) return change
    val percent = diff.movePointRight(2).divide(start, 2, RoundingMode.HALF_UP)
    if (percent.signum() == 0) return change
    return "$change ($sign${percent.stripTrailingZeros().toPlainString()}%)"
}

/** The chart always shows both snapshots. Only compare scores built on like-for-like evidence. */
internal data class ScoreChange(val summary: String, val label: String)

internal fun scoreChange(previous: GroupReading?, current: GroupReading?): ScoreChange? {
    if (previous == null) return current?.let { ScoreChange("new", "No earlier score") }
    val earlier = "Earlier · ${previous.value}"
    if (current == null) return ScoreChange("earlier only", earlier)

    fun skip(reason: String) = ScoreChange("not compared", "$earlier · $reason")
    val prior = previous.sources.associateBy { it.lift }
    if (prior.keys != current.sources.map { it.lift }.toSet()) return skip("Different lifts")
    var updated = false
    for (now in current.sources) {
        val old = prior.getValue(now.lift)
        if (now.source.reps != old.source.reps) return skip("Different reps")
        if (now.source.confirmation != old.source.confirmation) return skip("Different review")
        if (!now.source.sameTaskAs(old.source)) return skip("Different exercise")
        if (now.conversion?.ratio != old.conversion?.ratio) return skip("Different conversion")
        if (now.expectedKg != old.expectedKg) return skip("Different benchmark")
        if (now.source.key == old.source.key) continue
        if (now.source.day <= previous.day) return skip("No new set")
        updated = true
    }
    if (!updated) return ScoreChange("carried forward", "$earlier · Same scoring sets")
    if (previous.hasOlderSource || current.hasOlderSource) return skip("Older evidence")

    val delta = current.rating.score - previous.rating.score
    if (previous.value == current.value) return ScoreChange("unchanged", "$earlier  (steady)")
    val change = when {
        kotlin.math.abs(delta) < 0.05 -> if (delta > 0) "up <0.1" else "down <0.1"
        delta > 0 -> "+${delta.display()}"
        else -> delta.display()
    }
    return ScoreChange(if (delta > 0) "higher" else "lower", "$earlier  ($change)")
}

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
