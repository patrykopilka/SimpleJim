package com.simplejim.tracker.data

import android.content.ContentValues
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.DraftValidation
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.hasUnpairedSurrogate
import com.simplejim.tracker.strength.strengthExerciseKey
import com.simplejim.tracker.toWorkoutSetOrNull
import com.simplejim.tracker.validateForSave
import com.simplejim.tracker.workoutPerformedAt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class WorkoutRevisionConflict : IllegalStateException("The saved workout has changed")

/** A copy that never occupies or writes to the autosaved draft slot. */
class WorkoutEdit internal constructor(
    val sessionId: Long,
    val draft: WorkoutDraft,
    val incomplete: Boolean,
    val localDate: LocalDate,
    val performedAt: Long,
    val savedAt: Long,
    val zoneId: String,
    internal val workoutId: String,
    internal val revision: Long,
    internal val exerciseIds: Map<Long, String>,
)

/** Opaque handle to one committed change. No personal content goes into UI messages. */
class WorkoutUndo internal constructor(
    val sessionId: Long,
    internal val workoutId: String,
    internal val revision: Long,
    internal val changeId: String,
    internal val deletion: Boolean,
    internal val byteCount: Int,
    internal val checksum: ByteArray,
)

suspend fun WorkoutRepository.openEdit(sessionId: Long): WorkoutEdit = transaction {
    requireRecoveryComplete()
    val version = captureWorkout(sessionId)
    val header = version.header
    val day = LocalDate.parse(header.getString("local_date"))
    val ids = mutableMapOf<Long, String>()
    val byExercise = version.sets.groupBy { it.getString("workout_exercise_id") }
    val rows = version.exercises.mapIndexed { index, occurrence ->
        // The UI handle identifies the same occurrence even after a removal or reorder.
        val handle = index + 1L
        ids[handle] = occurrence.id
        val sets = byExercise.getValue(occurrence.id).map { set ->
            check(set.getString("load_unit") == "lb")
            DraftSet(set.weight.toString(), set.getInt("reps").toString(), set.id)
        }
        DraftExercise(handle, occurrence.getString("recorded_name"), sets, applyNameMerges = false)
    }
    // Some legacy instants lie outside the date picker's range. An unrelated edit
    // must still preserve their original time and day.
    val draft = WorkoutDraft(header.getString("notes"), rows, day.takeIf { it.year in 1970..9999 })
    val incomplete = header.getInt("details_incomplete") != 0 || query(
        "SELECT 1 FROM legacy_unreadable WHERE workout_id=? AND source='workout_notes' AND resolved_at IS NULL",
        arrayOf(header.id),
    ).use { it.moveToFirst() }
    WorkoutEdit(
        sessionId, draft, incomplete, day, header.getLong("performed_at"), header.getLong("saved_at"),
        header.getString("zone"), header.id, version.revision, ids,
    )
}

suspend fun WorkoutRepository.saveEdit(edit: WorkoutEdit, draft: WorkoutDraft): WorkoutUndo =
    changeWorkout(edit, draft, Instant.now())

suspend fun WorkoutRepository.deleteWorkout(edit: WorkoutEdit): WorkoutUndo =
    changeWorkout(edit, null, Instant.now())

private suspend fun WorkoutRepository.changeWorkout(
    edit: WorkoutEdit, draft: WorkoutDraft?, tap: Instant,
): WorkoutUndo = transaction {
    requireRecoveryComplete()
    val before = captureWorkout(edit.sessionId)
    if (before.header.id != edit.workoutId || before.revision != edit.revision) throw WorkoutRevisionConflict()
    val now = tap.toEpochMilli()
    val undo = logWorkout(before, now, deletion = draft == null)
    val header = ContentValues().apply {
        put("updated_at", now)
        put("revision", undo.revision)
    }
    if (draft == null) {
        // Every reader joins to this workout. Its original children stay intact for restoration.
        header.put("deleted_at", now)
    } else {
        val emptyLegacy = before.exercises.isEmpty() && draft.exercises.none { it.hasInput() }
        require(emptyLegacy || draft.validateForSave() is DraftValidation.Ready)
        if (draft.notes != before.header.getString("notes")) {
            header.put("notes", checkedText(draft.notes.trim()))
        }
        if (draft.performedDate != edit.draft.performedDate) {
            val zone = ZoneId.of(edit.zoneId)
            val day = draft.performedDate ?: tap.atZone(zone).toLocalDate()
            if (day != edit.localDate) {
                val performed = requireNotNull(workoutPerformedAt(day, tap, zone))
                header.put("local_date", day.toString())
                header.put("performed_at", performed)
                // A newly selected past day is date-only, even when later than the
                // original save. The session key and creation time never change.
                header.put("saved_at", now)
            }
        }
        editExercises(before, edit, draft.exercises, now)
    }
    advanceWorkout(edit.workoutId, edit.revision, deleted = false, header)
    undo
}

