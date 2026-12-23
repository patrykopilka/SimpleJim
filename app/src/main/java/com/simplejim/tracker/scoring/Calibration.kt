package com.simplejim.tracker.scoring

import java.time.LocalDate
import kotlin.math.nextDown
import kotlin.math.nextUp

/** A direct, technique-confirmed test to failure, expressed as a total estimated max. */
internal data class TestedMax(val day: LocalDate, val kg: Double)
internal data class Calibration(val ratio: Double, val pairs: Int)

private const val PAIR_DAYS = 28L
private const val EXPIRY_DAYS = 180L
private const val TOLERANCE = 0.25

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
): Calibration? {
    if (!listedRatio.isFinite() || listedRatio <= 0.0) return null
    val base = direct.dailyBests(asOf)
    val alternative = variation.dailyBests(asOf)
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
                val age = asOf.toEpochDay() - maxOf(a.day, b.day).toEpochDay()
                val ratio = b.kg / a.kg
                if (age <= EXPIRY_DAYS && ratio.isFinite() && ratio > 0.0) ratios.add(ratio)
            }
        }
    }

    // Include exact 25% boundaries even when division and multiplication
    // represent the same decimal value one floating-point step apart.
    val low = (listedRatio * (1 - TOLERANCE)).nextDown()
    val high = (listedRatio * (1 + TOLERANCE)).nextUp()
    val accepted = ratios.filter { it in low..high } +
        confirmedOutliers(ratios.filter { it < low }) +
        confirmedOutliers(ratios.filter { it > high })
    if (accepted.isEmpty()) return null
    if (accepted.size == 1) return Calibration(listedRatio, 1)

    val sorted = accepted.sorted()
    val left = sorted[(sorted.size - 1) / 2]
    val right = sorted[sorted.size / 2]
    return Calibration(left + (right - left) / 2, sorted.size)
}

private fun List<TestedMax>.dailyBests(asOf: LocalDate) =
    filter { it.day <= asOf && it.kg.isFinite() && it.kg > 0.0 }
        .groupBy { it.day }
        .values.map { tests -> tests.maxBy { it.kg } }
        .sortedBy { it.day }

// Three independent pairs on the same side must agree within 25% of the
// smallest ratio. Overlapping triples count each pair once, including ties.
private fun confirmedOutliers(onOneSide: List<Double>): List<Double> {
    val sorted = onOneSide.sorted()
    val confirmed = BooleanArray(sorted.size)
    for (i in 2 until sorted.size) {
        if (sorted[i] <= (sorted[i - 2] * (1 + TOLERANCE)).nextUp()) {
            confirmed[i - 2] = true
            confirmed[i - 1] = true
            confirmed[i] = true
        }
    }
    return sorted.filterIndexed { index, _ -> confirmed[index] }
}
