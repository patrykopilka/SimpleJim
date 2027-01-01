package com.simplejim.tracker.data

import android.content.ContentValues
import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.cardio.CardioEntry
import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate

private const val DAY = 86_400_000L
private const val WINDOW = 30 * DAY

// Always use elapsed time since deletion, even for a backdated workout or a restored backup.
internal fun deletionCutoff(now: Long): Long = Math.subtractExact(now, WINDOW)

data class DeletedWorkout(
    val firstExercise: String?,
    val exerciseCount: Int,
    val setCount: Int,
    val incomplete: Boolean,
)

/** A damaged header has no activity payload. It cannot authorize a restore. */
data class DeletedActivity(
    val id: String,
    val revision: Long,
    val deletedAt: Long,
    val date: LocalDate?,
    val workout: DeletedWorkout? = null,
    val cardio: CardioEntry? = null,
) {
    fun daysLeft(now: Long): Int = when {
        now <= deletedAt -> 30
        deletedAt <= deletionCutoff(now) -> 0
        else -> 30 - ((now - deletedAt) / DAY).toInt()
    }
}

class RecentlyDeleted(
    private val database: WorkoutDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    constructor(context: Context) : this(WorkoutDatabase.getInstance(context))

    private suspend fun <T> transaction(block: SupportSQLiteDatabase.(Long) -> T): T =
        database.withTransaction {
            val db = database.openHelper.writableDatabase
            db.requireRecoveryComplete()
            db.block(clock.millis())
        }

    suspend fun entries(): List<DeletedActivity> = transaction { now ->
        val cutoff = deletionCutoff(now)
        (deletedWorkouts(cutoff) + deletedCardio(cutoff))
            .sortedWith(compareByDescending<DeletedActivity> { it.deletedAt }.thenBy { it.id })
    }

    /** Only on a safe foreground opening. Expiry in the list never depends on cleanup succeeding. */
    suspend fun cleanup(): Int = transaction { now ->
        val removed = purgeExpired(deletionCutoff(now))
        if (removed > 0) markBackupPending()
        removed
    }

    suspend fun restore(item: DeletedActivity) = transaction { now ->
        if (item.daysLeft(now) == 0 || item.revision !in 1..Long.MAX_VALUE - 3 ||
            item.date == null || (item.workout == null) == (item.cardio == null)
        ) throw WorkoutRevisionConflict()

        // Only the parent was hidden. Replaying a snapshot could incorrectly resurrect a
        // removed set or replace newer fields with values missing from an old log format.
        val workout = item.workout != null
        val table = if (workout) "workout" else "cardio_entry"
        val entity = if (workout) "workout" else "cardio"
        val scope = if (workout) "status='done'" else "entry_key=?"
        val args = mutableListOf<Any>(item.id, item.revision, item.deletedAt)
        item.cardio?.let { args.add(it.id) }
        val changed = update(table, 0, ContentValues().apply {
            putNull("deleted_at")
            put("updated_at", now)
            put("revision", item.revision + 1)
        }, "id=? AND revision=? AND deleted_at=? AND $scope", args.toTypedArray())
        if (changed != 1) throw WorkoutRevisionConflict()

        // Hidden data isn't exercised by the ordinary history readers. Roll back if
        // making this row visible would prevent a subsequent open of History.
        if (workout) {
            val saved = completedSessions(item.id).single()
            check(saved.localDate == item.date)
        } else {
            val expected = checkNotNull(item.cardio)
            check(savedCardio(expected.id).single() == expected.copy(revision = item.revision + 1))
        }
        // All earlier Undo actions for this same record are now stale. Keep their
        // history, without trusting or decoding their JSON to decide what to restore.
        update("change_log", 0, ContentValues().apply {
            put("deleted_at", now)
            put("updated_at", now)
        }, "entity=? AND entity_id=? AND deleted_at IS NULL", arrayOf(entity, item.id))
        markBackupPending()
    }
}

private fun SupportSQLiteDatabase.deletedWorkouts(cutoff: Long): List<DeletedActivity> {
    // Never read long notes, recovery material or earlier versions to render this list.
    val live = "e.workout_id=w.id AND e.deleted_at IS NULL"
    val sql = """SELECT w.id, w.revision, w.deleted_at, substr(w.local_date,1,32), w.details_incomplete,
                (SELECT substr(e.recorded_name,1,64) FROM workout_exercise e WHERE $live
                   ORDER BY e.position,e.id LIMIT 1),
                (SELECT count(*) FROM workout_exercise e WHERE $live),
                (SELECT count(*) FROM workout_exercise e JOIN set_entry s ON s.workout_exercise_id=e.id
                   WHERE $live AND s.deleted_at IS NULL AND s.done=1)
              FROM workout w WHERE w.status='done' AND typeof(w.deleted_at)='integer' AND w.deleted_at>?"""
    return query(sql, arrayOf(cutoff)).use { rows ->
        buildList {
            while (rows.moveToNext()) {
                val day = try {
                    rows.getString(3)?.let(LocalDate::parse)
                } catch (_: DateTimeException) {
                    null
                }
                val summary = if (day != null && rows.getLong(1) > 0) {
                    DeletedWorkout(rows.getString(5), rows.getInt(6), rows.getInt(7), rows.getInt(4) == 1)
                } else null
                add(DeletedActivity(rows.getString(0), rows.getLong(1), rows.getLong(2), day, workout = summary))
            }
        }
    }
}

private fun SupportSQLiteDatabase.deletedCardio(cutoff: Long): List<DeletedActivity> {
    val charset = textCharset()
    val sql = """SELECT rowid,$savedCardioColumns,id,deleted_at FROM cardio_entry
                 WHERE typeof(deleted_at)='integer' AND deleted_at>?"""
    return query(sql, arrayOf(cutoff)).use { rows ->
        buildList {
            while (rows.moveToNext()) {
                val entry = rows.savedEntry(charset)?.takeIf { it.revision > 0 }
                add(DeletedActivity(rows.getString(17), rows.getLong(15), rows.getLong(18),
                    entry?.localDate, cardio = entry))
            }
        }
    }
}
