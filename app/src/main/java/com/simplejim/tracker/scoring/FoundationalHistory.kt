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
    val stale: Boolean,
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

/** Independent per-lift records through the same local date. Neither carries stale sets. */
internal data class StrengthBests(val allTime: ScoresOnDate, val recent: ScoresOnDate)

// Keep the existing Home projection until the dashboard switches to the two scores.
private enum class Window { CURRENT_HOME, ALL_TIME, LAST_90_DAYS }

internal data class FirstRating(
    val day: LocalDate,
    val rating: GroupScore,
    val sources: List<LiftScore>,
)

internal const val SHORT_SET_MAX_REPS = 5
private const val SHORT_SET_TOLERANCE = 0.05
private const val RECENT_DAYS = 90L
private const val RETAIN_DAYS = 180L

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

    fun asOf(day: LocalDate = today): ScoresOnDate = snapshot(day, Window.CURRENT_HOME)

    /** Select direct lifts and eligible stand-ins independently in each window. */
    fun bestAsOf(day: LocalDate = today) = StrengthBests(
        allTime = snapshot(day, Window.ALL_TIME),
        recent = snapshot(day, Window.LAST_90_DAYS),
    )

    private fun snapshot(day: LocalDate, window: Window): ScoresOnDate {
        require(day <= today)
        val lifts = Lift.entries.mapNotNull { lift ->
            bestScore(lift, day, window)?.let { lift to it }
        }.toMap()
        val ratings = groupScores(
            lifts.mapValues { it.value.score },
            lifts.filterValues { it.substituted }.keys,
        )
        return ScoresOnDate(day, lifts, ratings)
    }

    fun firstRatings() = firstRatings(Window.CURRENT_HOME)

    fun firstBestRatings() = firstRatings(Window.ALL_TIME)

    /** The All comparison starts on each group's first scored day. Never combine
     * these different dates into a synthetic overall score. A calibration-only
     * variation cannot be first because it already needs a tested direct lift. */
    private fun firstRatings(window: Window): Map<StrengthGroup, FirstRating> {
        val days = performances.mapValues { (_, sets) -> sets.minOf { it.day } }
        val snapshots = mutableMapOf<LocalDate, ScoresOnDate>()
        return StrengthGroup.entries.mapNotNull { group ->
            val day = days.filterKeys { movement ->
                when (movement) {
                    is Lift -> movement in group.lifts
                    is Variation -> !movement.requiresCalibration && movement.target in group.lifts
                }
            }.values.minOrNull() ?: return@mapNotNull null
            val snapshot = snapshots.getOrPut(day) { snapshot(day, window) }
            val score = snapshot.ratings.groups[group] ?: return@mapNotNull null
            group to FirstRating(day, score, group.lifts.mapNotNull(snapshot.lifts::get))
        }.toMap()
    }

    private fun bestScore(lift: Lift, day: LocalDate, window: Window): LiftScore? {
        val expected = expectedMaxKg(lift, athlete) ?: return null
        val recent = day.minusDays(RECENT_DAYS)
        val earliest = when (window) {
            Window.CURRENT_HOME -> day.minusDays(RETAIN_DAYS)
            Window.ALL_TIME -> LocalDate.MIN
            Window.LAST_90_DAYS -> recent
        }

        fun candidates(movement: Movement, conversion: Conversion? = null) =
            performances[movement].orEmpty().asSequence()
                .filter { it.day in earliest..day }
                .mapNotNull { source ->
                    val max = source.maxKg / (conversion?.ratio ?: 1.0)
                    val stale = window == Window.CURRENT_HOME && source.day < recent
                    LiftScore(lift, source, expected, max, conversion, stale, source.day < today)
                        .takeIf { it.score.isFinite() && it.score > 0.0 }
                }

        candidates(lift).winner(window)?.let { return it }
        return Variation.entries.asSequence()
            .filter { it.target == lift && it in performances }
            .flatMap { variation ->
                val listed = variation.listedRatio(athlete.sex)
                val personal = calibrate(tests[lift].orEmpty(), tests[variation].orEmpty(), listed, day)
                if (personal == null && variation.requiresCalibration) return@flatMap emptySequence()
                candidates(variation, Conversion(personal?.ratio ?: listed, personal?.pairs ?: 0))
            }.winner(window)
    }
}

// All fresh days compete together. Once stale, only the last workout day competes.
private val byFreshness = compareBy<LiftScore>(
    { !it.stale },
    { if (it.stale) it.source.day else null },
)

private val preference = byFreshness
    .thenBy { it.maxKg }
    .thenBy { it.source.confirmation.testedToFailure }
    .thenBy { it.source.day }
    .thenBy { it.source.key.sessionId }
    .thenBy { it.source.key.exerciseIndex }
    .thenBy { it.source.key.setIndex }

private fun Sequence<LiftScore>.winner(window: Window): LiftScore? {
    if (window == Window.CURRENT_HOME) return bestSet()
    // Apply the 5% preference once per workout, after converting to the target lift.
    // Separate sessions on the same day still compete on their winning max alone.
    return groupBy { it.source.key.sessionId }.values.asSequence()
        .mapNotNull { it.asSequence().bestSet() }
        .maxWithOrNull(preference)
}

private fun Sequence<LiftScore>.bestSet(): LiftScore? {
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
    return bestShort?.takeIf {
        byFreshness.compare(it, highest) == 0 && it.maxKg >= cutoff - roundingMargin
    } ?: highest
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
