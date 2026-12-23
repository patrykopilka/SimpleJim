package com.simplejim.tracker.scoring

import com.simplejim.tracker.standards.StrengthRange

internal data class AthleteRating(val score: Double, val provisional: Boolean) {
    val level get() = strengthLevel(score)
}

internal fun athleteRating(strength: GroupScore?, running: Double?, lowConfidence: Boolean): AthleteRating? {
    if (strength == null || !strength.score.isFinite() || strength.score <= 0.0) return null
    if (running == null || !running.isFinite() || running <= 0.0) return null
    return AthleteRating(
        geometricMean(listOf(strength.score, running)),
        provisional = strength.provisional || lowConfidence,
    )
}

/** Keep both inputs even when one is missing, so Home can explain what to log next. */
internal class AthleteResult(strength: ScoresOnDate, val run: RunPerformance?) {
    val overallStrength = strength.ratings.overall
    val rating = athleteRating(overallStrength, run?.rating?.score, run?.lowConfidence == true)
}

/** The dated comparisons use bests through that day. "All" has no shared earlier date. */
internal class AthleteTimeline(strength: FoundationalTimeline, running: RunningHistory) {
    init {
        require(strength.today == running.today)
    }

    private val bests = running.bestAsOf()
    val allTime = AthleteResult(strength.current, bests.allTime)
    val recent = AthleteResult(strength.recent, bests.recent)
    val past: Map<StrengthRange, AthleteResult> = strength.past.mapValues { (_, snapshot) ->
        AthleteResult(snapshot, running.bestAsOf(snapshot.day).allTime)
    }
    val nextActivityAt = listOfNotNull(strength.nextSessionAt, running.nextEntryAt).minOrNull()
}
