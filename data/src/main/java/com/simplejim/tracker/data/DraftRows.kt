package com.simplejim.tracker.data

import android.content.ContentValues
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.toWorkoutSetOrNull
import java.util.UUID

private data class DraftSetRow(val uuid: String, val position: Int, val input: DraftSet)

private data class DraftExerciseRow(
    val uuid: String,
    val position: Int,
    val name: String,
    val applyNameMerges: Boolean,
    val sets: LinkedHashMap<String, DraftSetRow> = linkedMapOf(),
)

private fun SupportSQLiteDatabase.existingRows(workoutId: String): LinkedHashMap<Long, DraftExerciseRow> {
    val rows = linkedMapOf<Long, DraftExerciseRow>()
    query(
        "SELECT id, draft_exercise_key, position, ${inlineText("recorded_name")}, apply_name_merges " +
            "FROM workout_exercise WHERE workout_id = ? ORDER BY position, id", arrayOf(workoutId),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            val uuid = cursor.getString(0)
            val row = DraftExerciseRow(
                uuid, cursor.getInt(2), requiredText(cursor, 3, "workout_exercise", "recorded_name", uuid),
                cursor.getInt(4) != 0,
            )
            check(!cursor.isNull(1) && rows.put(cursor.getLong(1), row) == null)
        }
    }
    query(
        "SELECT s.id, e.draft_exercise_key, s.position, ${inlineText("s.raw_load")}, ${inlineText("s.raw_reps")}, " +
            "${inlineText("s.draft_set_key")} FROM set_entry s JOIN workout_exercise e ON e.id = s.workout_exercise_id " +
            "WHERE e.workout_id = ? ORDER BY e.position, s.position, s.id", arrayOf(workoutId),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            val uuid = cursor.getString(0)
            val exercise = rows.getValue(cursor.getLong(1))
            val set = DraftSet(
                requiredText(cursor, 3, "set_entry", "raw_load", uuid),
                requiredText(cursor, 4, "set_entry", "raw_reps", uuid),
                requiredText(cursor, 5, "set_entry", "draft_set_key", uuid),
            )
            check(exercise.sets.put(set.id, DraftSetRow(uuid, cursor.getInt(2), set)) == null)
        }
    }
    return rows
}

internal fun SupportSQLiteDatabase.readDraftExercises(id: String): List<DraftExercise> =
    existingRows(id).map { (key, exercise) ->
        check(exercise.sets.isNotEmpty())
        DraftExercise(key, exercise.name, exercise.sets.values.map { it.input }, exercise.applyNameMerges)
    }.also { check(it.isNotEmpty()) }

internal fun SupportSQLiteDatabase.removeDraftRows(id: String) {
    delete("set_entry", "workout_exercise_id IN (SELECT id FROM workout_exercise WHERE workout_id = ?)", arrayOf(id))
    delete("workout_exercise", "workout_id = ?", arrayOf(id))
}

/** The migration and editor share the same representation of partial input. */
internal fun SupportSQLiteDatabase.draftRows(id: String, draft: WorkoutDraft, now: Long) {
    requireRestorable(draft.notes)
    for (exercise in draft.exercises) {
        requireRestorable(exercise.name)
        for (set in exercise.sets) {
            requireRestorable(set.id)
            requireRestorable(set.weight)
            requireRestorable(set.reps)
        }
    }
    syncRows(id, draft, now, completing = false)
}

// Do not acknowledge a new edit that the bounded reader could never reopen. A UTF-16
// code unit costs at most three bytes in UTF-8, so ordinary edits need no extra query.
private fun SupportSQLiteDatabase.requireRestorable(text: String) {
    if (text.length <= MAX_FIELD_BYTES / 3) return
    require(text.length <= MAX_FIELD_BYTES)
    query("SELECT length(CAST(? AS BLOB))", arrayOf(text)).use {
        check(it.moveToFirst())
        require(it.getLong(0) <= MAX_FIELD_BYTES)
    }
}

// validateForSave has already rejected partial placeholders and invalid completed values.
internal fun SupportSQLiteDatabase.saveDraftRows(id: String, draft: WorkoutDraft, now: Long) =
    syncRows(id, draft, now, completing = true)

private fun SupportSQLiteDatabase.syncRows(id: String, draft: WorkoutDraft, now: Long, completing: Boolean) {
    val previous = existingRows(id)
    require(draft.exercises.isNotEmpty())
    val active = linkedMapOf<Long, DraftExercise>()
    for (exercise in draft.exercises) {
        require(exercise.id > 0 && exercise.sets.isNotEmpty())
        if (completing && !exercise.hasInput()) continue
        val sets = if (completing) exercise.sets.filterNot { it.weight.isBlank() && it.reps.isBlank() } else exercise.sets
        require(sets.isNotEmpty() && sets.none { it.id.isBlank() } && sets.distinctBy { it.id }.size == sets.size)
        require(active.put(exercise.id, exercise.copy(sets = sets)) == null)
    }

    // Set keys in older drafts are unique only within the parent occurrence. Never reuse
    // another occurrence's UUID. Remove children first to satisfy restricted foreign keys.
    for ((key, old) in previous) {
        val keep = active[key]?.sets?.mapTo(mutableSetOf()) { it.id }.orEmpty()
        for ((setKey, set) in old.sets) {
            if (setKey !in keep) check(delete("set_entry", "id = ?", arrayOf(set.uuid)) == 1)
        }
        if (key !in active) check(delete("workout_exercise", "id = ?", arrayOf(old.uuid)) == 1)
    }

    active.values.forEachIndexed { position, exercise ->
        val old = previous[exercise.id]
        val uuid = old?.uuid ?: UUID.randomUUID().toString()
        val name = if (completing) exercise.nameForSave else exercise.name
        if (completing || old == null || old.name != name || old.position != position ||
            old.applyNameMerges != exercise.applyNameMerges
        ) {
            val definition = if (completing) exerciseFor(name, now) else null
            saveRow("workout_exercise", uuid, old == null, now, ContentValues().apply {
                put("workout_id", id)
                put("exercise_id", definition)
                put("position", position)
                put("draft_exercise_key", if (completing) null else exercise.id)
                put("recorded_name", name)
                put("apply_name_merges", exercise.applyNameMerges)
                put("legacy_paused_bench", false)
            })
        }
        exercise.sets.forEachIndexed { index, set ->
            val prior = old?.sets?.get(set.id)
            if (completing || prior == null || prior.position != index || prior.input != set) {
                val value = if (completing) requireNotNull(set.toWorkoutSetOrNull()) else null
                val load = value?.let { loadFields(it.weight) }
                saveRow("set_entry", prior?.uuid ?: UUID.randomUUID().toString(), prior == null, now, ContentValues().apply {
                    put("workout_exercise_id", uuid)
                    put("position", index)
                    put("draft_set_key", if (completing) null else set.id)
                    put("raw_load", if (completing) null else set.weight)
                    put("raw_reps", if (completing) null else set.reps)
                    put("load_thousandths", load?.first)
                    put("load_exact_text", load?.second)
                    put("load_unit", if (completing) "lb" else null)
                    put("reps", value?.reps)
                    put("warm_up", false)
                    put("done", completing)
                })
            }
        }
    }
}

private fun SupportSQLiteDatabase.saveRow(
    table: String,
    id: String,
    insertRow: Boolean,
    now: Long,
    values: ContentValues,
) {
    values.put("updated_at", now)
    if (insertRow) {
        values.put("created_at", now)
        values.put("id", id)
        check(insert(table, 0, values) != -1L)
    } else {
        check(update(table, 0, values, "id = ?", arrayOf(id)) == 1)
    }
}
