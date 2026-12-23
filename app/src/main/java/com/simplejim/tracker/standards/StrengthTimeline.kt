package com.simplejim.tracker.standards

import com.simplejim.tracker.data.WorkoutSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class StrengthRange(val label: String, private val months: Long?) {
    ONE_MONTH("1 month ago", 1),
    THREE_MONTHS("3 months ago", 3),
    SIX_MONTHS("6 months ago", 6),
    ONE_YEAR("1 year ago", 12),
    FIVE_YEARS("5 years ago", 60),
    ALL_TIME("All time", null);

    fun cutoff(today: LocalDate): LocalDate? = months?.let(today::minusMonths)
}

internal data class StrengthTimeline(
    val current: StrengthDashboard,
    val past: Map<StrengthRange, StrengthDashboard>,
    val today: LocalDate,
    val nextSessionAt: Long?,
)

/**
 * Replay completed sessions once in performance order. Each snapshot keeps the
 * best ratings earned through that local date using the same profile as today.
 */
internal fun strengthTimeline(
    history: List<WorkoutSession>,
    catalog: ExerciseCatalog,
    referenceSex: String,
    lifter: LifterProfile?,
    now: Instant,
    zone: ZoneId,
): StrengthTimeline {
    val today = now.atZone(zone).toLocalDate()
    val cutoffs = StrengthRange.entries.mapNotNull { range ->
        range.cutoff(today)?.let { date -> range to date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    }.sortedBy { it.second }
    val accumulator = DashboardAccumulator(catalog, referenceSex, lifter)
    val snapshots = mutableMapOf<StrengthRange, StrengthDashboard>()
    val firstDays = mutableMapOf<Muscle, LocalDate>()
    val through = now.toEpochMilli()
    var nextSessionAt: Long? = null
    var next = 0
    for (session in history.sortedBy { it.performedAt }) {
        if (session.performedAt > through) {
            nextSessionAt = session.performedAt
            break
        }
        while (next < cutoffs.size && session.performedAt >= cutoffs[next].second) {
            snapshots[cutoffs[next++].first] = accumulator.snapshot()
        }
        val day = Instant.ofEpochMilli(session.performedAt).atZone(zone).toLocalDate()
        // The first day starts with a valid rating in either table. Include all
        // lifts from that day, even when a different exercise leads the other table.
        accumulator.add(session) { muscle -> firstDays.getOrPut(muscle) { day } == day }
    }
    val current = accumulator.snapshot()
    for (i in next until cutoffs.size) snapshots[cutoffs[i].first] = current
    snapshots[StrengthRange.ALL_TIME] = accumulator.firstRatings()
    return StrengthTimeline(current, snapshots.toMap(), today, nextSessionAt)
}
