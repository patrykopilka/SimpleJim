package com.simplejim.tracker.data

import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

// Snapshot every editable column of each live row. Unedited metadata, original
// positions and recovery links stay on the same permanent rows throughout.
private val headerFields = listOf("notes", "local_date", "saved_at", "performed_at")
private val occurrenceFields = listOf(
    "position", "recorded_name", "exercise_id", "apply_name_merges", "legacy_paused_bench",
)
private val setFields = listOf(
    "position", "load_thousandths", "load_exact_text", "load_unit", "reps", "technique_ok", "to_failure",
)

internal val JSONObject.weight: Double get() = storedLoad(
    if (isNull("load_thousandths")) null else getLong("load_thousandths"),
    if (isNull("load_exact_text")) null else getString("load_exact_text"),
)

internal class WorkoutVersion(
    val header: JSONObject,
    val exercises: List<JSONObject>,
    val sets: List<JSONObject>,
) {
    val revision: Long get() = header.revision
    fun headerValues() = header.values(headerFields)
}

internal fun SupportSQLiteDatabase.captureWorkout(sessionId: Long): WorkoutVersion {
    val header = captureRows(
        "workout", headerFields + listOf("session_key", "zone", "details_incomplete", "revision"),
        "session_key=? AND status='done' AND deleted_at IS NULL", sessionId,
    ).singleOrNull() ?: throw WorkoutRevisionConflict()
    val live = "workout_id=? AND deleted_at IS NULL"
    val exercises = captureRows("workout_exercise", occurrenceFields, "$live ORDER BY position,id", header.id)
    val sets = captureRows(
        "set_entry", setFields + "workout_exercise_id",
        "workout_exercise_id IN (SELECT id FROM workout_exercise WHERE $live) " +
            "AND deleted_at IS NULL AND done=1 ORDER BY workout_exercise_id,position,id",
        header.id,
    )
    return WorkoutVersion(header, exercises, sets)
}

internal fun SupportSQLiteDatabase.restoreExercises(version: WorkoutVersion, now: Long) {
    for (exercise in version.exercises) {
        writeChild("workout_exercise", "workout_id", version.header.id, exercise.id,
            false, now, exercise.values(occurrenceFields))
    }
    for (set in version.sets) {
        writeChild("set_entry", "workout_exercise_id", set.getString("workout_exercise_id"), set.id,
            false, now, set.values(setFields))
    }
}

internal fun SupportSQLiteDatabase.logWorkout(before: WorkoutVersion, now: Long, deletion: Boolean): WorkoutUndo {
    val body = JSONObject()
        .put("workout", before.header)
        .put("exercises", JSONArray(before.exercises))
        .put("sets", JSONArray(before.sets))
    return WorkoutUndo(before.header.getLong("session_key"), logChange("workout", body, now, deletion))
}

internal fun SupportSQLiteDatabase.readLoggedWorkout(undo: WorkoutUndo): WorkoutVersion {
    val json = readChange("workout", undo.change)
    fun rows(key: String) = json.getJSONArray(key).let { items -> List(items.length()) { items.getJSONObject(it) } }
    val before = WorkoutVersion(json.getJSONObject("workout"), rows("exercises"), rows("sets"))
    check(before.header.getLong("session_key") == undo.sessionId)
    return before
}
