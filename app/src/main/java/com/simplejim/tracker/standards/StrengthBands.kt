package com.simplejim.tracker.standards

import java.math.BigDecimal
import java.math.RoundingMode

internal val strengthBands = listOf("Beginner", "Novice", "Intermediate", "Advanced", "Elite")

private val decimal = Regex("(?:[0-9]+(?:[.,][0-9]+)?|[.,][0-9]+)")
private val signedDecimal = Regex("[+-]?${decimal.pattern}")
internal fun String.isSignedLoad(): Boolean = this == "load-lb" || this == "load-kg"
internal const val MAX_COMPARISON_LENGTH = 64
private val wholeNumber = Regex("[0-9]+")

internal fun comparisonValue(input: String, unit: String): BigDecimal? {
    if (input.length > MAX_COMPARISON_LENGTH) return null
    val format = when (unit) {
        "reps" -> wholeNumber
        "load-kg", "load-lb" -> signedDecimal
        "lb", "kg", "sec", "ratio" -> decimal
        else -> return null
    }
    val text = input.trim().replace('−', '-')
    if (!format.matches(text)) return null
    return text.replace(',', '.').toBigDecimalOrNull()?.takeIf { (unit.isSignedLoad() || it.signum() > 0) && it.toDouble().isFinite() }
}

internal fun usableThresholds(levels: List<Double?>): Boolean =
    levels.size == strengthBands.size &&
        levels.all { it == null || it.isFinite() } &&
        levels.zipWithNext().all { (previous, next) -> previous == null || (next != null && previous <= next) }

// Keep published ties. A measurement exactly on a boundary reaches that band.
internal fun highestBand(
    measurement: BigDecimal?,
    levels: List<Double?>,
    signedLoad: Boolean = false,
    bodyweight: BigDecimal? = BigDecimal.ONE,
): String? {
    if (measurement == null || (!signedLoad && measurement.signum() <= 0) || !usableThresholds(levels)) return null
    if (bodyweight == null || bodyweight.signum() <= 0) return null
    // Whole positive reps exceed "<1". If all five thresholds are censored,
    // the source cannot distinguish levels and we withhold a classification.
    if (levels.last() == null) return null
    // Compare the original load to the exact required load, never a displayed quotient.
    val index = levels.indexOfLast { it == null || measurement >= BigDecimal.valueOf(it) * bodyweight }
    return strengthBands.getOrNull(index)
}

internal fun displayRatio(load: BigDecimal, bodyweight: BigDecimal): String {
    val ratio = load.divide(bodyweight, 3, RoundingMode.DOWN)
    return when {
        ratio.signum() == 0 -> "< 0.001× bodyweight"
        ratio * bodyweight < load -> "≈ ${ratio.toPlainString()}× bodyweight"
        else -> "${ratio.stripTrailingZeros().toPlainString()}× bodyweight"
    }
}

internal fun standardNumber(value: Double): String =
    BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
