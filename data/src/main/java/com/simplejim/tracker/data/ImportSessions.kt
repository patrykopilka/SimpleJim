package com.simplejim.tracker.data

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import org.json.JSONException

private const val INSERT_SET = """INSERT INTO set_entry
    (id, workout_exercise_id, position, original_position, load_thousandths, load_exact_text,
     load_unit, reps, warm_up, done, created_at, updated_at)
    VALUES(?,?,?,?,?,?,'lb',?,0,1,?,?)"""

// Do not call getString on a legacy value until its type and encoding are known.
// Read larger fields separately in bounded slices.
private fun legacyBytes(column: String) =
    "CASE WHEN typeof($column)='text' AND length(CAST($column AS BLOB))<=131072 THEN CAST($column AS BLOB) END"

internal fun SupportSQLiteDatabase.migrateSessions(zone: ZoneId, now: Long) {
    val charset = textCharset()
    val source = """SELECT id,CASE WHEN typeof(performed_at)='integer' THEN performed_at END,
                           ${legacyBytes("notes")},${legacyBytes("exercises_json")}
                    FROM workout_sessions ORDER BY id"""
    compileStatement(INSERT_SET).use { insert ->
        query(source).use { rows ->
            while (rows.moveToNext()) {
                val key = rows.getLong(0)
                if (rows.isNull(1)) {
                    preserveUntimedSession(key, now)
                    continue
                }
                val date = Instant.ofEpochMilli(rows.getLong(1)).atZone(zone).toLocalDate()
                fun text(index: Int, column: String) = if (rows.isNull(index)) {
                    largeText("workout_sessions", column, key)
                } else {
                    rows.getBlob(index).exactText(charset)
                }
                val readableNote = text(2, "notes") != null
                val raw = text(3, "exercises_json")
                val decoded = try {
                    raw?.let(::exercisesFromJson)
                } catch (_: JSONException) {
                    null
                } ?: DecodedExercises(emptyList(), true)
                val id = UUID.randomUUID().toString()
                execSQL(
                    """INSERT INTO workout (id,status,from_v3,session_key,saved_at,performed_at,local_date,
                           zone,zone_inferred,notes,details_incomplete,created_at,updated_at)
                       SELECT ?,'done',1,id,id,performed_at,?,?,1,
                           CASE WHEN ? THEN notes ELSE '' END,?,?,?
                       FROM workout_sessions WHERE id=?""",
                    arrayOf<Any>(id, date.toString(), zone.id, readableNote, decoded.incomplete, now, now, key),
                )
                if (!readableNote) {
                    preserveColumn("workout_sessions", "notes", key, "unreadable or oversized note", now, id, source = "workout_notes")
                }
                if (decoded.incomplete) {
                    preserveColumn("workout_sessions", "exercises_json", key, "incomplete exercises", now, id)
                }
                importExercises(id, decoded, now, insert)
                verifyExercises(id, decoded)
            }
        }
    }
    verifySessions()
}

// Without a usable time we cannot place the workout in history, infer its day,
// or match reviews. The old integer key ties all three original fields together.
private fun SupportSQLiteDatabase.preserveUntimedSession(key: Long, now: Long) {
    preserveInvalidNumber("workout_sessions", "performed_at", key, "workout_performed_at", now)
    val reason = "unreadable workout time"
    preserveColumn("workout_sessions", "notes", key, reason, now, source = "workout_notes")
    preserveColumn("workout_sessions", "exercises_json", key, reason, now)
}

