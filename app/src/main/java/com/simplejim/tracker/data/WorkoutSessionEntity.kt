package com.simplejim.tracker.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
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
    return WorkoutSession(
        id = id,
        performedAt = performedAt,
        notes = notes,
        // One unreadable session must not prevent restoring an unrelated draft.
        // Keep its date and notes visible. Never persist this display fallback.
        exercises = try {
            exercisesFromJson(exercisesJson)
        } catch (_: JSONException) {
            emptyList()
        },
    )
}

fun WorkoutSession.toEntity(): WorkoutSessionEntity {
    return WorkoutSessionEntity(
        id = id,
        performedAt = performedAt,
        notes = notes,
        exercisesJson = exercises.toJsonString(),
    )
}