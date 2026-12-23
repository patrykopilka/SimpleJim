package com.simplejim.tracker.scoring

import com.simplejim.tracker.cardio.DistanceUnit

// Cooper (1968), doi:10.1001/jama.1968.03140030033008, p. 203, Table 1.
// Restrict this preview to the tabulated distances and whole-number input range.
internal val VO2_INPUT_RANGE = 25.0..60.0
private val fieldMiles = 1.0..2.0
private const val FIELD_SECONDS = 12L * 60
private const val INTERCEPT_MILES = 0.3138
private const val MILES_PER_VO2 = 0.0278
private val kmPerMile = DistanceUnit.MILE.millimetersPerUnit / 1_000_000.0

/** A scenario for comparison only. It cannot become a best or a saved activity. */
internal class Vo2Projection(
    val vo2Max: Double,
    val t5Seconds: Double,
    val running: RunningLevel,
    recentStrength: GroupScore?,
    val run: RunPerformance? = null,
) {
    val athlete = athleteRating(recentStrength, running.score, lowConfidence = true)
}

internal fun projectVo2(athlete: Athlete, vo2Max: Double, recentStrength: GroupScore?): Vo2Projection? {
    if (vo2Max !in VO2_INPUT_RANGE) return null
    val km = (INTERCEPT_MILES + MILES_PER_VO2 * vo2Max) * kmPerMile
    val t5 = equivalent5kSeconds(FIELD_SECONDS, km)
    return Vo2Projection(vo2Max, t5, runningLevel(athlete, t5) ?: return null, recentStrength)
}

internal fun RunningHistory.latestVo2Run(recentStrength: GroupScore?): Vo2Projection? {
    val earliest = today.minusDays(RECENT_DAYS)
    val run = runs.lastOrNull {
        it.day >= earliest && it.rating != null && it.review.allOut && !it.treadmill &&
            it.entry.durationSeconds == FIELD_SECONDS && it.km / kmPerMile in fieldMiles
    } ?: return null
    val estimate = (run.km / kmPerMile - INTERCEPT_MILES) / MILES_PER_VO2
    // This run already supplies a 5K equivalent. Never give it a second contribution.
    return Vo2Projection(estimate, run.t5Seconds, requireNotNull(run.rating), recentStrength, run)
}
