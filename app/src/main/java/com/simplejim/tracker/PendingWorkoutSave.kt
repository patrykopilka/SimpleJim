package com.simplejim.tracker

import com.simplejim.tracker.model.WorkoutSession
import java.time.ZonedDateTime

/**
 * A failed Save can be retried after midnight or a time-zone change. Keep the
 * original observation until the user edits, clears or successfully saves it.
 */
internal class PendingWorkoutSave(private val now: () -> ZonedDateTime = { ZonedDateTime.now() }) {
    private class Prepared(val draft: WorkoutDraft, val session: WorkoutSession)
    private var pending: Prepared? = null

    fun prepare(draft: WorkoutDraft, invalid: (String) -> Unit): WorkoutSession? {
        pending?.takeIf { it.draft == draft }?.let { return it.session }
        val tap = now()
        val exercises = when (val validation = draft.validateForSave()) {
            is DraftValidation.Ready -> validation.exercises
            is DraftValidation.Invalid -> {
                invalid(validation.message)
                return null
            }
        }
        val instant = tap.toInstant()
        val savedAt = instant.toEpochMilli()
        val performedAt = workoutPerformedAt(draft.performedDate, instant, tap.zone)
        if (performedAt == null) {
            invalid(INVALID_WORKOUT_DATE)
            return null
        }
        return WorkoutSession(
            id = savedAt, // The repository allocates the final numeric key in the transaction.
            savedAt = savedAt,
            performedAt = performedAt,
            localDate = draft.performedDate ?: tap.toLocalDate(),
            zoneId = tap.zone.id,
            notes = draft.notes.trim(),
            exercises = exercises,
        ).also { pending = Prepared(draft, it) }
    }

    fun clear() {
        pending = null
    }
}

internal const val INVALID_WORKOUT_DATE = "Choose today or an earlier valid workout date."
