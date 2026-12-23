package com.simplejim.tracker.scoring

import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Current and past use all-time records at their respective dates. Recent is
 * independent. The All comparison uses each group's first rated day. */
internal data class FoundationalTimeline(
    val today: LocalDate,
    val current: ScoresOnDate,
    val recent: ScoresOnDate,
    val past: Map<StrengthRange, ScoresOnDate>,
    val first: Map<StrengthGroup, FirstRating>,
    val nextSessionAt: Long?,
    val matchedWork: Map<SetKey, Map<StrengthRange, MatchedProgress>>,
)

internal fun foundationalTimeline(
    history: List<WorkoutSession>,
    lifter: LifterProfile?,
    confirmations: Map<SetKey, Confirmation>,
    now: Instant,
    zone: ZoneId,
    legacyBenchSessionIds: Set<Long> = emptySet(),
): FoundationalTimeline {
    val today = now.atZone(zone).toLocalDate()
    val log = lifter?.adultAthlete()?.let {
        FoundationalHistory(history, it, now, zone, confirmations, legacyBenchSessionIds)
    }
    fun empty(date: LocalDate) = ScoresOnDate(date, emptyMap(), groupScores(emptyMap()))

    val bests = log?.bestAsOf() ?: empty(today).let { StrengthBests(it, it) }
    val past = StrengthRange.entries.mapNotNull { range ->
        range.cutoff(today)?.let { date -> range to (log?.asOf(date) ?: empty(date)) }
    }.toMap()
    // Compare recent work even when an older, different set wins the all-time record.
    val matchedWork = bests.recent.lifts.values.associate { score ->
        score.source.key to log?.matchedWork(score.source).orEmpty()
    }
    return FoundationalTimeline(
        today, bests.allTime, bests.recent, past, log?.firstRatings().orEmpty(),
        history.nextSessionAfter(now), matchedWork,
    )
}

internal fun LifterProfile.adultAthlete(): Athlete? {
    if (age < 18 || weightUnit !in listOf("lb", "kg")) return null
    val reference = when (sex) {
        "M" -> Sex.MALE
        "F" -> Sex.FEMALE
        else -> return null
    }
    val kg = weightIn("kg").toDouble()
    return if (kg.isFinite() && kg > 0.0) Athlete(reference, age, kg) else null
}

internal fun List<WorkoutSession>.nextSessionAfter(now: Instant): Long? {
    val through = now.toEpochMilli()
    return asSequence().map { it.performedAt }.filter { it > through }.minOrNull()
}

// Local days can be shorter or longer than 24 hours.
internal fun nextRefreshAt(now: Instant, zone: ZoneId, nextSessionAt: Long?): Long {
    val tomorrow = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone)
    return minOf(tomorrow.toInstant().toEpochMilli(), nextSessionAt ?: Long.MAX_VALUE)
}
