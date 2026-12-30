package com.simplejim.tracker.scoring

import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.strength.strengthExerciseKey
import java.time.LocalDate

/** Compare loggedLb directly, including zero added weight and the load per dumbbell. */
data class MatchedProgress(val earlier: Performance, val current: Performance)

/** Prepared alongside the score snapshots so changing the selected range needs only a lookup. */
fun FoundationalTimeline.matched(source: Performance, range: StrengthRange?): MatchedProgress? =
    range?.let { matchedWork[source.key]?.get(it) }

private fun Performance.exerciseKey() = strengthExerciseKey(name.replace('-', ' '))

/** Keep aliases such as sumo and conventional deadlift separate even when they share a score. */
fun Performance.sameTaskAs(other: Performance): Boolean =
    movement == other.movement && reps == other.reps && confirmation == other.confirmation &&
        (name == other.name || exerciseKey() == other.exerciseKey())

private val latestWork = compareBy<Performance>(
    { it.day }, { it.loggedLb }, { it.key.sessionId }, { it.key.exerciseIndex }, { it.key.setIndex },
)

/** The score source identifies the task. Its highest estimate can predate the latest comparable work. */
internal fun matchedWorkByRange(
    source: Performance,
    performances: List<Performance>,
    today: LocalDate,
): Map<StrengthRange, MatchedProgress> {
    val matches = performances.filter { source.sameTaskAs(it) }

    fun latestOn(day: LocalDate, through: LocalDate = day): Performance? {
        val start = day.minusDays(RECENT_DAYS)
        return matches.asSequence().filter { it.day in start..through }.maxWithOrNull(latestWork)
    }

    val current = latestOn(today, LocalDate.MAX) ?: return emptyMap()
    return buildMap {
        for (range in StrengthRange.entries) {
            // All starts at the first matching day, independently of the group's first rating.
            val cutoff = range.cutoff(today) ?: matches.minOf { it.day }
            if (current.day <= cutoff) continue
            val earlier = latestOn(cutoff) ?: continue
            put(range, MatchedProgress(earlier, current))
        }
    }
}
