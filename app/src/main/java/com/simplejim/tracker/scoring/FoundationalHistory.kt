package com.simplejim.tracker.scoring

import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.strength.EnteredLoad
import com.simplejim.tracker.strength.LoadUnit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class Performance(
    val key: SetKey,
    val name: String,
    val day: LocalDate,
    val movement: Movement,
    val maxKg: Double,
    val loggedLb: Double,
    val reps: Int,
    val confirmation: Confirmation,
)

internal data class Conversion(val ratio: Double, val confirmedPairs: Int)

/** One source set per lift. A score of 100 is the modeled median for a comparable
 * drug-tested raw competitor. Neither a score nor a level represents a percentile. */
internal data class LiftScore(
    val lift: Lift,
    val source: Performance,
    val expectedKg: Double,
    val maxKg: Double,
    val conversion: Conversion?,
    val usesCurrentProfileForPastSet: Boolean,
) {
    val score = maxKg / expectedKg * 100
    val level get() = strengthLevel(score)
    val substituted get() = conversion != null
    val estimatedBenchmark get() = lift.hasEstimatedBenchmark
    val atLeast get() = !source.confirmation.testedToFailure
    val lowConfidence get() = source.reps > SHORT_SET_MAX_REPS || atLeast
}

internal data class ScoresOnDate(
    val day: LocalDate,
    val lifts: Map<Lift, LiftScore>,
    val ratings: GroupScores,
)

/** Independent all-time and recent per-lift records through the same local date. */
internal data class StrengthBests(val allTime: ScoresOnDate, val recent: ScoresOnDate)

internal data class FirstRating(
    val day: LocalDate,
    val rating: GroupScore,
    val sources: List<LiftScore>,
)

internal const val SHORT_SET_MAX_REPS = 5
private const val SHORT_SET_TOLERANCE = 0.05
internal const val RECENT_DAYS = 90L

/**
 * Pure projection of completed sessions. Use the current profile consistently for every
 * comparison. No historical weigh-ins or confirmations are inferred from the workout log.
 * [now] also excludes workouts later on the current day.
 */
internal class FoundationalHistory(
    history: List<WorkoutSession>,
    private val athlete: Athlete,
    now: Instant,
    zone: ZoneId,
    confirmations: Map<SetKey, Confirmation> = emptyMap(),
    legacyBenchSessionIds: Set<Long> = emptySet(),
) {
    val today: LocalDate = now.atZone(zone).toLocalDate()
    private val performances = readPerformances(history, now, zone, athlete, confirmations, legacyBenchSessionIds)
        .groupBy { it.movement }
    private val tests = performances.mapValues { (_, sets) ->
        sets.filter { it.confirmation.standardMet == true && it.confirmation.testedToFailure }
            .map { TestedMax(it.day, it.maxKg, it.reps) }
    }

    // A workout belongs to one day. Direct winners can be reused at every cutoff,
    // while stand-ins need the calibration available on the requested date.
    private val direct = Lift.entries.associateWith { lift ->
        candidates(lift, lift, LocalDate.MIN..today).workoutWinners()
    }

    /** Best eligible performances through this date, with no expiry. */
    fun asOf(day: LocalDate = today): ScoresOnDate = snapshot(LocalDate.MIN..day)

    /** Select direct lifts and eligible stand-ins independently in each window. */
    fun bestAsOf(day: LocalDate = today) = StrengthBests(
        allTime = asOf(day),
        recent = snapshot(day.minusDays(RECENT_DAYS)..day),
    )

    private fun snapshot(days: ClosedRange<LocalDate>): ScoresOnDate {
        val day = days.endInclusive
        require(day <= today)
        val lifts = Lift.entries.mapNotNull { lift ->
            bestScore(lift, days)?.let { lift to it }
        }.toMap()
        val ratings = groupScores(
            lifts.mapValues { it.value.score },
            lifts.filterValues { it.substituted }.keys,
        )
        return ScoresOnDate(day, lifts, ratings)
    }

    /** The All comparison starts on each group's first scored day. Never combine
     * these different dates into a synthetic overall score. A calibration-only
     * variation cannot be first because it already needs a tested direct lift. */
    fun firstRatings(): Map<StrengthGroup, FirstRating> {
        val days = performances.mapValues { (_, sets) -> sets.minOf { it.day } }
        val snapshots = mutableMapOf<LocalDate, ScoresOnDate>()
        return StrengthGroup.entries.mapNotNull { group ->
            val day = days.filterKeys { movement ->
                when (movement) {
                    is Lift -> movement in group.lifts
                    is Variation -> !movement.requiresCalibration && movement.target in group.lifts
                }
            }.values.minOrNull() ?: return@mapNotNull null
            val snapshot = snapshots.getOrPut(day) { asOf(day) }
            val score = snapshot.ratings.groups[group] ?: return@mapNotNull null
            group to FirstRating(day, score, group.lifts.mapNotNull(snapshot.lifts::get))
        }.toMap()
    }

    private fun bestScore(lift: Lift, days: ClosedRange<LocalDate>): LiftScore? {
        direct.getValue(lift).asSequence()
            .filter { it.source.day in days }
            .maxWithOrNull(preference)?.let { return it }

        return Variation.entries.asSequence()
            .filter { it.target == lift && it in performances }
            .flatMap { variation ->
                val listed = variation.listedRatio(athlete.sex)
                val personal = calibrate(tests[lift].orEmpty(), tests[variation].orEmpty(), listed, days.endInclusive)
                if (personal == null && variation.requiresCalibration) return@flatMap emptySequence()
                candidates(lift, variation, days, Conversion(personal?.ratio ?: listed, personal?.pairs ?: 0))
            }.workoutWinners().maxWithOrNull(preference)
    }

    private fun candidates(
        lift: Lift,
        movement: Movement,
        days: ClosedRange<LocalDate>,
        conversion: Conversion? = null,
    ): Sequence<LiftScore> {
        val expected = expectedMaxKg(lift, athlete) ?: return emptySequence()
        return performances[movement].orEmpty().asSequence()
            .filter { it.day in days }
            .mapNotNull { source ->
                val max = source.maxKg / (conversion?.ratio ?: 1.0)
                LiftScore(lift, source, expected, max, conversion, source.day < today)
                    .takeIf { it.score.isFinite() && it.score > 0.0 }
            }
    }
}

