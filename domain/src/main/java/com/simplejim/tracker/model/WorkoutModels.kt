package com.simplejim.tracker.model

data class WorkoutSet(
    val weight: Double,
    val reps: Int,
)

data class WorkoutExercise(
    val name: String,
    val sets: List<WorkoutSet>,
)

data class WorkoutSession(
    val id: Long,
    val performedAt: Long,
    val notes: String,
    val exercises: List<WorkoutExercise>,
    // Read-only flag. An incomplete display must never become a new workout.
    val hasUnreadableDetails: Boolean = false,
)
