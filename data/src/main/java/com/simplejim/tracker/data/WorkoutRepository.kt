package com.simplejim.tracker.data

import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.DraftValidation
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.strength.EnteredLoad
import com.simplejim.tracker.strength.ExerciseStrengthHistory
import com.simplejim.tracker.strength.LoadUnit
import com.simplejim.tracker.strength.SavedStrengthSet
import com.simplejim.tracker.strength.calculateStrengthHistory
import com.simplejim.tracker.validateForSave
import com.simplejim.tracker.workoutPerformedAt
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DraftRevisionConflict : IllegalStateException("Workout draft revision changed")

/** Empty editors need a token just as much as populated editors do. */
data class DraftToken(val id: String, val state: String, val revision: Long)

data class StoredDraft(val token: DraftToken, val draft: WorkoutDraft? = null, val recoveryId: String? = null) {
    val blocked: Boolean get() = token.state == "blocked"
    val revision: Long get() = token.revision
}

data class CommittedWorkout(val workout: WorkoutSession, val token: DraftToken)

class WorkoutRepository(private val database: WorkoutDatabase) {
    constructor(context: Context) : this(WorkoutDatabase.getInstance(context))

    val settings: AppSettingsStore get() = database.settings

    internal suspend fun <T> transaction(block: SupportSQLiteDatabase.() -> T): T =
        database.withTransaction { database.openHelper.writableDatabase.block() }

    suspend fun loadWorkouts(): List<WorkoutSession> = transaction { completedSessions() }

    // Per-exercise history includes the valid observations in a partially readable session.
    // The aggregate score, review and Repeat paths still exclude that session.
    suspend fun loadStrengthHistory(): Map<String, ExerciseStrengthHistory> {
        val sessions = transaction { completedSessions(includeNotes = false) }
        return withContext(Dispatchers.Default) {
            calculateStrengthHistory(sessions.flatMap { session ->
                session.exercises.flatMap { exercise ->
                    exercise.sets.map { set ->
                        SavedStrengthSet(
                            session.id, session.performedAt, exercise.name, EnteredLoad(set.weight, LoadUnit.Pounds),
                            set.reps, savedAt = session.savedAt, localDate = session.localDate, zoneId = session.zoneId,
                        )
                    }
                }
            })
        }
    }

    suspend fun readDraft(retryBlocked: Boolean = false): StoredDraft = transaction {
        readSlot(retryBlocked)
    }

    suspend fun writeDraft(token: DraftToken, draft: WorkoutDraft?): DraftToken = transaction {
        if (currentSlot() != token) throw DraftRevisionConflict()
        if (draft == null) clearSlot(token) else {
            if (token.state == "blocked") throw DraftRevisionConflict()
            storeEditingSlot(token, draft)
        }
    }

    suspend fun commitWorkout(
        workout: WorkoutSession,
        token: DraftToken,
        draft: WorkoutDraft,
    ): CommittedWorkout = transaction {
        val slot = currentSlot()
        if (slot != token) {
            // A caller can lose the success result after commit. Resolve that exact command by
            // UUID only while its next slot is still empty. Never return another editor's token.
            if (slot.state == "empty" && token.state != "blocked" && token.revision < Long.MAX_VALUE &&
                slot.revision == token.revision + 1
            ) {
                val prior = completedSessions(token.id).singleOrNull()
                if (prior != null && prior.matches(workout)) return@transaction CommittedWorkout(prior, slot)
            }
            throw DraftRevisionConflict()
        }
        if (token.state == "blocked") throw DraftRevisionConflict()

        val checked = draft.validateForSave()
        require(checked is DraftValidation.Ready && checked.exercises == workout.exercises)
        require(!workout.hasUnreadableDetails && !workout.legacyBench && draft.notes.trim() == workout.notes)
        // Recheck the chosen day using the Save tap's instant and zone. Nothing here depends
        // on when the write reaches SQLite (it can even arrive after midnight).
        val tap = Instant.ofEpochMilli(workout.savedAt)
        val zone = workout.zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()
        require(workoutPerformedAt(draft.performedDate, tap, zone) == workout.performedAt)
        val day = Instant.ofEpochMilli(workout.performedAt).atZone(zone).toLocalDate()
        require(workout.localDate == null || workout.localDate == day)

        // SQLite orders a damaged binary key above every integer. Keep allocating after
        // the highest numeric key, even if the clock moved backwards during recovery.
        val lastKey = compileStatement(
            "SELECT COALESCE(MAX(session_key),0) FROM workout WHERE typeof(session_key)='integer'",
        ).use { it.simpleQueryForLong() }
        val key = maxOf(workout.savedAt, Math.addExact(lastKey, 1L))
        saveDraftRows(token.id, draft, workout.savedAt)
        val next = promoteSlot(token, workout, key, day, zone)
        markBackupPending()
        CommittedWorkout(completedSessions(token.id).single(), next)
    }
}

private fun WorkoutSession.matches(request: WorkoutSession): Boolean {
    if (request.savedAt != savedAt || request.performedAt != performedAt || request.notes != notes ||
        (request.zoneId != null && request.zoneId != zoneId) ||
        (request.localDate != null && request.localDate != localDate)
    ) return false
    return request.exercises == exercises.map { exercise ->
        exercise.copy(sets = exercise.sets.map { it.copy(setId = null) })
    }
}
