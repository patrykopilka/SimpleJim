package com.simplejim.tracker.ui

import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.DistanceUnit
import com.simplejim.tracker.data.CardioEntryEntity
import java.text.NumberFormat
import kotlin.math.roundToLong

// CardioInput allows six digits for hours and nine digits before the decimal point.
private const val MAX_DURATION = 1_000_000L * 3600L - 1
private const val MAX_QUANTITY = 999_999_999_999L

internal fun CardioEntryEntity.canChart(activity: CardioKind): Boolean {
    if (kind != activity.name || id.isBlank() || recordedAt <= 0 || durationSeconds !in 1..MAX_DURATION) return false
    return if (activity == CardioKind.STAIRS) {
        (floorThousandths ?: 0L) in 1..MAX_QUANTITY
    } else {
        (distanceThousandths ?: 0L) in 1..MAX_QUANTITY && DistanceUnit.entries.any { it.name == distanceUnit }
    }
}

internal fun cardioProgressMetrics(entries: List<CardioEntryEntity>, kind: CardioKind): List<ProgressMetric> {
    val sessions = entries.filter { it.canChart(kind) }.sortedWith(compareBy({ it.recordedAt }, { it.id }))
    if (sessions.isEmpty()) return emptyList()

    // Use the most recent saved unit for both distance and pace, independent of any unsaved draft.
    val stairs = kind == CardioKind.STAIRS
    val unit = if (stairs) null else DistanceUnit.valueOf(requireNotNull(sessions.last().distanceUnit))
    val amounts = mutableListOf<ProgressPoint>()
    val rates = mutableListOf<ProgressPoint>()
    val durations = mutableListOf<ProgressPoint>()
    for (entry in sessions) {
        val seconds = entry.durationSeconds.toDouble()
        val amount: Double
        val rate: Double
        val original: String
        if (unit == null) {
            val floors = requireNotNull(entry.floorThousandths)
            amount = floors / 1000.0
            rate = floors * 60.0 / (1000.0 * seconds)
            original = "${decimal(floors)} floors"
        } else {
            val source = DistanceUnit.valueOf(requireNotNull(entry.distanceUnit))
            val distance = requireNotNull(entry.distanceThousandths)
            // Divide once for each metric so a half-second pace still rounds as it does in history.
            val micrometers = distance * source.millimetersPerUnit
            val perUnit = 1000.0 * unit.millimetersPerUnit
            amount = micrometers / perUnit
            rate = seconds * perUnit / micrometers
            original = "${decimal(distance)} ${source.shortLabel()}"
        }
        val extra = when (kind) {
            CardioKind.STAIRS -> entry.levelThousandths?.let { " · Level ${decimal(it)}" }
            CardioKind.TREADMILL -> entry.inclineThousandths?.let { " · ${decimal(it)}% incline" }
            else -> null
        }.orEmpty()
        val time = clock(entry.durationSeconds)
        val converted = unit != null && unit.name != entry.distanceUnit
        val workout = ChartWorkout.Cardio(entry.id, entry.recordedAt)
        amounts += ProgressPoint(workout, amount, if (converted) "$original · $time$extra" else "$time$extra")
        rates += ProgressPoint(workout, rate, "$original · $time$extra")
        durations += ProgressPoint(workout, seconds, "$original$extra")
    }

    val number = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 3 }
    val timer = { seconds: Double -> clock(seconds.roundToLong()) }
    val duration = ProgressMetric(
        "Duration", "", durations, description = "Longest time in one session", minimumStep = 1.0, format = timer,
    )
    return if (unit == null) {
        listOf(
            ProgressMetric("Floors", "floors", amounts, description = "Floors climbed per session") { number.format(it) },
            ProgressMetric("Climb rate", "floors/min", rates, description = "Average floors per minute") { number.format(it) },
            duration,
        )
    } else {
        listOf(
            ProgressMetric(
                "Distance", unit.shortLabel(), amounts,
                description = if (sessions.any { it.distanceUnit != unit.name }) {
                    "Distances use the latest session’s unit"
                } else "Distance per session",
            ) { number.format(it) },
            ProgressMetric(
                "Avg pace", "/${unit.shortLabel()}", rates, lowerIsBetter = true,
                description = "Fastest average pace across all distances", minimumStep = 1.0, format = timer,
            ),
            duration,
        )
    }
}
