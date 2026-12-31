package com.simplejim.tracker.cardio

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class CardioKind { TREADMILL, STAIRS, OUTDOOR_RUN, OUTDOOR_WALK }

data class CardioDraft(
    val duration: String = "",
    val distance: String = "",
    val unit: DistanceUnit = DistanceUnit.MILE,
    val incline: String = "",
    val floors: String = "",
    val level: String = "",
)

data class CardioEntry(
    val id: String,
    val recordedAt: Long,
    val kind: String,
    val durationSeconds: Long,
    val distanceThousandths: Long? = null,
    val distanceUnit: String? = null,
    val inclineThousandths: Long? = null,
    val floorThousandths: Long? = null,
    val levelThousandths: Long? = null,
    val localDate: LocalDate? = null,
    val zoneId: String? = null,
    val detailsIncomplete: Boolean = false,
    val revision: Long = 0,
    // For a date chosen without a time, recordedAt is only an ordering key.
    val hasTime: Boolean = true,
) {
    fun day(zone: ZoneId): LocalDate =
        localDate ?: Instant.ofEpochMilli(recordedAt).atZone(zone).toLocalDate()
}

// Match the v3 details view. Chart limits and scoring eligibility are independent.
fun CardioEntry.readableDetails(): Boolean {
    if (detailsIncomplete || durationSeconds <= 0) return false
    val activity = CardioKind.entries.firstOrNull { it.name == kind } ?: return false
    if (activity == CardioKind.STAIRS) return (floorThousandths ?: 0) > 0
    val unit = DistanceUnit.entries.firstOrNull { it.name == distanceUnit } ?: return false
    val distance = distanceThousandths?.takeIf { it > 0 } ?: return false
    return paceForHistory(DisplayedDistance(distance, unit)) != null
}

fun CardioEntry.paceForHistory(distance: DisplayedDistance): Long? =
    try {
        TimedDistanceEntry(durationSeconds, distance).averagePaceSecondsPerEnteredUnit()
    } catch (_: ArithmeticException) {
        null
    }

fun outdoorRecord(kind: CardioKind, draft: CardioDraft): CardioInputResult<CardioEntry> {
    require(kind == CardioKind.OUTDOOR_RUN || kind == CardioKind.OUTDOOR_WALK)
    return when (val parsed = CardioInput.outdoor(draft.duration, draft.distance, draft.unit)) {
        is CardioInputResult.Invalid -> parsed
        is CardioInputResult.Valid -> parsed.entry.let {
            CardioInputResult.Valid(
                CardioEntry(
                    "", 0, kind.name, it.durationSeconds,
                    distanceThousandths = it.distance.thousandths,
                    distanceUnit = it.distance.unit.name,
                ),
            )
        }
    }
}
