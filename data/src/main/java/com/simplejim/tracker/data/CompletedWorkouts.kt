package com.simplejim.tracker.data

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import java.time.LocalDate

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

private class SessionRows(val header: WorkoutSession) {
    val benchIds = mutableSetOf<String>()
    val exercises = mutableListOf<WorkoutExercise>()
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
    val notes = if (includeNotes) inlineText("w.notes") else "''"
    query(
        "SELECT w.id, w.session_key, w.performed_at, $notes, w.details_incomplete, w.saved_at, w.local_date, w.zone " +
            "FROM workout w WHERE $filter ORDER BY w.performed_at DESC, w.session_key DESC",
        args,
    ).use { rows ->
        while (rows.moveToNext()) {
            val uuid = rows.getString(0)
            sessions[uuid] = SessionRows(
                WorkoutSession(
                    id = rows.getLong(1),
                    performedAt = rows.getLong(2),
                    notes = requiredText(rows, 3, "workout", "notes", uuid),
                    exercises = emptyList(),
                    hasUnreadableDetails = rows.getInt(4) != 0,
                    savedAt = rows.getLong(5),
                    localDate = LocalDate.parse(rows.getString(6)),
                    zoneId = rows.getString(7),
                ),
            )
        }
    }
    if (sessions.isEmpty()) return emptyList()

    val sets = mutableMapOf<String, MutableList<WorkoutSet>>()
    val children = "workout w JOIN workout_exercise e ON e.workout_id = w.id"
    query(
        "SELECT s.id, e.id, s.load_thousandths, s.load_exact_text, s.reps, s.load_unit, w.id, " +
            "e.legacy_paused_bench AND s.original_position IS NOT NULL " +
            "FROM $children JOIN set_entry s ON s.workout_exercise_id = e.id " +
            "WHERE $filter AND e.deleted_at IS NULL AND s.deleted_at IS NULL AND s.done = 1 " +
            "ORDER BY e.id, s.position, s.id",
        args,
    ).use { rows ->
        while (rows.moveToNext()) {
            check(rows.getString(5) == "lb")
            if (rows.getInt(7) == 1) sessions.getValue(rows.getString(6)).benchIds.add(rows.getString(0))
            val weight = storedLoad(if (rows.isNull(2)) null else rows.getLong(2), rows.getString(3))
            sets.getOrPut(rows.getString(1)) { mutableListOf() }.add(
                WorkoutSet(weight, rows.getInt(4), setId = rows.getString(0)),
            )
        }
    }
    query(
        "SELECT e.id, e.workout_id, ${inlineText("e.recorded_name")} " +
            "FROM $children WHERE $filter AND e.deleted_at IS NULL ORDER BY e.workout_id, e.position, e.id",
        args,
    ).use { rows ->
        while (rows.moveToNext()) {
            val exerciseId = rows.getString(0)
            val session = sessions.getValue(rows.getString(1))
            val name = requiredText(rows, 2, "workout_exercise", "recorded_name", exerciseId)
            session.exercises += WorkoutExercise(name, sets.getValue(exerciseId))
        }
    }
    return sessions.values.map {
        it.header.copy(exercises = it.exercises, legacyBench = it.benchIds.isNotEmpty(), legacyBenchSetIds = it.benchIds)
    }
}
