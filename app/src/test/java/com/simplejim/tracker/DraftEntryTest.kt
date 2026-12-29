package com.simplejim.tracker

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Test

class DraftEntryTest {
    @Test
    fun quickAddHasSixFixedLiftsEvenWithoutACatalogOrWithHistory() {
        val names = listOf("Squat", "Deadlift", "Paused Bench Press", "Overhead Press", "Pull Ups", "Pendlay Row")
        val old = WorkoutExercise("Military Press", listOf(WorkoutSet(95.0, 8)))
        val session = WorkoutSession(1, 1, "", listOf(old))
        assertEquals(names, SimpleJimUiState().quickPresets)
        assertEquals(names, SimpleJimUiState(history = listOf(session), historyReady = true).quickPresets)
    }

    @Test
    fun addingRepeatingAndTypingAnAliasUseTheSameNewNameAndKeepTheOriginalRecord() {
        val sets = listOf(WorkoutSet(95.0, 8))
        for ((original, target) in mapOf(
            "Military Press" to "Overhead Press",
            "Shoulder Press" to "Overhead Press",
            "One Arm Pulldown" to "One Arm Lat Pulldown",
            "Single Leg Squat" to "Pistol Squat",
            "Bench Press" to "Bench Press",
            "Hex Bar Deadlift" to "Hex Bar Deadlift",
        )) {
            assertEquals(target, listOf(DraftExercise(1)).withPreset(original) { 2 }.single().name)
            val saved = WorkoutExercise(original, sets)
            val repeated = saved.repeatAsDraft(3)
            assertEquals(target, repeated.name)
            assertEquals(original, saved.name)

            val typed = DraftExercise(4, sets = listOf(DraftSet("95", "8"))).withNameInput(" $original ")
            val draft = WorkoutDraft("", listOf(repeated, typed))
            val reopened = WorkoutDraftJson.decode(WorkoutDraftJson.encode(draft))
            assertEquals(" $original ", reopened.exercises.last().name)
            assertEquals(DraftValidation.Ready(List(2) { WorkoutExercise(target, sets) }), reopened.validateForSave())
        }
    }

    @Test
    fun oldDraftKeepsItsNameUntilEditedAndNewNamesCanExtendAnAlias() {
        val legacy = """
            {"version":1,"notes":"","exercises":[{"id":1,"name":"Military Press","sets":[{"weight":"95","reps":"8"}]}]}
        """.trimIndent()
        val old = WorkoutDraftJson.decode(legacy).exercises.single()
        val edited = old.editSet(old.sets.single().id) { it.withRepsInput("6") }
        val draft = WorkoutDraft("", listOf(edited).withPreset("Military Press") { 2 })
        val restored = WorkoutDraftJson.decode(WorkoutDraftJson.encode(draft)).exercises
        assertEquals(listOf("Military Press", "Overhead Press"), restored.map { it.nameForSave })
        val typed = restored.first().withNameInput("Shoulder Press")
        assertEquals("Overhead Press", typed.nameForSave)
        val custom = typed.withNameInput(typed.name + " Machine")
        assertEquals("Shoulder Press Machine", custom.nameForSave)
    }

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
