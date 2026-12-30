package com.simplejim.tracker.data

import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.Movement
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.Variation
import com.simplejim.tracker.scoring.scoringMovement

internal data class StoredChoice(val session: Long, val choice: Confirmation)

class ReviewSnapshot internal constructor(
    private val sets: Map<String, StoredChoice>,
    val runs: Map<String, RunReview>,
    val setWarning: Boolean,
    val runWarning: Boolean,
    val historyWarning: Boolean,
) {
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

class ReviewStore(private val database: WorkoutDatabase) {
    constructor(context: Context) : this(WorkoutDatabase.getInstance(context))

    private suspend fun <T> transaction(action: (SupportSQLiteDatabase) -> T): T =
        database.withTransaction { action(database.openHelper.writableDatabase) }

    suspend fun read(): ReviewSnapshot = transaction { db ->
        val sets = mutableMapOf<String, StoredChoice>()
        db.query(
            "SELECT s.id, w.session_key, s.technique_ok, s.to_failure $COMPLETED_SETS AND s.technique_ok IS NOT NULL",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val value = Confirmation(cursor.getInt(2) == 1, cursor.getInt(3) == 1)
                sets[cursor.getString(0)] = StoredChoice(cursor.getLong(1), value)
            }
        }
        val runs = mutableMapOf<String, RunReview>()
        db.query(
            """SELECT entry_key, all_out, confirmed, counts FROM cardio_entry
               WHERE deleted_at IS NULL AND (all_out=1 OR confirmed=1 OR counts=0)""",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                runs[cursor.getString(0)] = RunReview(
                    allOut = cursor.getInt(1) == 1,
                    confirmed = cursor.getInt(2) == 1,
                    excluded = cursor.getInt(3) == 0,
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
            setWarning = "prefs_set_reviews" in warnings || "prefs_bench_rollout" in warnings,
            runWarning = "prefs_run_reviews" in warnings,
            historyWarning = warnings.any { !it.startsWith("prefs_") },
        )
    }

    suspend fun updateSet(session: Long, setId: String, value: Confirmation) {
        require(!value.testedToFailure || value.standardMet == true)
        transaction { db ->
            val now = System.currentTimeMillis()
            db.query(
                """SELECT ${inlineText("e.recorded_name")}, e.legacy_paused_bench, e.id,
                          s.load_thousandths, s.load_exact_text, s.reps
                   $COMPLETED_SETS AND s.id=? AND w.session_key=? AND w.session_key>0
                   AND w.performed_at BETWEEN 1 AND ?""",
                arrayOf<Any>(setId, session, now),
            ).use { row ->
                check(row.moveToFirst()) { "The reviewed set is no longer available" }
                val name = db.requiredText(row, 0, "workout_exercise", "recorded_name", row.getString(2))
                val weight = storedLoad(if (row.isNull(3)) null else row.getLong(3), row.getString(4))
                checkNotNull(reviewableMovement(name, row.getInt(1) == 1, weight, row.getInt(5)))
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
        }
    }

    suspend fun updateRun(id: String, value: RunReview) {
        require(id.isNotBlank())
        transaction { db ->
            db.compileStatement(
                """UPDATE cardio_entry SET counts=?, confirmed=?, all_out=?, updated_at=?
                   WHERE entry_key=? AND deleted_at IS NULL AND details_incomplete=0
                     AND kind IN ('OUTDOOR_RUN', 'TREADMILL')""",
            ).use { write ->
                write.bindLong(1, if (value.excluded) 0 else 1)
                write.bindLong(2, if (value.confirmed) 1 else 0)
                write.bindLong(3, if (value.allOut) 1 else 0)
                write.bindLong(4, System.currentTimeMillis())
                write.bindString(5, id)
                check(write.executeUpdateDelete() == 1)
            }
        }
    }
}
