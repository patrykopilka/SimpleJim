package com.simplejim.tracker.data

import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.Movement
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.Variation
import com.simplejim.tracker.scoring.scoringMovement

/** What the reviewer actually saw. A correction can keep the same set ID. */
data class ReviewObservation(
    val name: String,
    val set: WorkoutSet,
    val movement: Movement,
    val performedAt: Long,
    val choice: Confirmation,
)

data class RunObservation(val entry: CardioEntry, val choice: RunReview)

internal data class StoredChoice(val session: Long, val choice: Confirmation)

// Each 1.1 issue represents one original XML file, possibly split across many parts.
enum class ReviewIssue(internal val key: String) {
    Sets("set_reviews"), Runs("run_reviews"), Bench("bench_rollout");

    internal val source get() = "prefs_$key"
}

class ReviewSnapshot internal constructor(
    private val sets: Map<String, StoredChoice>,
    val runs: Map<String, RunReview>,
    val issues: Set<ReviewIssue>,
    val historyWarning: Boolean,
    val recovery: RecoveryStatus,
) {
    val setWarning get() = ReviewIssue.Sets in issues || ReviewIssue.Bench in issues
    val runWarning get() = ReviewIssue.Runs in issues

    /** SetKey is a position in this exact scoring view, never a database write address. */
    fun confirmations(history: List<WorkoutSession>): Map<SetKey, Confirmation> = buildMap {
        if (sets.isEmpty()) return@buildMap
        for (session in history) {
            if (session.hasUnreadableDetails) continue
            for ((e, exercise) in session.exercises.withIndex()) {
                for ((i, set) in exercise.sets.withIndex()) {
                    val saved = sets[set.setId ?: continue] ?: continue
                    if (session.id == saved.session) put(SetKey(session.id, e, i), saved.choice)
                }
            }
        }
    }
}

private const val COMPLETED_SETS = """
    FROM set_entry s JOIN workout_exercise e ON s.workout_exercise_id=e.id
    JOIN workout w ON e.workout_id=w.id
    WHERE w.status='done' AND w.details_incomplete=0 AND w.deleted_at IS NULL
      AND e.deleted_at IS NULL AND s.deleted_at IS NULL AND s.done=1 AND s.warm_up=0
"""

/** Used both to display eligible sets and to recheck the saved observation before writing a review. */
fun reviewableMovement(name: String, legacyBench: Boolean, weight: Double, reps: Int): Movement? {
    if (reps !in 1..10 || !weight.isFinite() || weight < 0) return null
    val movement = scoringMovement(name, true, legacyBench) ?: return null
    val bodyweight = movement == Lift.PULL_UP || movement == Variation.CHIN_UP || movement == Variation.DIP
    return movement.takeUnless { weight == 0.0 && !bodyweight }
}

class ReviewStore(private val database: WorkoutDatabase, private val source: Context? = null) {
    constructor(context: Context) : this(WorkoutDatabase.getInstance(context), context.applicationContext)

    suspend fun retryRecovery() {
        source?.let { database.cleanupRecovery(it) }
    }

    private suspend fun <T> transaction(action: (SupportSQLiteDatabase) -> T): T =
        database.withTransaction { action(database.openHelper.writableDatabase) }

