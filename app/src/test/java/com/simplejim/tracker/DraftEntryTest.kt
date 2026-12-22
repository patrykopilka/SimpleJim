package com.simplejim.tracker

import com.simplejim.tracker.data.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Test

class DraftEntryTest {
    @Test
    fun quickAddReusesTheBlankStarterOrATrailingEmptyExercise() {
        val blank = DraftExercise(2)
        for (prefix in listOf(emptyList(), listOf(DraftExercise(1, "Squat")))) {
            val result = (prefix + blank).withPreset("Bench Press") { error("Unexpected new exercise") }
            assertEquals(prefix + blank.copy(name = "Bench Press"), result)
        }
    }

    @Test
    fun quickAddPreservesPartialInputAndExtraRows() {
        for (existing in listOf(
            DraftExercise(1, "Squat"),
            DraftExercise(1, sets = listOf(DraftSet("102.", ""))),
            DraftExercise(1, sets = listOf(DraftSet("", "8"))),
            DraftExercise(1, sets = listOf(DraftSet(), DraftSet())),
        )) {
            val result = listOf(existing).withPreset("Squat") { 2L }
            assertEquals(existing, result.first())
            assertEquals(2, result.size)
            assertEquals(2L, result.last().id)
            assertEquals("Squat", result.last().name)
        }
    }

    @Test
    fun decimalKeyDoesNotMultiplyTheWeight() {
        val draftSet = DraftSet(reps = "8")
        assertEquals("102.", draftSet.withWeightInput("102,").weight)
        for (input in listOf("102,5", "102.5")) {
            val entered = draftSet.withWeightInput(input)
            assertEquals(WorkoutSet(102.5, 8), entered.toWorkoutSetOrNull())
            assertEquals(draftSet, entered.withWeightInput(""))
        }
    }

    @Test
    fun legacyArabicIndicRepsRemainEditableAndSurviveDraftRoundTrip() {
        val legacy = """
            {"version":1,"notes":"","exercises":[{"id":1,"name":"Squat","sets":[{"weight":"95","reps":"١٢"}]}]}
        """.trimIndent()
        val draft = WorkoutDraftJson.decode(legacy)
        val exercise = draft.exercises.single()
        val row = exercise.sets.single()
        assertEquals("١٢", row.reps)
        val shortened = exercise.editSet(row.id) { it.withRepsInput("١") }
        assertEquals("١", shortened.sets.single().reps)
        val updated = shortened.editSet(row.id) { it.withRepsInput("١٥") }
        val edited = draft.copy(exercises = listOf(updated))
        val reopened = WorkoutDraftJson.decode(WorkoutDraftJson.encode(edited))
        assertEquals(row.copy(reps = "١٥"), reopened.exercises.single().sets.single())
        assertEquals(WorkoutSet(95.0, 15), reopened.exercises.single().sets.single().toWorkoutSetOrNull())
    }

    @Test
    fun repsPreserveDecimalDigitsButRejectMalformedEditsAsAWhole() {
        val row = DraftSet("95", "١٢")
        for (input in listOf("०८", "０８", "٠٨", "08")) {
            val edited = row.withRepsInput(input)
            assertEquals(input, edited.reps)
            assertEquals(WorkoutSet(95.0, 8), edited.toWorkoutSetOrNull())
        }
        for (invalid in listOf("١٫٥", "٢x٨", "-٥", "١ ٢", "٣²")) {
            assertEquals(row, row.withRepsInput(invalid))
        }
        assertEquals("", row.withRepsInput("").reps)
    }

    @Test
    fun malformedPastesAreNotReinterpretedAsOtherNumbers() {
        val original = DraftSet("95", "8")
        for (input in listOf("-5", "2x10", "1.2.3", "1,100.5", "60 kg")) {
            assertEquals(original, original.withWeightInput(input))
            assertEquals(original, original.withRepsInput(input))
        }
        assertEquals(original, original.withRepsInput("8.5"))
        assertEquals("", original.withRepsInput("").reps)
    }
}
