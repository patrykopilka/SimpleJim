package com.simplejim.tracker.data

import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.DistanceUnit
import com.simplejim.tracker.isBackdatedWorkout
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.standards.LifterProfile
import java.io.File
import java.io.Writer
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** The three files contain the same committed snapshot, even if someone saves during the export. */
internal class SpreadsheetRows(
    private val workouts: List<WorkoutSession>,
    private val activities: List<CardioEntry>,
    weightText: String?,
    private val weightUnit: String?,
) {
    // Other profile fields can be missing on an upgraded installation. Never guess a unit or date.
    private val weight = weightText?.let { LifterProfile.parseWeight(it) }
        ?.takeIf { weightUnit == "kg" || weightUnit == "lb" }
    private val invalidWeight = weight == null && (!weightText.isNullOrBlank() || !weightUnit.isNullOrBlank())

    fun result(folder: String) = SpreadsheetResult(
        folder, workouts.sumOf { it.exercises.sumOf { exercise -> exercise.sets.size } },
        activities.size, if (weight == null) 0 else 1,
        workouts.count { it.hasUnreadableDetails || it.exercises.isEmpty() },
        activities.count { it.detailsIncomplete }, invalidWeight,
    )

    suspend fun write(directory: File): List<File> {
        val context = currentCoroutineContext()
        val sets = directory.csv("sets.csv") {
            row("workout_id", "date", "time", "time_zone", "exercise_number", "exercise",
                "set_number", "weight", "weight_unit", "reps", "incomplete_workout")
            for (workout in workouts) {
                context.ensureActive()
                val time = if (isBackdatedWorkout(workout.savedAt, workout.performedAt)) null
                    else localTime(workout.performedAt, workout.zoneId)
                workout.exercises.forEachIndexed { index, exercise ->
                    exercise.sets.forEachIndexed { setIndex, set ->
                        // The strict completed-session reader only accepts loads recorded in pounds.
                        row("w${workout.id}", requireNotNull(workout.localDate), time, workout.zoneId,
                            index + 1, exercise.name, setIndex + 1, set.weight, "lb", set.reps,
                            workout.hasUnreadableDetails)
                    }
                }
            }
        }
        val cardio = directory.csv("cardio.csv") {
            row("date", "time", "time_zone", "activity", "duration", "duration_unit", "distance",
                "distance_unit", "incline", "incline_unit", "floors", "level", "incomplete")
            for (entry in activities) {
                context.ensureActive()
                val kind = CardioKind.entries.firstOrNull { it.name == entry.kind }
                val label = when (kind) {
                    CardioKind.OUTDOOR_RUN -> "Outdoor run"
                    CardioKind.OUTDOOR_WALK -> "Outdoor walk"
                    CardioKind.TREADMILL -> "Treadmill"
                    CardioKind.STAIRS -> "Stair machine"
                    null -> "Unknown"
                }
                // As in history, keep an incomplete entry's header without asserting damaged values.
                val details = entry.takeUnless { it.detailsIncomplete }
                val distance = details?.takeUnless { kind == CardioKind.STAIRS }
                val incline = details?.inclineThousandths?.takeIf { kind == CardioKind.TREADMILL }
                val stairs = details?.takeIf { kind == CardioKind.STAIRS }
                val unit = when (distance?.distanceUnit) {
                    DistanceUnit.KILOMETER.name -> "km"
                    DistanceUnit.MILE.name -> "mi"
                    else -> null
                }
                row(requireNotNull(entry.localDate), if (entry.hasTime) localTime(entry.recordedAt, entry.zoneId) else null,
                    entry.zoneId, label, details?.durationSeconds, details?.let { "s" },
                    distance?.distanceThousandths?.decimal(), unit, incline?.decimal(), incline?.let { "%" },
                    stairs?.floorThousandths?.decimal(), stairs?.levelThousandths?.decimal(), entry.detailsIncomplete)
            }
        }
        val bodyweight = directory.csv("bodyweight.csv") {
            row("source", "measured_at", "weight", "weight_unit")
            if (weight != null) row("current_profile", null, weight, weightUnit)
        }
        return listOf(sets, cardio, bodyweight)
    }
}

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
private fun localTime(instant: Long, zone: String?) =
    Instant.ofEpochMilli(instant).atZone(ZoneId.of(requireNotNull(zone))).format(clock)

private fun Long.decimal(): BigDecimal = BigDecimal.valueOf(this, 3).stripTrailingZeros()

private inline fun File.csv(name: String, writeRows: Writer.() -> Unit): File =
    resolve(name).also { file ->
        file.bufferedWriter(Charsets.UTF_8).use {
            it.write("\uFEFF") // Let spreadsheet apps detect UTF-8 before reading the column names.
            it.writeRows()
        }
    }

private fun Writer.row(vararg cells: Any?) {
    cells.forEachIndexed { index, value ->
        if (index != 0) write(",")
        when (value) {
            null -> Unit
            is BigDecimal -> write(value.toPlainString())
            is Double -> write(if (value.toBits() == (-0.0).toBits()) "-0.0"
                else BigDecimal.valueOf(value).stripTrailingZeros().toPlainString())
            is String -> write(csvText(value))
            else -> write(value.toString())
        }
    }
    write("\r\n")
}

// Quoting alone doesn't stop spreadsheet apps interpreting an exercise name as a formula.
// Apply the text guard before CSV escaping. Numeric columns (including downhill grades) stay numeric.
internal fun csvText(value: String): String {
    val first = value.firstOrNull { !it.isWhitespace() && !it.isISOControl() && it.category != CharCategory.FORMAT }
    val text = if (first != null && first in "=+-@＝＋－＠") "'$value" else value
    // Some readers also accept semicolons or tabs as separators. Keep the whole cell together.
    return if (text.any { it in ",;\t\"\r\n" }) "\"" + text.replace("\"", "\"\"") + "\"" else text
}
