package com.simplejim.tracker.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class WorkoutSet(
    val weight: Double,
    val reps: Int,
    val setId: String? = null,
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
    // Numeric keys can advance past the clock when saves collide.
    val savedAt: Long = id,
    val localDate: LocalDate? = null,
    val zoneId: String? = null,
    val legacyBench: Boolean = false,
) {
    fun day(zone: ZoneId): LocalDate =
        localDate ?: Instant.ofEpochMilli(performedAt).atZone(zone).toLocalDate()
}
