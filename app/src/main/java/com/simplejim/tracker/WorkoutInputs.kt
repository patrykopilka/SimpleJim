package com.simplejim.tracker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.simplejim.tracker.data.WorkoutEdit
import com.simplejim.tracker.data.WorkoutUndo
import com.simplejim.tracker.model.WorkoutSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The same Track controls target either the live draft or one temporary edit, never both. */
internal class WorkoutInputs(
    private val nextId: () -> Long,
    private val edit: (SimpleJimUiState.() -> SimpleJimUiState) -> Unit,
) {
    fun addExercise() = edit { copy(draftExercises = draftExercises + DraftExercise(id = nextId())) }

    fun addPresetExercise(name: String) = edit { copy(draftExercises = draftExercises.withPreset(name, nextId)) }

    fun removeExercise(id: Long) = edit {
        val remaining = draftExercises.filterNot { it.id == id }
        copy(draftExercises = remaining.ifEmpty { listOf(DraftExercise(id = nextId())) })
    }

    fun updateNotes(notes: String) = edit { copy(draftNotes = notes) }

    private fun update(id: Long, transform: (DraftExercise) -> DraftExercise) = edit {
        copy(draftExercises = draftExercises.map { if (it.id == id) transform(it) else it })
    }

    fun updateExerciseName(id: Long, name: String) = update(id) { it.withNameInput(name) }

    fun addSet(id: Long) = update(id) { it.copy(sets = it.sets + DraftSet()) }

    fun copyLastSet(id: Long) = update(id) { it.copy(sets = it.sets.withCopiedLastSet()) }

    fun removeLastSet(id: Long) = update(id) {
        if (it.sets.size > 1) it.copy(sets = it.sets.dropLast(1)) else it
    }

    fun removeSet(id: Long, setId: String) = update(id) { exercise ->
        if (exercise.sets.size > 1) exercise.copy(sets = exercise.sets.filterNot { it.id == setId }) else exercise
    }

    fun updateSetWeight(id: Long, setId: String, weight: String) = update(id) { exercise ->
        exercise.editSet(setId) { it.withWeightInput(weight) }
    }

    fun updateSetReps(id: Long, setId: String, reps: String) = update(id) { exercise ->
        exercise.editSet(setId) { it.withRepsInput(reps) }
    }
}

internal enum class WorkoutAction { Edit, Delete }

internal class WorkoutChange(val undo: WorkoutUndo, val deleted: Boolean)

/** Holds one version of one saved workout. It has no draft token or access to the autosave queue. */
internal class SavedWorkoutEditor(
    val original: WorkoutEdit,
    history: List<WorkoutSession>,
) {
    val zone: ZoneId = ZoneId.of(original.zoneId)
    private var nextId = (original.draft.exercises.maxOfOrNull { it.id } ?: 0L) + 1
    var state by mutableStateOf(
        SimpleJimUiState(
            draftReady = true, draftBusy = false, history = history, historyReady = true,
            draftExercises = original.draft.exercises,
            draftNotes = original.draft.notes,
            draftDate = original.draft.performedDate,
        ),
    )
        private set
    var stale by mutableStateOf(false)
    val changed get() = state.currentDraft() != original.draft
    val inputs = WorkoutInputs({ nextId++ }) { update ->
        if (!state.draftBusy) state = state.update().copy(validationMessage = null)
    }

    fun selectDate(date: LocalDate?) {
        val now = Instant.now()
        val day = date ?: now.atZone(zone).toLocalDate()
        val valid = workoutPerformedAt(day, now, zone) != null
        state = if (valid) state.copy(draftDate = day, validationMessage = null)
        else state.copy(validationMessage = INVALID_WORKOUT_DATE)
    }

    fun prepare(): WorkoutDraft? {
        val draft = state.currentDraft()
        // A partially readable legacy workout can have no readable exercises at all.
        if (original.draft.exercises.isEmpty() && draft.exercises.none { it.hasInput() }) {
            return draft.copy(exercises = emptyList())
        }
        val result = draft.validateForSave()
        if (result is DraftValidation.Invalid) {
            state = state.copy(validationMessage = result.message)
            return null
        }
        return draft
    }

    fun setBusy(busy: Boolean) {
        state = state.copy(draftBusy = busy)
    }
}
