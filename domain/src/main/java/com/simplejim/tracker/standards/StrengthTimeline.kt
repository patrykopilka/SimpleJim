package com.simplejim.tracker.standards

import com.simplejim.tracker.model.WorkoutSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class StrengthRange(val label: String, private val months: Long?) {
    ONE_MONTH("1 month ago", 1),
    THREE_MONTHS("3 months ago", 3),
    SIX_MONTHS("6 months ago", 6),
    ONE_YEAR("1 year ago", 12),
    FIVE_YEARS("5 years ago", 60),
    ALL_TIME("All time", null);

    fun cutoff(today: LocalDate): LocalDate? = months?.let(today::minusMonths)
}

data class StrengthTimeline(
    val current: StrengthDashboard,
    val past: Map<StrengthRange, StrengthDashboard>,
    val today: LocalDate,
    val nextSessionAt: Long?,
)

/**
 * Replay elapsed sessions by the local day recorded for each workout. Each snapshot keeps the
 * best ratings earned through that local date using the same profile as today.
 */
fun strengthTimeline(
    history: List<WorkoutSession>,
    catalog: ExerciseCatalog,
    referenceSex: String,
    lifter: LifterProfile?,
    now: Instant,
    zone: ZoneId,
): StrengthTimeline {
    val today = now.atZone(zone).toLocalDate()
    val cutoffs = StrengthRange.entries.mapNotNull { range ->
        range.cutoff(today)?.let { date -> range to date }
    }.sortedBy { it.second }
    val accumulator = DashboardAccumulator(catalog, referenceSex, lifter)
    val snapshots = mutableMapOf<StrengthRange, StrengthDashboard>()
    val firstDays = mutableMapOf<Muscle, LocalDate>()
    val through = now.toEpochMilli()
    val nextSessionAt = history.asSequence().map { it.performedAt }.filter { it > through }.minOrNull()
    val elapsed = history.filter { it.performedAt <= through }.sortedWith(compareBy({ it.day(zone) }, { it.performedAt }))
    var next = 0
    for (session in elapsed) {
        val day = session.day(zone)
        while (next < cutoffs.size && day > cutoffs[next].second) {
            snapshots[cutoffs[next++].first] = accumulator.snapshot()
        }
        // The first day starts with a valid rating in either table. Include all
        // lifts from that day, even when a different exercise leads the other table.
        accumulator.add(session) { muscle -> firstDays.getOrPut(muscle) { day } == day }
    }
    val current = accumulator.snapshot()
    for (i in next until cutoffs.size) snapshots[cutoffs[i].first] = current
    snapshots[StrengthRange.ALL_TIME] = accumulator.firstRatings()
    return StrengthTimeline(current, snapshots.toMap(), today, nextSessionAt)
}
