package com.simplejim.tracker.data

import com.simplejim.tracker.model.WorkoutSession
import org.json.JSONException

// Legacy JSON fixture model. The active Room entities are in StorageRows.kt.
data class WorkoutSessionEntity(
    val id: Long,
    val performedAt: Long,
    val notes: String,
    val exercisesJson: String,
)

fun WorkoutSessionEntity.toDomainModel(): WorkoutSession {
    // One unreadable session must not prevent restoring an unrelated draft.
    val details = try {
        exercisesFromJson(exercisesJson)
    } catch (_: JSONException) {
        DecodedExercises(emptyList(), incomplete = true)
    }
    return WorkoutSession(
        id = id,
        performedAt = performedAt,
        notes = notes,
        exercises = details.exercises,
        hasUnreadableDetails = details.incomplete,
    )
}

fun WorkoutSession.toEntity(): WorkoutSessionEntity {
    require(!hasUnreadableDetails) { "Cannot save a partial history view" }
    return WorkoutSessionEntity(
        id = id,
        performedAt = performedAt,
        notes = notes,
        exercisesJson = exercises.toJsonString(),
    )
}