package com.simplejim.tracker.scoring

import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** All compares each group with its own first rated day. Only a dated snapshot has an overall score. */
internal data class FoundationalTimeline(
    val today: LocalDate,
    val current: ScoresOnDate,
    val past: Map<StrengthRange, ScoresOnDate>,
    val first: Map<StrengthGroup, FirstRating>,
    val nextSessionAt: Long?,
    val matchedWork: Map<SetKey, Map<StrengthRange, MatchedProgress>> = emptyMap(),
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
    fun snapshot(date: LocalDate) = log?.asOf(date) ?: ScoresOnDate(date, emptyMap(), groupScores(emptyMap()))

    // Each cutoff has its own tests, eligible sources and 90/180-day windows.
    val past = StrengthRange.entries.mapNotNull { range ->
        range.cutoff(today)?.let { range to snapshot(it) }
    }.toMap()
    val current = snapshot(today)
    val displayed = current.lifts.values + current.freshAlternatives.values
    val matchedWork = displayed.filterNot { it.stale }.associate { score ->
        val source = score.source
        source.key to matchedWorkByRange(source, log?.performances?.get(source.movement).orEmpty(), today)
    }
    return FoundationalTimeline(
        today, current, past, log?.firstRatings().orEmpty(), history.nextSessionAfter(now), matchedWork,
    )
}

private fun LifterProfile.adultAthlete(): Athlete? {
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
