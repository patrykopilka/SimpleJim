package com.simplejim.tracker.data

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId

// Keep free-form fields out of oversized CursorWindow rows. All identifiers passed
// to these helpers are literals from the repository, never values from the editor.
internal fun inlineText(column: String): String =
    "CASE WHEN length(CAST($column AS BLOB)) <= 131072 THEN $column END"

internal fun SupportSQLiteDatabase.requiredText(
    rows: Cursor,
    index: Int,
    table: String,
    column: String,
    id: String,
): String = rows.getString(index) ?: checkNotNull(largeText(table, column, id))

private class SessionRows(val header: WorkoutSession, val verifying: Boolean) {
    val benchIds = mutableSetOf<String>()
    val exercises = mutableListOf<WorkoutExercise>()
}

private fun recordedDate(day: String?, zone: String?): LocalDate? {
    if (day == null || zone == null) return null
    return try {
        ZoneId.of(zone)
        LocalDate.parse(day)
    } catch (_: DateTimeException) {
        null
    }
}

// Read the three ordered levels under a single transaction. Avoid repeating large notes and
// exercise names for every set, and avoid opening a separate cursor for every session.
internal fun SupportSQLiteDatabase.completedSessions(
    id: String? = null,
    includeNotes: Boolean = true,
): List<WorkoutSession> {
    val filter = "w.status = 'done' AND w.deleted_at IS NULL" + if (id == null) "" else " AND w.id = ?"
    val args = if (id == null) emptyArray() else arrayOf<Any>(id)
    val sessions = linkedMapOf<String, SessionRows>()
    // Only tolerate a malformed converted workout while its original is still held for
    // verification. Never hide a failed write readback, a storage error or SQLite corruption.
    val verifying = id == null && verifyingOriginals()
    // Android can throw when a BLOB is read as a number or string, before the caller
    // can reject the value. Bound the cursor rows and check types in SQLite first.
    val charset = if (verifying) textCharset() else null
    fun number(column: String) = if (verifying) "CASE WHEN typeof($column)='integer' THEN $column END" else column
    fun text(column: String) = if (verifying) {
        "CASE WHEN typeof($column)='text' AND length(CAST($column AS BLOB))<=131072 THEN $column END"
    } else column
    fun freeText(column: String) = if (verifying) legacyBytes(column) else inlineText(column)
    fun Cursor.readText(index: Int, table: String, column: String, key: String): String? = when {
        isNull(index) -> largeText(table, column, key)
        charset != null -> getBlob(index).exactText(charset)
        else -> getString(index)
    }

    // Validate the same workouts for charts even when they do not display the notes.
    val notes = if (includeNotes || verifying) freeText("w.notes") else "''"
    val workoutId = text("w.id")
    val exerciseId = text("e.id")
    query(
        """SELECT $workoutId, ${number("w.session_key")}, ${number("w.performed_at")}, $notes,
                  ${number("w.details_incomplete")}, ${number("w.saved_at")}, ${text("w.local_date")},
                  ${text("w.zone")}, w.from_v3=1
           FROM workout w WHERE $filter ORDER BY w.performed_at DESC, w.session_key DESC""",
        args,
    ).use { rows ->
        while (rows.moveToNext()) {
            val uuid = rows.getString(0)
            val imported = verifying && rows.getInt(8) == 1
            val zone = rows.getString(7)
            val date = recordedDate(rows.getString(6), zone)
            val note = uuid?.let { rows.readText(3, "workout", "notes", it) }
            if (uuid == null || note == null || date == null || rows.isNull(1) ||
                rows.isNull(2) || rows.isNull(4) || rows.isNull(5)
            ) {
                check(imported) { "Unreadable workout header" }
                continue
            }
            sessions[uuid] = SessionRows(
                WorkoutSession(
                    id = rows.getLong(1),
                    performedAt = rows.getLong(2),
                    notes = if (includeNotes) note else "",
                    exercises = emptyList(),
                    hasUnreadableDetails = rows.getInt(4) != 0,
                    savedAt = rows.getLong(5),
                    localDate = date,
                    zoneId = zone,
                ),
                verifying = imported,
            )
        }
    }
    if (sessions.isEmpty()) return emptyList()

    val sets = mutableMapOf<String, MutableList<WorkoutSet>>()
    val children = "workout w JOIN workout_exercise e ON e.workout_id = w.id"
    query(
        """SELECT ${text("s.id")}, $exerciseId, ${number("s.load_thousandths")}, ${text("s.load_exact_text")},
                  ${number("s.reps")}, s.load_unit='lb' AND (s.load_thousandths IS NULL) != (s.load_exact_text IS NULL),
                  $workoutId, e.legacy_paused_bench AND s.original_position IS NOT NULL
           FROM $children JOIN set_entry s ON s.workout_exercise_id = e.id
           WHERE $filter AND e.deleted_at IS NULL AND s.deleted_at IS NULL AND s.done = 1
           ORDER BY e.id, s.position, s.id""",
        args,
    ).use { rows ->
        while (rows.moveToNext()) {
            val owner = rows.getString(6)
            val session = sessions[owner] ?: continue
            val weight = storedLoadOrNull(if (rows.isNull(2)) null else rows.getLong(2), rows.getString(3))
            val reps = rows.getLong(4)
            if (rows.isNull(0) || rows.isNull(1) || rows.getInt(5) != 1 ||
                weight == null || !weight.isFinite() || weight < 0 || reps !in 1..Int.MAX_VALUE
            ) {
                check(session.verifying) { "Unreadable workout set" }
                sessions.remove(owner)
                continue
            }
            if (rows.getInt(7) == 1) session.benchIds.add(rows.getString(0))
            sets.getOrPut(rows.getString(1)) { mutableListOf() }.add(
                WorkoutSet(weight, reps.toInt(), setId = rows.getString(0)),
            )
        }
    }
    query(
        "SELECT $exerciseId, $workoutId, ${freeText("e.recorded_name")} " +
            "FROM $children WHERE $filter AND e.deleted_at IS NULL ORDER BY e.workout_id, e.position, e.id",
        args,
    ).use { rows ->
        while (rows.moveToNext()) {
            val owner = rows.getString(1)
            val session = sessions[owner] ?: continue
            val occurrence = rows.getString(0)
            val exerciseSets = sets[occurrence]
            val name = occurrence?.let { rows.readText(2, "workout_exercise", "recorded_name", it) }
            if (exerciseSets == null || name.isNullOrBlank()) {
                // A legitimate empty legacy header has no exercise rows at all.
                check(session.verifying) { "Unreadable exercise or missing completed sets" }
                sessions.remove(owner)
                continue
            }
            session.exercises += WorkoutExercise(name, exerciseSets)
        }
    }
    return sessions.values.map {
        it.header.copy(exercises = it.exercises, legacyBench = it.benchIds.isNotEmpty(), legacyBenchSetIds = it.benchIds)
    }
}
