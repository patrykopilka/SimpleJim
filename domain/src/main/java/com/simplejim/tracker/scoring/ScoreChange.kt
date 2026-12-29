package com.simplejim.tracker.scoring

import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.standards.standardNumber
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

fun Double.display(places: Int = 1): String =
    BigDecimal.valueOf(this).setScale(places, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

// An index just below a level cutoff must still read below it after formatting.
fun Double.scoreText(): String {
    val rounded = display()
    if (rounded == "0" && this > 0) return "<0.1"
    if (strengthLevel(rounded.toDouble()) == strengthLevel(this)) return rounded
    return BigDecimal.valueOf(this).setScale(2, RoundingMode.DOWN).toPlainString()
}

data class GroupReading(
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

fun ScoresOnDate.reading(group: StrengthGroup): GroupReading? =
    ratings.groups[group]?.let { GroupReading(day, it, group.lifts.mapNotNull(lifts::get)) }

fun ScoresOnDate.overallReading(): GroupReading? = ratings.overall?.let { rating ->
    GroupReading(day, rating, lifts.values.filter { it.lift !in StrengthGroup.ARMS.lifts })
}

fun FoundationalTimeline.previous(group: StrengthGroup, range: StrengthRange?): GroupReading? =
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

val Performance.loggedSet: String get() = "${standardNumber(loggedLb)} $loadUnit × $reps"

fun MatchedProgress.loadChange(): String {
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
data class ScoreChange(val summary: String, val label: String)

fun scoreChange(previous: GroupReading?, current: GroupReading?): ScoreChange? {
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
