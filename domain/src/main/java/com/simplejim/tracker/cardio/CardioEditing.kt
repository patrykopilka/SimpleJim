package com.simplejim.tracker.cardio

import java.math.BigDecimal
import java.util.Locale

private fun Long?.exactInput(): String =
    this?.let { BigDecimal.valueOf(it, 3).stripTrailingZeros().toPlainString() }.orEmpty()

/** Reopen source measurements without rounding through labels, pace or converted distance. */
fun CardioEntry.toCardioDraft(): CardioDraft {
    val unit = DistanceUnit.entries.firstOrNull { it.name == distanceUnit }
    val duration = when {
        durationSeconds <= 0 -> ""
        durationSeconds < 3600 -> String.format(Locale.ROOT, "%d:%02d", durationSeconds / 60, durationSeconds % 60)
        else -> String.format(
            Locale.ROOT, "%d:%02d:%02d", durationSeconds / 3600, durationSeconds / 60 % 60, durationSeconds % 60,
        )
    }
    return CardioDraft(
        duration = duration,
        // An unreadable legacy unit must never silently turn a distance into miles.
        distance = if (unit == null) "" else distanceThousandths.exactInput(),
        unit = unit ?: DistanceUnit.MILE,
        incline = inclineThousandths.exactInput(),
        floors = floorThousandths.exactInput(),
        level = levelThousandths.exactInput(),
    )
}

/** New and saved forms share validation. Identity and time come from the caller. */
fun CardioDraft.toCardioEntry(kind: CardioKind): CardioInputResult<CardioEntry> = when (kind) {
    CardioKind.OUTDOOR_RUN, CardioKind.OUTDOOR_WALK -> outdoorRecord(kind, this)
    CardioKind.TREADMILL -> when (val parsed = CardioInput.treadmill(duration, distance, unit, incline)) {
        is CardioInputResult.Invalid -> parsed
        is CardioInputResult.Valid -> parsed.entry.let {
            CardioInputResult.Valid(
                CardioEntry(
                    "", 0, kind.name, it.durationSeconds,
                    distanceThousandths = it.distance.thousandths,
                    distanceUnit = it.distance.unit.name,
                    inclineThousandths = it.inclineThousandthsOfPercent,
                ),
            )
        }
    }
    CardioKind.STAIRS -> when (val parsed = CardioInput.stairs(duration, floors, level)) {
        is CardioInputResult.Invalid -> parsed
        is CardioInputResult.Valid -> parsed.entry.let {
            CardioInputResult.Valid(
                CardioEntry(
                    "", 0, kind.name, it.durationSeconds,
                    floorThousandths = it.floorThousandths,
                    levelThousandths = it.displayedLevelThousandths,
                ),
            )
        }
    }
}
