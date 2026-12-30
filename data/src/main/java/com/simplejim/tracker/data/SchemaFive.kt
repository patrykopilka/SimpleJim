package com.simplejim.tracker.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

@Entity(tableName = "change_log")
internal class ChangeRow(
    @PrimaryKey val id: String,
    val entity: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "before_json") val beforeJson: String,
    @ColumnInfo(name = "changed_at") val changedAt: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

/** One local checkpoint. Never infer success from the absence of an old file. */
@Entity(tableName = "recovery_state")
internal class RecoveryRow(
    @PrimaryKey val id: String,
    val phase: String,
    @ColumnInfo(name = "pending_files") val pendingFiles: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

internal fun SupportSQLiteDatabase.initializeRecovery(phase: String) {
    val now = System.currentTimeMillis()
    execSQL(
        "INSERT INTO recovery_state(id, phase, created_at, updated_at) VALUES(?,?,?,?)",
        arrayOf<Any>(UUID.randomUUID().toString(), phase, now, now),
    )
}

internal object UpgradeToFive : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE change_log (id TEXT NOT NULL, entity TEXT NOT NULL, entity_id TEXT NOT NULL,
               before_json TEXT NOT NULL, changed_at INTEGER NOT NULL, created_at INTEGER NOT NULL,
               updated_at INTEGER NOT NULL, deleted_at INTEGER, PRIMARY KEY(id))""",
        )
        db.execSQL(
            """CREATE TABLE recovery_state (id TEXT NOT NULL, phase TEXT NOT NULL, pending_files TEXT,
               created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, PRIMARY KEY(id))""",
        )
        // An installation created directly on v4 has no originals, even if there are stray preferences.
        // Partial evidence is never a fresh installation. Leave the comparison to retryable cleanup.
        val imported = db.query(
            """SELECT EXISTS(SELECT 1 FROM sqlite_master WHERE type='table'
                   AND name IN ('workout_sessions','workout_draft','cardio_entries'))
               OR EXISTS(SELECT 1 FROM workout WHERE from_v3=1)
               OR EXISTS(SELECT 1 FROM cardio_entry WHERE from_v3=1)
               OR EXISTS(SELECT 1 FROM legacy_unreadable)""",
        ).use { it.moveToFirst() && it.getInt(0) != 0 }
        db.initializeRecovery(if (imported) "verify" else "ready")
    }
}
