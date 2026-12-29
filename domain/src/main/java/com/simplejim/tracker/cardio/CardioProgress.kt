package com.simplejim.tracker.cardio

// CardioInput allows six digits for hours and nine digits before the decimal point.
private const val MAX_DURATION = 1_000_000L * 3600L - 1
private const val MAX_QUANTITY = 999_999_999_999L

fun CardioEntry.canChart(activity: CardioKind): Boolean {
    if (detailsIncomplete || kind != activity.name || id.isBlank() || recordedAt <= 0 || durationSeconds !in 1..MAX_DURATION) return false
    return if (activity == CardioKind.STAIRS) {
        (floorThousandths ?: 0L) in 1..MAX_QUANTITY
    } else {
        (distanceThousandths ?: 0L) in 1..MAX_QUANTITY && DistanceUnit.entries.any { it.name == distanceUnit }
    }
}

data class CardioProgress(val amount: Double, val rate: Double)

/** Called for chartable entries. Stairs use floors and floors/min instead of distance and pace. */
fun CardioEntry.progressIn(unit: DistanceUnit?): CardioProgress {
    val seconds = durationSeconds.toDouble()
    if (unit == null) {
        val floors = requireNotNull(floorThousandths)
        return CardioProgress(floors / 1000.0, floors * 60.0 / (1000.0 * seconds))
    }
    val source = DistanceUnit.valueOf(requireNotNull(distanceUnit))
    val distance = requireNotNull(distanceThousandths)
    // Divide once for each metric so a half-second pace still rounds as it does in history.
    val micrometers = distance * source.millimetersPerUnit
    val perUnit = 1000.0 * unit.millimetersPerUnit
    return CardioProgress(micrometers / perUnit, seconds * perUnit / micrometers)
}
