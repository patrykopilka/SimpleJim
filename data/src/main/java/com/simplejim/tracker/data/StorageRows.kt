package com.simplejim.tracker.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "exercise",
    indices = [
        Index(value = ["strength_key"], unique = true),
        Index(value = ["catalog_key"], unique = true),
        Index(value = ["name"]),
    ],
)
internal class ExerciseRow(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "strength_key") val strengthKey: String,
    @ColumnInfo(name = "catalog_key") val catalogKey: String?,
    val kind: String?,
    @ColumnInfo(name = "load_rule") val loadRule: String?,
    @ColumnInfo(name = "unit_override") val unitOverride: String?,
    @ColumnInfo(name = "weight_step") val weightStep: Long?,
    @ColumnInfo(name = "rest_seconds") val restSeconds: Long?,
    val notes: String?,
    val archived: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(
    tableName = "exercise_alias",
    foreignKeys = [
        ForeignKey(
            entity = ExerciseRow::class, parentColumns = ["id"], childColumns = ["exercise_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["normalized_name", "exercise_id"], unique = true),
        Index(value = ["exercise_id"]),
    ],
)
internal class ExerciseAliasRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String,
    @ColumnInfo(name = "exercise_id") val exerciseId: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(
    tableName = "workout",
    indices = [
        Index(value = ["session_key"], unique = true),
        Index(value = ["draft_slot"], unique = true),
        Index(value = ["status", "deleted_at", "performed_at", "session_key"]),
        Index(value = ["local_date"]),
    ],
)
internal class WorkoutRow(
    @PrimaryKey val id: String,
    val status: String,
    @ColumnInfo(name = "from_v3") val fromV3: Boolean,
    @ColumnInfo(name = "session_key") val sessionKey: Long?,
    @ColumnInfo(name = "saved_at") val savedAt: Long?,
    @ColumnInfo(name = "performed_at") val performedAt: Long?,
    @ColumnInfo(name = "local_date") val localDate: String?,
    val zone: String?,
    @ColumnInfo(name = "zone_inferred") val zoneInferred: Boolean,
    @ColumnInfo(name = "started_at") val startedAt: Long?,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    val name: String?,
    val notes: String,
    @ColumnInfo(name = "details_incomplete") val detailsIncomplete: Boolean,
    @ColumnInfo(name = "draft_slot") val draftSlot: Long?,
    @ColumnInfo(name = "draft_state") val draftState: String?,
    val revision: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(
    tableName = "workout_exercise",
    foreignKeys = [
        ForeignKey(
            entity = ExerciseRow::class, parentColumns = ["id"], childColumns = ["exercise_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = WorkoutRow::class, parentColumns = ["id"], childColumns = ["workout_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["workout_id", "position", "id"]),
        Index(value = ["exercise_id"]),
    ],
)
internal class WorkoutExerciseRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "workout_id") val workoutId: String,
    @ColumnInfo(name = "exercise_id") val exerciseId: String?,
    val position: Long,
    @ColumnInfo(name = "original_position") val originalPosition: Long?,
    @ColumnInfo(name = "draft_exercise_key") val draftExerciseKey: Long?,
    @ColumnInfo(name = "recorded_name") val recordedName: String,
    @ColumnInfo(name = "apply_name_merges") val applyNameMerges: Boolean,
    @ColumnInfo(name = "legacy_paused_bench") val legacyPausedBench: Boolean,
    @ColumnInfo(name = "superset_key") val supersetKey: String?,
    val notes: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(
    tableName = "set_entry",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutExerciseRow::class, parentColumns = ["id"], childColumns = ["workout_exercise_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["workout_exercise_id", "position", "id"]),
    ],
)
internal class SetEntryRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "workout_exercise_id") val workoutExerciseId: String,
    val position: Long,
    @ColumnInfo(name = "original_position") val originalPosition: Long?,
    @ColumnInfo(name = "draft_set_key") val draftSetKey: String?,
    @ColumnInfo(name = "load_thousandths") val loadThousandths: Long?,
    @ColumnInfo(name = "load_exact_text") val loadExactText: String?,
    @ColumnInfo(name = "load_unit") val loadUnit: String?,
    @ColumnInfo(name = "raw_load") val rawLoad: String?,
    @ColumnInfo(name = "raw_reps") val rawReps: String?,
    val reps: Long?,
    @ColumnInfo(name = "load_kind") val loadKind: String?,
    @ColumnInfo(name = "duration_s") val durationS: Long?,
    val side: String?,
    @ColumnInfo(name = "warm_up") val warmUp: Boolean,
    @ColumnInfo(name = "reps_left") val repsLeft: Long?,
    val done: Boolean,
    val note: String?,
    @ColumnInfo(name = "technique_ok") val techniqueOk: Boolean?,
    @ColumnInfo(name = "to_failure") val toFailure: Boolean?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(
    tableName = "cardio_entry",
    indices = [
        Index(value = ["entry_key"], unique = true),
        Index(value = ["recorded_at", "entry_key"]),
        Index(value = ["local_date"]),
    ],
)
internal class CardioEntryRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "entry_key") val entryKey: String,
    @ColumnInfo(name = "from_v3") val fromV3: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    val kind: String,
    @ColumnInfo(name = "duration_seconds") val durationSeconds: Long,
    @ColumnInfo(name = "distance_thousandths") val distanceThousandths: Long?,
    @ColumnInfo(name = "distance_unit") val distanceUnit: String?,
    @ColumnInfo(name = "incline_thousandths") val inclineThousandths: Long?,
    @ColumnInfo(name = "floor_thousandths") val floorThousandths: Long?,
    @ColumnInfo(name = "level_thousandths") val levelThousandths: Long?,
    @ColumnInfo(name = "local_date") val localDate: String,
    val zone: String,
    @ColumnInfo(name = "zone_inferred") val zoneInferred: Boolean,
    val notes: String?,
    val counts: Boolean,
    val confirmed: Boolean,
    @ColumnInfo(name = "all_out") val allOut: Boolean,
    val source: String,
    @ColumnInfo(name = "source_key") val sourceKey: String?,
    @ColumnInfo(name = "details_incomplete") val detailsIncomplete: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
    @ColumnInfo(defaultValue = "0") val revision: Long = 0,
    @ColumnInfo(name = "has_time", defaultValue = "1") val hasTime: Boolean = true,
)

@Entity(
    tableName = "legacy_unreadable",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutRow::class, parentColumns = ["id"], childColumns = ["workout_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = CardioEntryRow::class, parentColumns = ["id"], childColumns = ["cardio_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["source", "original_key", "part"], unique = true),
        Index(value = ["workout_id"]),
        Index(value = ["cardio_id"]),
        Index(value = ["source", "resolved_at"]),
    ],
)
internal class LegacyUnreadableRow(
    @PrimaryKey val id: String,
    val source: String,
    @ColumnInfo(name = "original_key") val originalKey: String,
    val part: Long,
    @ColumnInfo(name = "part_count") val partCount: Long,
    @ColumnInfo(name = "byte_count") val byteCount: Long,
    val payload: ByteArray,
    val encoding: String,
    val reason: String,
    @ColumnInfo(name = "workout_id") val workoutId: String?,
    @ColumnInfo(name = "cardio_id") val cardioId: String?,
    @ColumnInfo(name = "resolved_at") val resolvedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)
