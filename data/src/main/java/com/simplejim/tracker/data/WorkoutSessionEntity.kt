package com.simplejim.tracker.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.simplejim.tracker.model.WorkoutSession
import org.json.JSONException

@Entity(tableName = "workout_sessions")
data class WorkoutSessionEntity(
    @PrimaryKey
    val id: Long,
    @ColumnInfo(name = "performed_at")
    val performedAt: Long,
    val notes: String,
    @ColumnInfo(name = "exercises_json")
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