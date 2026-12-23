package com.simplejim.tracker.standards

import java.math.BigDecimal

internal val strengthBands = listOf("Beginner", "Novice", "Intermediate", "Advanced", "Elite")

private val decimal = Regex("(?:[0-9]+(?:[.,][0-9]+)?|[.,][0-9]+)")
internal const val MAX_COMPARISON_LENGTH = 64
private val wholeNumber = Regex("[0-9]+")

internal fun comparisonValue(input: String, unit: String): BigDecimal? {
    if (input.length > MAX_COMPARISON_LENGTH) return null
    val format = when (unit) {
        "reps" -> wholeNumber
        "lb", "kg", "sec" -> decimal
        else -> return null
    }
    val text = input.trim()
    if (!format.matches(text)) return null
    return text.replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it.toDouble().isFinite() }
}

internal fun usableThresholds(levels: List<Double?>): Boolean =
    levels.size == strengthBands.size &&
        levels.all { it == null || it.isFinite() } &&
        levels.zipWithNext().all { (previous, next) -> previous == null || (next != null && previous <= next) }

// Keep published ties. A measurement exactly on a boundary reaches that band.
internal fun highestBand(measurement: BigDecimal?, levels: List<Double?>): String? {
    if (measurement == null || measurement.signum() <= 0 || !usableThresholds(levels)) return null
    // Whole positive reps exceed "<1". If all five thresholds are censored,
    // the source cannot distinguish levels and we withhold a classification.
    if (levels.last() == null) return null
    val index = levels.indexOfLast { it == null || measurement >= BigDecimal.valueOf(it) }
    return strengthBands.getOrNull(index)
}

internal fun standardNumber(value: Double): String =
    BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