private fun SupportSQLiteDatabase.verifySessions() {
    // A quarantined row must have all three original fields and no active workout.
    query(
        """SELECT 1 FROM workout_sessions o LEFT JOIN workout w ON w.session_key=o.id
           WHERE typeof(o.performed_at)!='integer' AND (w.id IS NOT NULL OR
             (SELECT count(*) FROM legacy_unreadable r WHERE r.original_key=CAST(o.id AS TEXT)
              AND r.source IN ('workout_performed_at','workout_notes','workout_sessions')
              AND r.part=0 AND r.workout_id IS NULL) != 3) LIMIT 1""",
    ).use { check(!it.moveToFirst()) { "Workout recovery verification failed" } }
    // Compare raw note bytes (including embedded zeros), both times and the original numeric key.
    query(
        """SELECT 1 FROM workout_sessions o LEFT JOIN workout w ON w.session_key=o.id
           WHERE typeof(o.performed_at)='integer' AND (
             w.id IS NULL OR w.saved_at!=o.id OR w.performed_at!=o.performed_at OR w.from_v3!=1
             OR (CAST(o.notes AS BLOB)!=CAST(w.notes AS BLOB) AND (w.notes!='' OR NOT EXISTS
                 (SELECT 1 FROM legacy_unreadable r WHERE r.workout_id=w.id AND r.source='workout_notes' AND r.part=0)))
             OR (w.details_incomplete=1 AND NOT EXISTS (SELECT 1 FROM legacy_unreadable r
                 WHERE r.workout_id=w.id AND r.source='workout_sessions' AND r.part=0))) LIMIT 1""",
    ).use { check(!it.moveToFirst()) { "Workout verification failed" } }
}

private fun SupportSQLiteDatabase.importExercises(
    workoutId: String,
    decoded: DecodedExercises,
    now: Long,
    insert: SupportSQLiteStatement,
) {
    decoded.exercises.forEachIndexed { position, exercise ->
        val original = decoded.positions[position]
        val occurrence = UUID.randomUUID().toString()
        execSQL(
            """INSERT INTO workout_exercise (id,workout_id,exercise_id,position,original_position,
                   recorded_name,apply_name_merges,legacy_paused_bench,created_at,updated_at)
               VALUES(?,?,?,?,?,?,0,0,?,?)""",
            arrayOf<Any>(occurrence, workoutId, exerciseFor(exercise.name, now), position,
                original.exercise, exercise.name, now, now),
        )
        exercise.sets.forEachIndexed { index, set ->
            val (scaled, exact) = loadFields(set.weight)
            insert.clearBindings()
            insert.bindString(1, UUID.randomUUID().toString())
            insert.bindString(2, occurrence)
            insert.bindLong(3, index.toLong())
            insert.bindLong(4, original.sets[index].toLong())
            if (scaled != null) insert.bindLong(5, scaled)
            if (exact != null) insert.bindString(6, exact)
            insert.bindLong(7, set.reps.toLong())
            insert.bindLong(8, now)
            insert.bindLong(9, now)
            check(insert.executeInsert() != -1L)
        }
    }
}

// Verify actual stored values against the single v3 decode before releasing this session.
private fun SupportSQLiteDatabase.verifyExercises(id: String, decoded: DecodedExercises) {
    query(
        """SELECT e.id,e.position,e.original_position,${inlineText("e.recorded_name")},
                  s.position,s.original_position,s.load_thousandths,s.load_exact_text,s.load_unit,s.reps,s.done,s.warm_up
           FROM workout_exercise e LEFT JOIN set_entry s ON s.workout_exercise_id=e.id
           WHERE e.workout_id=? ORDER BY e.position,s.position""",
        arrayOf(id),
    ).use { rows ->
        decoded.exercises.forEachIndexed { position, exercise ->
            val original = decoded.positions[position]
            exercise.sets.forEachIndexed { index, set ->
                check(rows.moveToNext() && rows.getInt(1) == position && rows.getInt(2) == original.exercise)
                if (index == 0) {
                    check(requiredText(rows, 3, "workout_exercise", "recorded_name", rows.getString(0)) == exercise.name)
                }
                check(rows.getInt(4) == index && rows.getInt(5) == original.sets[index])
                val load = storedLoad(if (rows.isNull(6)) null else rows.getLong(6), rows.getString(7))
                check(load.toBits() == set.weight.toBits() && rows.getString(8) == "lb" && rows.getInt(9) == set.reps)
                check(rows.getInt(10) == 1 && rows.getInt(11) == 0)
            }
        }
        check(!rows.moveToNext())
    }
}