private val preference = compareBy<LiftScore> { it.maxKg }
    .thenBy { it.source.confirmation.testedToFailure }
    .thenBy { it.source.day }
    .thenBy { it.source.key.sessionId }
    .thenBy { it.source.key.exerciseIndex }
    .thenBy { it.source.key.setIndex }

// Apply the 5% preference once per workout, after converting to the target lift.
// Separate sessions on the same day still compete on their winning max alone.
private fun Sequence<LiftScore>.workoutWinners() =
    groupBy { it.source.key.sessionId }.values.mapNotNull { it.bestSet() }

private fun List<LiftScore>.bestSet(): LiftScore? {
    var best: LiftScore? = null
    var bestShort: LiftScore? = null
    for (candidate in this) {
        if (best == null || preference.compare(candidate, best) > 0) best = candidate
        if (candidate.source.reps <= SHORT_SET_MAX_REPS &&
            (bestShort == null || preference.compare(candidate, bestShort) > 0)
        ) bestShort = candidate
    }
    val highest = best ?: return null
    val cutoff = highest.maxKg * (1.0 - SHORT_SET_TOLERANCE)
    // Allow for rounding in unit conversion, max estimation and stand-in ratios at the inclusive cutoff.
    val roundingMargin = 8 * Math.ulp(cutoff)
    return bestShort?.takeIf { it.maxKg >= cutoff - roundingMargin } ?: highest
}

private fun readPerformances(
    history: List<WorkoutSession>,
    now: Instant,
    zone: ZoneId,
    athlete: Athlete,
    confirmations: Map<SetKey, Confirmation>,
    legacyBenchSessionIds: Set<Long>,
): List<Performance> = buildList {
    val through = now.toEpochMilli()
    for (session in history) {
        if (session.hasUnreadableDetails || session.id <= 0 || session.performedAt !in 1L..through) continue
        val day = Instant.ofEpochMilli(session.performedAt).atZone(zone).toLocalDate()
        val legacyBench = session.id in legacyBenchSessionIds
        for ((exerciseIndex, exercise) in session.exercises.withIndex()) {
            for ((setIndex, set) in exercise.sets.withIndex()) {
                val key = SetKey(session.id, exerciseIndex, setIndex)
                val confirmation = confirmations[key] ?: Confirmation()
                val movement = scoringMovement(exercise.name, confirmation.standardMet, legacyBench) ?: continue
                val entered = EnteredLoad(set.weight, LoadUnit.Pounds).toKilograms()
                val total = movement.totalLoadKg(entered, athlete.bodyweightKg) ?: continue
                val max = setMaxKg(total, set.reps) ?: continue
                add(Performance(key, exercise.name, day, movement, max, set.weight, set.reps, confirmation))
            }
        }
    }
}
