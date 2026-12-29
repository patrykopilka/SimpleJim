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
) {
    fun day(zone: ZoneId): LocalDate =
        localDate ?: Instant.ofEpochMilli(recordedAt).atZone(zone).toLocalDate()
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
