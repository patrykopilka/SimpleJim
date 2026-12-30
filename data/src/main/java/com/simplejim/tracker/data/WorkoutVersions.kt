package com.simplejim.tracker.data

import android.content.ContentValues
import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import java.security.MessageDigest
import java.util.UUID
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

internal val JSONObject.id: String get() = getString("id")
internal val JSONObject.weight: Double get() = storedLoad(
    if (isNull("load_thousandths")) null else getLong("load_thousandths"),
    if (isNull("load_exact_text")) null else getString("load_exact_text"),
)

internal class WorkoutVersion(
    val header: JSONObject,
    val exercises: List<JSONObject>,
    val sets: List<JSONObject>,
) {
    val revision: Long get() = if (header.isNull("revision")) 0 else header.getLong("revision")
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

private fun SupportSQLiteDatabase.captureRows(
    table: String, columns: List<String>, where: String, key: Any,
): List<JSONObject> {
    val projection = columns.joinToString(",") { if (it == "notes" || it == "recorded_name") inlineText(it) else it }
    return query("SELECT id,$projection FROM $table WHERE $where", arrayOf(key)).use { rows ->
        buildList {
            while (rows.moveToNext()) {
                val id = rows.getString(0)
                val row = JSONObject().put("id", id)
                columns.forEachIndexed { index, column ->
                    val field = index + 1
                    when (rows.getType(field)) {
                        Cursor.FIELD_TYPE_INTEGER -> row.put(column, rows.getLong(field))
                        Cursor.FIELD_TYPE_STRING -> row.put(column, rows.getString(field))
                        Cursor.FIELD_TYPE_NULL -> {
                            if (column == "notes" || column == "recorded_name") {
                                row.put(column, checkNotNull(largeText(table, column, id)))
                            } else row.put(column, JSONObject.NULL)
                        }
                        else -> error("Unexpected workout field type")
                    }
                }
                add(row)
            }
        }
    }
}

// Restore from an allowlist. The JSON cannot supply a table name, column name,
// parent link or SQL expression to a write.
private fun JSONObject.values(columns: List<String>) = ContentValues().also { result ->
    for (name in columns) {
        when (val value = get(name)) {
            JSONObject.NULL -> result.putNull(name)
            is String -> result.put(name, value)
            is Int -> result.put(name, value)
            is Long -> result.put(name, value)
            else -> error("Invalid workout change")
        }
    }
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
        .put("version", 1)
        .put("deletion", deletion)
        .put("workout", before.header)
        .put("exercises", JSONArray(before.exercises))
        .put("sets", JSONArray(before.sets))
        .toString()
    val change = UUID.randomUUID().toString()
    val id = before.header.id
    execSQL(
        """INSERT INTO change_log(id,entity,entity_id,before_json,changed_at,created_at,updated_at)
           VALUES (?,'workout',?,?,?,?,?)""",
        arrayOf<Any>(change, id, body, now, now, now),
    )
    val encoded = body.toByteArray(textCharset())
    return WorkoutUndo(before.header.getLong("session_key"), id, Math.addExact(before.revision, 1L),
        change, deletion, encoded.size, encoded.checksum())
}

private fun ByteArray.checksum() = MessageDigest.getInstance("SHA-256").digest(this)

internal fun SupportSQLiteDatabase.readLoggedWorkout(undo: WorkoutUndo): WorkoutVersion {
    val available = query(
        "SELECT 1 FROM change_log WHERE id=? AND entity='workout' AND entity_id=? AND deleted_at IS NULL",
        arrayOf(undo.changeId, undo.workoutId),
    ).use { it.moveToFirst() }
    if (!available) throw WorkoutRevisionConflict()
    // A workout can exceed both one CursorWindow and the limit for a single field.
    // Bound the read by the original size and reject a damaged log before any write.
    val body = checkNotNull(largeText("change_log", "before_json", undo.changeId, undo.byteCount))
    check(body.toByteArray(textCharset()).checksum().contentEquals(undo.checksum))
    val json = JSONObject(body)
    check(json.getInt("version") == 1 && json.getBoolean("deletion") == undo.deletion)
    fun rows(key: String) = json.getJSONArray(key).let { items -> List(items.length()) { items.getJSONObject(it) } }
    val before = WorkoutVersion(json.getJSONObject("workout"), rows("exercises"), rows("sets"))
    check(before.header.id == undo.workoutId && before.header.getLong("session_key") == undo.sessionId)
    check(before.revision == undo.revision - 1)
    return before
}