suspend fun WorkoutRepository.undoWorkout(undo: WorkoutUndo) = transaction {
    requireRecoveryComplete()
    val before = readLoggedWorkout(undo)
    val now = System.currentTimeMillis()
    val header = before.headerValues().apply {
        putNull("deleted_at")
        put("updated_at", now)
        put("revision", Math.addExact(undo.revision, 1L))
    }
    advanceWorkout(undo.workoutId, undo.revision, undo.deletion, header)
    if (!undo.deletion) {
        // First hide the current rows, including anything added by the edit. Only
        // IDs in the old live version may return, never an earlier deleted sibling.
        hideExercises(undo.workoutId, now)
        restoreExercises(before, now)
    }
    check(update("change_log", 0, ContentValues().apply {
        put("deleted_at", now)
        put("updated_at", now)
    }, "id=? AND deleted_at IS NULL", arrayOf(undo.changeId)) == 1)
}

// Review writes advance the same revision, including Reset. Wall time alone cannot
// detect two saves in the same millisecond or a clock change.
private fun SupportSQLiteDatabase.advanceWorkout(
    id: String, revision: Long, deleted: Boolean, values: ContentValues,
) {
    val expected = if (deleted) "IS NOT NULL" else "IS NULL"
    val where = "id=? AND status='done' AND deleted_at $expected AND COALESCE(revision,0)=?"
    if (update("workout", 0, values, where, arrayOf<Any>(id, revision)) != 1) throw WorkoutRevisionConflict()
}

private fun SupportSQLiteDatabase.checkedText(text: String): String {
    require(!text.hasUnpairedSurrogate())
    if (text.length > MAX_FIELD_BYTES / 3) {
        require(text.length <= MAX_FIELD_BYTES && text.toByteArray(textCharset()).size <= MAX_FIELD_BYTES)
    }
    return text
}

private fun SupportSQLiteDatabase.editExercises(
    before: WorkoutVersion, edit: WorkoutEdit, rows: List<DraftExercise>, now: Long,
) {
    val occurrences = before.exercises.associateBy { it.id }
    val sets = before.sets.associateBy { it.id }
    val seenExercises = mutableSetOf<Long>()
    val seenSets = mutableSetOf<String>()
    hideExercises(edit.workoutId, now)
    rows.filter { it.hasInput() }.forEachIndexed { index, input ->
        require(seenExercises.add(input.id))
        val old = edit.exerciseIds[input.id]?.let { occurrences.getValue(it) }
        val id = old?.id ?: UUID.randomUUID().toString()
        val original = old?.getString("recorded_name")
        val name = if (original == input.name) original else checkedText(input.nameForSave)
        val changedLift = original == null || strengthExerciseKey(name) != strengthExerciseKey(original)
        writeChild("workout_exercise", "workout_id", edit.workoutId, id, old == null, now, ContentValues().apply {
            put("position", index)
            if (name != original) {
                put("recorded_name", name)
                put("exercise_id", exerciseFor(name, now))
                put("apply_name_merges", input.applyNameMerges)
            }
            if (changedLift) put("legacy_paused_bench", false)
        })
        val entered = input.sets.filterNot { it.weight.isBlank() && it.reps.isBlank() }
        entered.forEachIndexed { position, row ->
            require(row.id.isNotBlank() && seenSets.add(row.id))
            val prior = sets[row.id]
            require(prior == null || prior.getString("workout_exercise_id") == id)
            val value = requireNotNull(row.toWorkoutSetOrNull())
            val changed = prior == null || prior.weight.toBits() != value.weight.toBits() || prior.getInt("reps") != value.reps
            val values = ContentValues().apply {
                put("position", position)
                if (changed) {
                    val (scaled, exact) = loadFields(value.weight)
                    put("load_thousandths", scaled)
                    put("load_exact_text", exact)
                    put("load_unit", "lb")
                    put("reps", value.reps)
                }
                if (prior == null) {
                    put("warm_up", false)
                    put("done", true)
                }
                if (changed || changedLift) {
                    putNull("technique_ok")
                    putNull("to_failure")
                }
            }
            // The UI key for a new row is never used as its permanent database ID.
            writeChild("set_entry", "workout_exercise_id", id, prior?.id ?: UUID.randomUUID().toString(),
                prior == null, now, values)
        }
    }
}

private fun SupportSQLiteDatabase.hideExercises(id: String, now: Long) {
    val hidden = ContentValues().apply {
        put("updated_at", now)
        put("deleted_at", now)
    }
    val live = "workout_id=? AND deleted_at IS NULL"
    update("set_entry", 0, hidden,
        "deleted_at IS NULL AND workout_exercise_id IN (SELECT id FROM workout_exercise WHERE $live)", arrayOf(id))
    update("workout_exercise", 0, hidden, live, arrayOf(id))
}

internal fun SupportSQLiteDatabase.writeChild(
    table: String, parent: String, parentId: String, id: String, create: Boolean, now: Long, values: ContentValues,
) {
    values.put("updated_at", now)
    values.putNull("deleted_at")
    if (create) {
        values.put("id", id)
        values.put(parent, parentId)
        values.put("created_at", now)
        check(insert(table, 0, values) != -1L)
    } else {
        check(update(table, 0, values, "id=? AND $parent=?", arrayOf(id, parentId)) == 1)
    }
}