    suspend fun read(): ReviewSnapshot = transaction { db ->
        val sets = mutableMapOf<String, StoredChoice>()
        db.query(
            """SELECT s.id, CASE WHEN typeof(w.session_key)='integer' THEN w.session_key END,
                      s.technique_ok, s.to_failure, w.from_v3=1
               $COMPLETED_SETS AND s.technique_ok IS NOT NULL""",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                // A review for an unreadable import must not hide the warning or other choices.
                if (cursor.isNull(1)) {
                    check(cursor.getInt(4) == 1 && db.verifyingOriginals())
                    continue
                }
                val value = Confirmation(cursor.getInt(2) == 1, cursor.getInt(3) == 1)
                sets[cursor.getString(0)] = StoredChoice(cursor.getLong(1), value)
            }
        }
        val runs = mutableMapOf<String, RunReview>()
        val charset = db.textCharset()
        db.query(
            """SELECT ${cardioText("entry_key")}, all_out=1, confirmed=1, counts=0, from_v3=1 FROM cardio_entry
               WHERE deleted_at IS NULL AND (all_out=1 OR confirmed=1 OR counts=0)""",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getBlob(0)?.exactText(charset)
                if (id.isNullOrBlank()) {
                    check(cursor.getInt(4) == 1 && db.verifyingOriginals())
                    continue
                }
                runs[id] = RunReview(
                    allOut = cursor.getInt(1) == 1,
                    confirmed = cursor.getInt(2) == 1,
                    excluded = cursor.getInt(3) == 1,
                )
            }
        }
        // The active editor handles a linked draft warning and clears it on explicit
        // reset. Keep any unlinked draft warnings here. Never read the recovery payload.
        val warnings = mutableSetOf<String>()
        db.query(
            """SELECT source FROM legacy_unreadable
               WHERE part=0 AND resolved_at IS NULL AND deleted_at IS NULL AND source!='recovery_review_inputs'
                 AND (source!='workout_draft' OR workout_id IS NULL)
               GROUP BY source""",
        ).use { cursor ->
            while (cursor.moveToNext()) warnings.add(cursor.getString(0))
        }
        ReviewSnapshot(
            sets, runs,
            issues = ReviewIssue.entries.filterTo(mutableSetOf()) { it.source in warnings },
            historyWarning = warnings.any { !it.startsWith("prefs_") },
            recovery = when {
                db.recoveryComplete() -> RecoveryStatus.Ready
                database.needsReopen -> RecoveryStatus.Reopen
                else -> RecoveryStatus.Retry
            },
        )
    }

    /** Acknowledgement never imports a choice. Resolve only this original and keep all bytes. */
    suspend fun dismiss(issue: ReviewIssue) = transaction { db ->
        val target = "source=? AND original_key=? AND resolved_at IS NULL AND deleted_at IS NULL"
        val parts = db.query(
            "SELECT part,part_count FROM legacy_unreadable WHERE $target ORDER BY part",
            arrayOf(issue.source, issue.key),
        ).use { rows ->
            var count = 0
            while (rows.moveToNext()) {
                check(rows.getLong(0) == count.toLong() && rows.getLong(1) == rows.count.toLong())
                count++
            }
            count
        }
        val now = System.currentTimeMillis()
        db.compileStatement("UPDATE legacy_unreadable SET resolved_at=?, updated_at=? WHERE $target").use {
            it.bindLong(1, now)
            it.bindLong(2, now)
            it.bindString(3, issue.source)
            it.bindString(4, issue.key)
            check(it.executeUpdateDelete() == parts)
        }
        if (parts > 0) db.markBackupPending()
    }

    suspend fun updateSet(
        session: Long,
        setId: String,
        value: Confirmation,
        expected: ReviewObservation? = null,
    ) {
        require(!value.testedToFailure || value.standardMet == true)
        transaction { db ->
            val now = System.currentTimeMillis()
            db.query(
                """SELECT ${inlineText("e.recorded_name")}, e.legacy_paused_bench AND s.original_position IS NOT NULL, e.id,
                          s.load_thousandths, s.load_exact_text, s.reps, w.performed_at, s.technique_ok, s.to_failure
                   $COMPLETED_SETS AND s.id=? AND w.session_key=? AND w.session_key>0
                   AND w.performed_at BETWEEN 1 AND ?""",
                arrayOf<Any>(setId, session, now),
            ).use { row ->
                check(row.moveToFirst()) { "The reviewed set is no longer available" }
                val name = db.requiredText(row, 0, "workout_exercise", "recorded_name", row.getString(2))
                val weight = storedLoad(if (row.isNull(3)) null else row.getLong(3), row.getString(4))
                val reps = row.getInt(5)
                val movement = checkNotNull(reviewableMovement(name, row.getInt(1) == 1, weight, reps))
                if (expected != null) {
                    val choice = if (row.isNull(7)) Confirmation() else Confirmation(row.getInt(7) == 1, row.getInt(8) == 1)
                    val current = ReviewObservation(name, WorkoutSet(weight, reps, setId), movement, row.getLong(6), choice)
                    if (expected != current) throw WorkoutRevisionConflict()
                }
            }
            db.compileStatement("UPDATE set_entry SET technique_ok=?, to_failure=?, updated_at=? WHERE id=?").use { write ->
                val met = value.standardMet
                if (met == null) {
                    write.bindNull(1)
                    write.bindNull(2)
                } else {
                    write.bindLong(1, if (met) 1 else 0)
                    write.bindLong(2, if (value.testedToFailure) 1 else 0)
                }
                write.bindLong(3, now)
                write.bindString(4, setId)
                check(write.executeUpdateDelete() == 1)
            }
            // A review or reset after an edit makes the earlier Undo stale, even on a frozen clock.
            db.compileStatement(
                """UPDATE workout SET revision=COALESCE(revision,0)+1, updated_at=?
                   WHERE session_key=? AND COALESCE(revision,0) BETWEEN 0 AND 9223372036854775806""",
            ).use {
                it.bindLong(1, now)
                it.bindLong(2, session)
                check(it.executeUpdateDelete() == 1)
            }
            db.markBackupPending()
        }
    }

    suspend fun updateRun(id: String, value: RunReview, expected: RunObservation? = null) {
        require(id.isNotBlank())
        transaction { db ->
            // A corrected run can have the same ID and different measurements. Even
            // Reset advances the revision, invalidating any already displayed Undo.
            if (expected != null && db.savedCardio(id).singleOrNull() != expected.entry) {
                throw WorkoutRevisionConflict()
            }
            val previous = if (expected == null) "" else "AND counts=? AND confirmed=? AND all_out=?"
            db.compileStatement(
                """UPDATE cardio_entry SET counts=?, confirmed=?, all_out=?, updated_at=?, revision=revision+1
                   WHERE entry_key=? AND deleted_at IS NULL AND details_incomplete=0
                     AND typeof(revision)='integer' AND revision BETWEEN 0 AND 9223372036854775806
                     AND kind IN ('OUTDOOR_RUN', 'TREADMILL') $previous""",
            ).use { write ->
                write.bindLong(1, if (value.excluded) 0 else 1)
                write.bindLong(2, if (value.confirmed) 1 else 0)
                write.bindLong(3, if (value.allOut) 1 else 0)
                write.bindLong(4, System.currentTimeMillis())
                write.bindString(5, id)
                if (expected != null) {
                    write.bindLong(6, if (expected.choice.excluded) 0 else 1)
                    write.bindLong(7, if (expected.choice.confirmed) 1 else 0)
                    write.bindLong(8, if (expected.choice.allOut) 1 else 0)
                }
                if (write.executeUpdateDelete() != 1) throw WorkoutRevisionConflict()
            }
            db.markBackupPending()
        }
    }
}
