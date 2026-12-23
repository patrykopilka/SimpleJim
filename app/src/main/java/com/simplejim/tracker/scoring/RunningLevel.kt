package com.simplejim.tracker.scoring

import kotlin.math.cbrt
import kotlin.math.pow

// The lower bound is inclusive for an entry saved as 1.609 km. Miles convert separately.
internal val RUN_DISTANCE_KM = 1.609..43.0
internal const val LOW_CONFIDENCE_BELOW_KM = 3.0
internal const val CONFIRM_ABOVE_AGE_GRADE = 80.0
internal const val CHECK_IMPROVEMENT = 0.15
private const val HALF_KM = 21.0975
private const val REFERENCE_KM = 5.0
private const val LONG_EXPONENT = 1.14
private const val SHORT_EXPONENT = 1.07
private const val BELOW_TARGET_EXPONENT = 1.5

private data class RunningReference(
    val openSeconds: Double,
    val mark: Double,
    val referenceKg: Double,
    val weightRange: ClosedFloatingPointRange<Double>,
)

private val men = RunningReference(769.0, 0.62, 75.0, 55.0..110.0)
private val women = RunningReference(834.0, 0.58, 60.0, 45.0..90.0)

// Selected 5K factors from the 2025 road age standards. Interpolate between anchors.
private data class RunningAgeRow(val age: Int, val men: Double, val women: Double)
private val ages = listOf(
    RunningAgeRow(18, 0.9995, 0.9953),
    RunningAgeRow(20, 1.0000, 1.0000),
    RunningAgeRow(25, 1.0000, 1.0000),
    RunningAgeRow(30, 0.9999, 0.9959),
    RunningAgeRow(35, 0.9824, 0.9793),
    RunningAgeRow(40, 0.9475, 0.9499),
    RunningAgeRow(45, 0.9125, 0.9078),
    RunningAgeRow(50, 0.8775, 0.8592),
    RunningAgeRow(55, 0.8425, 0.8107),
    RunningAgeRow(60, 0.8075, 0.7621),
    RunningAgeRow(65, 0.7725, 0.7136),
    RunningAgeRow(70, 0.7353, 0.6650),
    RunningAgeRow(75, 0.6847, 0.6165),
    RunningAgeRow(80, 0.6191, 0.5640),
    RunningAgeRow(85, 0.5385, 0.4938),
    RunningAgeRow(90, 0.4429, 0.4046),
)

private fun Athlete.ageFactor(): Double {
    fun RunningAgeRow.factor() = if (sex == Sex.MALE) men else women
    val lower = ages.last { it.age <= age }
    val upper = ages.firstOrNull { it.age > age } ?: return lower.factor()
    val fraction = (age - lower.age).toDouble() / (upper.age - lower.age)
    return lower.factor() + fraction * (upper.factor() - lower.factor())
}

internal fun equivalent5kSeconds(seconds: Long, km: Double): Double {
    require(seconds > 0 && km in RUN_DISTANCE_KM)
    val time = if (km > HALF_KM) seconds * (HALF_KM / km).pow(LONG_EXPONENT) else seconds.toDouble()
    return time * (REFERENCE_KM / minOf(km, HALF_KM)).pow(SHORT_EXPONENT)
}

internal data class RunningLevel(val targetSeconds: Double, val score: Double, val ageGrade: Double) {
    val level get() = strengthLevel(score)
}

/** Mathematical result only. Run reviews determine whether this result can count. */
internal fun runningLevel(athlete: Athlete, t5Seconds: Double): RunningLevel? {
    if (athlete.age < ages.first().age || !athlete.bodyweightKg.isFinite() || athlete.bodyweightKg <= 0) return null
    if (!t5Seconds.isFinite() || t5Seconds <= 0) return null
    val reference = if (athlete.sex == Sex.MALE) men else women
    val ageStandard = reference.openSeconds / athlete.ageFactor()
    val kg = athlete.bodyweightKg.coerceIn(reference.weightRange)
    val target = ageStandard / reference.mark * cbrt(kg / reference.referenceKg)
    val ratio = target / t5Seconds
    val score = 100 * if (ratio >= 1) ratio else ratio.pow(BELOW_TARGET_EXPONENT)
    return RunningLevel(target, score, 100 * ageStandard / t5Seconds)
}
