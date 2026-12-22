package com.simplejim.tracker

import com.simplejim.tracker.data.WorkoutSet
import java.util.UUID

data class DraftSet(
    val weight: String = "",
    val reps: String = "",
    val id: String = UUID.randomUUID().toString(),
)

// Treat a comma from a decimal keyboard as a decimal point. Reject an invalid edit
// as a whole instead of merging digits around a sign, unit or extra separator.
internal fun DraftSet.withWeightInput(input: String): DraftSet {
    val value = input.replace(',', '.')
    if (value.count { it == '.' } > 1 || value.any { it != '.' && it !in '0'..'9' }) return this
    return copy(weight = value)
}

internal fun DraftSet.withRepsInput(input: String): DraftSet =
    if (input.all { it in '0'..'9' }) copy(reps = input) else this

internal fun DraftSet.toWorkoutSetOrNull(): WorkoutSet? {
    val parsedWeight = weight.toDoubleOrNull() ?: return null
    val parsedReps = reps.toIntOrNull() ?: return null
    if (!parsedWeight.isFinite() || parsedWeight < 0 || parsedReps <= 0) return null
    return WorkoutSet(weight = parsedWeight, reps = parsedReps)
}

internal fun List<DraftSet>.withCopiedLastSet(): List<DraftSet> {
    val lastSet = lastOrNull() ?: return this
    return if (lastSet.toWorkoutSetOrNull() == null) this else this + DraftSet(lastSet.weight, lastSet.reps)
}
