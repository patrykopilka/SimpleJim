package com.simplejim.tracker

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutDraftValidationTest {
    private val complete = DraftExercise(1, " Squat ", listOf(DraftSet("95", "8")))

    @Test
    fun oneValidSetCannotSilentlyDiscardAPartialOrInvalidSet() {
        for (invalid in listOf(DraftSet("102.", ""), DraftSet("", "8"), DraftSet("95", "0"))) {
            val draft = WorkoutDraft("test", listOf(complete.copy(sets = complete.sets + invalid)))
            val result = draft.validateForSave()
            assertTrue(result is DraftValidation.Invalid && result.message.contains("set 2"))
            assertEquals(invalid, draft.exercises.single().sets.last())
        }
    }

    @Test
    fun aSecondExerciseWithInputNeedsANameAndACompleteSet() {
        for (incomplete in listOf(
            DraftExercise(2, "Press"),
            DraftExercise(2, " ", listOf(DraftSet("60", "8"))),
            DraftExercise(2, sets = listOf(DraftSet("60", ""))),
        )) {
            val result = WorkoutDraft("", listOf(complete, incomplete)).validateForSave()
            assertTrue(result is DraftValidation.Invalid && result.message.contains("exercise 2", ignoreCase = true))
        }
    }

    @Test
    fun emptyPlaceholdersCanBeSkippedButIdenticalCompletedSetsAreKept() {
        val squat = complete.copy(sets = complete.sets.withCopiedLastSet() + DraftSet())
        val draft = WorkoutDraft("", listOf(DraftExercise(2), squat))
        val sets = listOf(WorkoutSet(95.0, 8), WorkoutSet(95.0, 8))
        assertEquals(DraftValidation.Ready(listOf(WorkoutExercise("Squat", sets))), draft.validateForSave())
        assertTrue(WorkoutDraft("notes", listOf(DraftExercise(1))).validateForSave() is DraftValidation.Invalid)
    }
}
