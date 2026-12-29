package com.simplejim.tracker

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.standards.newExerciseName
import java.time.LocalDate

data class DraftExercise(
    val id: Long,
    val name: String = "",
    val sets: List<DraftSet> = listOf(DraftSet()),
    val applyNameMerges: Boolean = true,
) {
    // Preserve the text while typing. A longer custom name can start with a known alias.
    val nameForSave: String
        get() = if (applyNameMerges) newExerciseName(name.trim()) else name.trim()

    fun hasInput() = name.isNotBlank() || sets.any { it.weight.isNotBlank() || it.reps.isNotBlank() }

    fun withNameInput(input: String): DraftExercise =
        if (name == input) this else copy(name = input, applyNameMerges = true)
}

fun WorkoutExercise.repeatAsDraft(id: Long) = DraftExercise(
    id = id,
    name = newExerciseName(name),
    sets = sets.map { DraftSet(it.weight.toString(), it.reps.toString()) },
)

fun DraftExercise.editSet(setId: String, update: (DraftSet) -> DraftSet): DraftExercise =
    copy(sets = sets.map { if (it.id == setId) update(it) else it })

fun List<DraftExercise>.withPreset(name: String, nextId: () -> Long): List<DraftExercise> {
    val preset = newExerciseName(name)
    val last = lastOrNull()
    val set = last?.sets?.singleOrNull()
    return if (last != null && last.name.isEmpty() && set != null && set.weight.isEmpty() && set.reps.isEmpty()) {
        dropLast(1) + last.withNameInput(preset)
    } else {
        this + DraftExercise(id = nextId(), name = preset)
    }
}

data class WorkoutDraft(
    val notes: String,
    val exercises: List<DraftExercise>,
    // Null follows the clock at save time, even after an overnight draft restore.
    val performedDate: LocalDate? = null,
) {
    init {
        require(performedDate == null || performedDate.year in 1970..9999) { "Invalid workout date" }
    }

    fun hasMeaningfulInput(): Boolean = performedDate != null || notes.isNotBlank() || exercises.any { it.hasInput() }
}

sealed interface DraftValidation {
    data class Ready(val exercises: List<WorkoutExercise>) : DraftValidation
    data class Invalid(val message: String) : DraftValidation
}

fun WorkoutDraft.validateForSave(): DraftValidation {
    // Committing clears the entire draft. Only completely blank placeholders may be skipped.
    val completed = mutableListOf<WorkoutExercise>()
    for ((index, exercise) in exercises.withIndex()) {
        val name = exercise.nameForSave
        val number = index + 1
        val sets = mutableListOf<WorkoutSet>()
        for ((setIndex, row) in exercise.sets.withIndex()) {
            if (row.weight.isBlank() && row.reps.isBlank()) continue
            if (name.isEmpty()) return DraftValidation.Invalid("Name exercise $number before saving.")
            val set = row.toWorkoutSetOrNull() ?: return DraftValidation.Invalid(
                "Exercise $number, set ${setIndex + 1} needs a weight of 0 or more and at least 1 rep. " +
                    "Complete it or clear both fields.",
            )
            sets.add(set)
        }
        if (name.isEmpty()) continue
        if (sets.isEmpty()) return DraftValidation.Invalid("Add a set to exercise $number or clear its name.")
        completed.add(WorkoutExercise(name, sets))
    }
    return if (completed.isEmpty()) {
        DraftValidation.Invalid("Add at least one named exercise with valid weight and reps before saving.")
    } else {
        DraftValidation.Ready(completed)
    }
}
