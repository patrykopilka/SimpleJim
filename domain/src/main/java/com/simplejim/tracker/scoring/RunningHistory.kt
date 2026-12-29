package com.simplejim.tracker.scoring

import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.DistanceUnit
import com.simplejim.tracker.standards.LifterProfile
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Effort and checking a possible typo are independent decisions. */
data class RunReview(
    val allOut: Boolean = false,
    val confirmed: Boolean = false,
    val excluded: Boolean = false,
)

class RunPerformance(
    val entry: CardioEntry,
    val day: LocalDate,
    val km: Double,
    val t5Seconds: Double,
    val review: RunReview,
    calculation: RunningLevel?,
    previousBestSeconds: Double?,
) {
    val treadmill = entry.kind == CardioKind.TREADMILL.name
    val lowConfidence = km < LOW_CONFIDENCE_BELOW_KM
    val atLeast = !review.allOut
    val ageGrade = calculation?.ageGrade
    val needsConfirmation = !review.excluded && !review.confirmed &&
        ageGrade != null && ageGrade > CONFIRM_ABOVE_AGE_GRADE
    val rating = calculation?.takeUnless { review.excluded || needsConfirmation }
    val checkImprovement = rating != null && !review.confirmed && previousBestSeconds != null &&
        fasterThanThreshold(t5Seconds, previousBestSeconds)
}

private fun fasterThanThreshold(seconds: Double, previous: Double): Boolean {
    val limit = previous * (1.0 - CHECK_IMPROVEMENT)
    // At exactly 15%, converting both times to a 5K can put them a few ulps apart.
    return seconds < limit - 4 * Math.ulp(limit)
}

data class RunningBests(val allTime: RunPerformance?, val recent: RunPerformance?)

// Compare unrounded scores. On a tie, prefer a result of at least 3 km, then known effort.
private val byScore = compareBy<RunPerformance> { requireNotNull(it.rating).score }
    .thenBy { !it.lowConfidence }
    .thenBy { it.review.allOut }
    .thenBy { it.entry.recordedAt }
    .thenBy { it.entry.id }

/** Project saved entries using today's profile and reviews. The review list includes
 * held and excluded runs, and still supplies times without an adult profile. */
class RunningHistory(
    entries: List<CardioEntry>,
    profile: LifterProfile?,
    now: Instant,
    zone: ZoneId,
    reviews: Map<String, RunReview> = emptyMap(),
) {
    val today: LocalDate = now.atZone(zone).toLocalDate()
    private val through = now.toEpochMilli()
    val nextEntryAt = entries.asSequence().map { it.recordedAt }.filter { it > through }.minOrNull()
    val runs: List<RunPerformance> = buildList {
        val athlete = profile?.adultAthlete()
        var best: Double? = null
        // The DAO returns newest first. Check improvements against earlier counted runs only.
        for (entry in entries.sortedWith(compareBy({ it.recordedAt }, { it.id }))) {
            if (entry.detailsIncomplete || entry.id.isBlank() || entry.recordedAt !in 1L..through || entry.durationSeconds <= 0) continue
            val km = entry.eligibleKm() ?: continue
            val t5 = equivalent5kSeconds(entry.durationSeconds, km)
            val day = entry.day(zone)
            val run = RunPerformance(
                entry, day, km, t5, reviews[entry.id] ?: RunReview(),
                athlete?.let { runningLevel(it, t5) }, best,
            )
            add(run)
            if (run.rating != null && (best == null || t5 < best)) best = t5
        }
    }

    fun bestAsOf(day: LocalDate = today): RunningBests {
        require(day <= today)
        val earliest = day.minusDays(RECENT_DAYS)
        // Only historical cutoffs need an upper date bound. All runs already occurred.
        val scored = runs.asSequence().filter { (day == today || it.day <= day) && it.rating != null }
        return RunningBests(
            allTime = scored.maxWithOrNull(byScore),
            recent = scored.filter { it.day >= earliest }.maxWithOrNull(byScore),
        )
    }
}

private fun CardioEntry.eligibleKm(): Double? {
    when (kind) {
        CardioKind.OUTDOOR_RUN.name -> Unit
        CardioKind.TREADMILL.name -> if ((inclineThousandths ?: 0L) < 0L) return null
        else -> return null
    }
    val unit = DistanceUnit.entries.firstOrNull { it.name == distanceUnit } ?: return null
    val amount = distanceThousandths ?: return null
    // Thousandths of a unit × mm per unit gives micrometres. Never round to whole mm or pace.
    val km = amount.toDouble() * unit.millimetersPerUnit / 1_000_000_000.0
    return km.takeIf { it in RUN_DISTANCE_KM }
}
