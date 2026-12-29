package com.simplejim.tracker.scoring

import java.time.LocalDate
import kotlin.math.abs

/** A direct, technique-confirmed test to failure, expressed as a total estimated max. */
internal data class TestedMax(val day: LocalDate, val kg: Double, val reps: Int = 1)
internal data class Calibration(val ratio: Double, val pairs: Int)

private const val PAIR_DAYS = 28L
private const val EXPIRY_DAYS = 365L
private const val TOLERANCE = 0.25

// Unit conversion, max estimation and division can each introduce rounding
// error. Allow a few floating-point steps at 1.0 in the relative comparison.
private val roundingMargin = 16 * Math.ulp(1.0)
private fun withinTolerance(value: Double, reference: Double) =
    abs(value / reference - 1.0) <= TOLERANCE + roundingMargin

/**
 * Tests for one lift and one variation only. Match before expiring pairs so a test
 * cannot acquire a new partner simply because the old pair aged out. Callers pass
 * the full test history, including dates outside the score's freshness window.
 */
internal fun calibrate(
    direct: List<TestedMax>,
    variation: List<TestedMax>,
    listedRatio: Double,
    asOf: LocalDate,
    through: LocalDate = asOf,
): Calibration? {
    if (!listedRatio.isFinite() || listedRatio <= 0.0) return null
    val base = direct.dailyBests(through)
    val alternative = variation.dailyBests(through)
    val ratios = mutableListOf<Double>()
    var i = 0
    var j = 0
    // Oldest eligible days first gives each test at most one vote and keeps
    // existing pairings stable as new workouts are added on later dates.
    while (i < base.size && j < alternative.size) {
        val a = base[i]
        val b = alternative[j]
        val gap = b.day.toEpochDay() - a.day.toEpochDay()
        when {
            gap > PAIR_DAYS -> i++
            gap < -PAIR_DAYS -> j++
            else -> {
                i++
                j++
                val age = (asOf.toEpochDay() - maxOf(a.day, b.day).toEpochDay()).coerceAtLeast(0L)
                val ratio = b.kg / a.kg
                if (age <= EXPIRY_DAYS && ratio.isFinite() && ratio > 0.0) ratios.add(ratio)
            }
        }
    }

    val (inliers, outliers) = ratios.partition { withinTolerance(it, listedRatio) }
    val (below, above) = outliers.partition { it < listedRatio }
    val accepted = inliers + confirmedOutliers(below) + confirmedOutliers(above)
    if (accepted.isEmpty()) return null
    if (accepted.size == 1) return Calibration(listedRatio, 1)

    val sorted = accepted.sorted()
    val left = sorted[(sorted.size - 1) / 2]
    val right = sorted[sorted.size / 2]
    return Calibration(left + (right - left) / 2, sorted.size)
}

// Each side contributes one confirmed test per day. All tests that day share a freshness tier.
private val testPreference = compareBy(TestedMax::kg)

private fun List<TestedMax>.dailyBests(asOf: LocalDate) =
    filter { it.day <= asOf && it.kg.isFinite() && it.kg > 0.0 && it.reps in 1..10 }
        .groupBy { it.day }
        .values.mapNotNull { tests ->
            tests.asSequence().bestSetBy(testPreference, TestedMax::reps, TestedMax::kg)
        }
        .sortedBy { it.day }

// Three independent pairs on the same side must agree within 25% of the
// smallest ratio. Overlapping triples count each pair once, including ties.
private fun confirmedOutliers(onOneSide: List<Double>): List<Double> {
    val sorted = onOneSide.sorted()
    val confirmed = BooleanArray(sorted.size)
    for (i in 2 until sorted.size) {
        if (withinTolerance(sorted[i], sorted[i - 2])) {
            confirmed[i - 2] = true
            confirmed[i - 1] = true
            confirmed[i] = true
        }
    }
    return sorted.filterIndexed { index, _ -> confirmed[index] }
}
