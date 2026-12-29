package com.simplejim.tracker.strength

import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.util.Locale

enum class LoadUnit {
    Pounds,
    Kilograms;

    fun fromKilograms(value: Double): Double = when (this) {
        Pounds -> value / KILOGRAMS_PER_POUND
        Kilograms -> value
    }
}

data class EnteredLoad(val value: Double, val unit: LoadUnit) {
    fun toKilograms(): Double = when (unit) {
        LoadUnit.Pounds -> value * KILOGRAMS_PER_POUND
        LoadUnit.Kilograms -> value
    }
}

/** Observed set data, retained with its entered load and unit. Never reconstructed from a draft. */
data class SavedStrengthSet(
    val sessionId: Long,
    val performedAt: Long,
    val exerciseName: String,
    val load: EnteredLoad,
    val reps: Int,
    val savedAt: Long = sessionId,
    val localDate: LocalDate? = null,
    val zoneId: String? = null,
)

data class EstimatedOneRepMax(
    val kilograms: Double,
    val sourceSet: SavedStrengthSet,
)

data class StrengthSessionPoint(
    val sessionId: Long,
    val performedAt: Long,
    val heaviestActual: SavedStrengthSet,
    val heaviestSingle: SavedStrengthSet?,
    val bestEstimate: EstimatedOneRepMax?,
    val mostReps: SavedStrengthSet,
)

data class ExerciseStrengthHistory(
    val sessions: List<StrengthSessionPoint>,
    val heaviestActual: SavedStrengthSet,
    val recordsByReps: Map<Int, SavedStrengthSet>,
) {
    val heaviestSingle: SavedStrengthSet? get() = recordsByReps[1]
}

private const val KILOGRAMS_PER_POUND = 0.45359237
private val repeatedWhitespace = Regex("\\s+")

/** Only casing and formatting whitespace are ignored. Different variant names remain distinct. */
fun strengthExerciseKey(name: String): String =
    name.trim().replace(repeatedWhitespace, " ").lowercase(Locale.ROOT)

fun calculateStrengthHistory(
    savedSets: Iterable<SavedStrengthSet>,
): Map<String, ExerciseStrengthHistory> = savedSets
    .filter(SavedStrengthSet::isValid)
    .sortedWith(compareBy<SavedStrengthSet>({ it.performedAt }, { it.sessionId }))
    .groupBy { strengthExerciseKey(it.exerciseName) }
    .mapValues { (_, exerciseSets) ->
        val sessions = exerciseSets.groupBy { it.sessionId to it.performedAt }.map { (key, sessionSets) ->
            StrengthSessionPoint(
                sessionId = key.first,
                performedAt = key.second,
                heaviestActual = requireNotNull(sessionSets.heaviest()),
                heaviestSingle = sessionSets.filter { it.reps == 1 }.heaviest(),
                mostReps = sessionSets.maxBy { it.reps },
                bestEstimate = sessionSets.mapNotNull(SavedStrengthSet::estimate).maxByOrNull { it.kilograms },
            )
        }
        ExerciseStrengthHistory(
            sessions = sessions,
            heaviestActual = requireNotNull(exerciseSets.heaviest()),
            recordsByReps = exerciseSets.groupBy { it.reps }.toSortedMap()
                .mapValues { (_, sets) -> requireNotNull(sets.heaviest()) },
        )
    }

fun SavedStrengthSet.isValid(): Boolean = sessionId > 0 &&
    performedAt > 0 &&
    strengthExerciseKey(exerciseName).isNotEmpty() &&
    reps > 0 &&
    load.value.isFinite() &&
    load.value >= 0.0

private fun List<SavedStrengthSet>.heaviest(): SavedStrengthSet? = maxByOrNull { it.load.toKilograms() }

private fun SavedStrengthSet.estimate(): EstimatedOneRepMax? {
    val kilograms = epleyEstimate(load.toKilograms(), reps) ?: return null
    return EstimatedOneRepMax(kilograms.toDouble(), this)
}

/** Keep the entered unit for comparisons. Display rounding must never award the next band. */
internal fun epleyEstimate(weight: Double, reps: Int): BigDecimal? {
    if (!weight.isFinite() || weight <= 0.0 || reps !in 2..10) return null
    val total = BigDecimal.valueOf(weight) * (30 + reps).toBigDecimal()
    return total.divide(30.toBigDecimal(), MathContext.DECIMAL128).takeIf { it.toDouble().isFinite() }
}
