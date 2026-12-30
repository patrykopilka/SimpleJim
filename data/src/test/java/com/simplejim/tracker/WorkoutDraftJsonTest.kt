package com.simplejim.tracker

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutDraftJsonTest {
    @Test
    fun escapedSurrogatesMustFormPairsInEveryDraftTextField() {
        val valid = """
            {"version":1,"notes":"\ud83d\ude00 notes","exercises":[{"id":1,"name":"Row","sets":[
             {"id":"set-key","weight":"102.","reps":"08"}]}]}
        """.trimIndent()
        assertEquals("😀 notes", WorkoutDraftJson.decode(valid).notes)
        for (field in listOf(" notes", "Row", "set-key", "102.", "08")) {
            for (escape in listOf("\\ud83d", "\\ude00")) {
                val invalid = valid.replace(field, "$field$escape")
                assertTrue("Accepted $field$escape", runCatching { WorkoutDraftJson.decode(invalid) }.isFailure)
            }
        }
    }

    @Test
    fun rawInputsAndIdsSurviveTwoWayRestore() {
        val draft = WorkoutDraft(
            notes = "Light day – warm up \n on the bike",
            exercises = listOf(
                DraftExercise(19, "Squat", listOf(DraftSet("102.", ""), DraftSet("0", "08"))),
                DraftExercise(24, "", listOf(DraftSet())),
            ),
        )
        val encoded = WorkoutDraftJson.encode(draft)
        assertEquals(draft, WorkoutDraftJson.decode(encoded))
        assertEquals(encoded, WorkoutDraftJson.encode(WorkoutDraftJson.decode(encoded)))
    }

    @Test
    fun copiedSetsRetainDistinctIdsInStorage() {
        val sets = listOf(DraftSet("95", "8")).withCopiedLastSet()
        val draft = WorkoutDraft("", listOf(DraftExercise(1, "Squat", sets)))
        val encoded = WorkoutDraftJson.encode(draft)
        val rows = JSONObject(encoded).getJSONArray("exercises").getJSONObject(0).getJSONArray("sets")
        assertNotEquals(rows.getJSONObject(0).optString("id"), rows.getJSONObject(1).optString("id"))
        assertEquals(draft, WorkoutDraftJson.decode(encoded))
    }

    @Test
    fun identicalSetsStayIndependentlyEditableAfterRestoreAndStaleCallbacksAreIgnored() {
        val sets = listOf(DraftSet("95", "8")).withCopiedLastSet()
        val draft = WorkoutDraft("", listOf(DraftExercise(1, "Squat", sets)))
        val restored = WorkoutDraftJson.decode(WorkoutDraftJson.encode(draft)).exercises.single()
        val secondId = sets.last().id
        val edited = restored.editSet(secondId) { it.withRepsInput("6") }
        assertEquals(listOf(sets.first(), sets.last().copy(reps = "6")), edited.sets)

        val replacement = edited.copy(sets = edited.sets.dropLast(1).withCopiedLastSet())
        assertNotEquals(secondId, replacement.sets.last().id)
        assertEquals(replacement, replacement.editSet(secondId) { it.withWeightInput("150") })
    }

    @Test
    fun olderDraftsKeepTheirRawInputAndGetStableIdsWithoutRewritingOnRead() {
        val legacy = """
            {"version":1,"notes":"old","exercises":[{"id":19,"name":"Squat","sets":[
             {"weight":"102.","reps":""},{"weight":"102.","reps":""}]}]}
        """.trimIndent()
        val draft = WorkoutDraftJson.decode(legacy)
        assertNull(draft.performedDate)
        assertFalse(JSONObject(WorkoutDraftJson.encode(draft)).has("performedDate"))
        val sets = draft.exercises.single().sets
        assertEquals(2, sets.map { it.id }.distinct().size)
        assertTrue(sets.all { it.weight == "102." && it.reps == "" })
        assertEquals(draft, WorkoutDraftJson.decode(legacy))
        assertEquals(draft, WorkoutDraftJson.decode(WorkoutDraftJson.encode(draft)))
    }

    @Test
    fun aSelectedCalendarDateSurvivesRestoreAndCanBeClearedWithoutChangingRawSets() {
        val exercise = DraftExercise(1, "Squat", listOf(DraftSet("102.", "")))
        val original = WorkoutDraft("before work", listOf(exercise))
        for (day in listOf(LocalDate.of(1970, 1, 1), LocalDate.of(2024, 2, 29), LocalDate.of(2024, 11, 3))) {
            val dated = original.copy(performedDate = day)
            val payload = WorkoutDraftJson.encode(dated)
            assertEquals(day.toString(), JSONObject(payload).getString("performedDate"))
            val restored = WorkoutDraftJson.decode(payload)
            assertEquals(dated, restored)
            assertEquals(WorkoutDraftJson.encode(original), WorkoutDraftJson.encode(restored.copy(performedDate = null)))
        }
    }

    @Test
    fun invalidStoredDatesCannotSilentlyTurnIntoTodaysWorkout() {
        val payload = WorkoutDraftJson.encode(WorkoutDraft("keep", listOf(DraftExercise(1))))
        for (badDate in listOf(
            JSONObject.NULL, true, 20240301, JSONObject(), "", "1969-12-31", "2023-02-29",
            "2024-2-29", "2024-02-29T12:00", " 2024-02-29", "+02024-02-29", "2024-13-01",
        )) {
            val invalid = JSONObject(payload).put("performedDate", badDate).toString()
            assertTrue("Accepted $badDate", runCatching { WorkoutDraftJson.decode(invalid) }.isFailure)
        }
    }

    @Test
    fun duplicateOrMalformedSetIdsAreRejectedInsteadOfEditingTwoRows() {
        for (badId in listOf("\"same\"", "\" \"", "null", "42")) {
            val payload = """
                {"version":1,"notes":"","exercises":[{"id":1,"name":"Squat","sets":[
                 {"id":"same","weight":"95","reps":"8"},{"id":$badId,"weight":"95","reps":"8"}]}]}
            """.trimIndent()
            assertTrue(runCatching { WorkoutDraftJson.decode(payload) }.isFailure)
        }
    }

    @Test
    fun escapedNullAndWhitespaceSurviveButExtraContentIsNotPartOfADraft() {
        val draft = WorkoutDraft("A\u0000B", listOf(DraftExercise(1)))
        val valid = WorkoutDraftJson.encode(draft)
        assertEquals(draft, WorkoutDraftJson.decode(" \n$valid\r\n\t "))
        for (invalid in listOf(valid + valid, "$valid /* trailing */", "$valid\u0000", valid.replace("A", "A\u0000"))) {
            assertTrue(runCatching { WorkoutDraftJson.decode(invalid) }.isFailure)
        }
    }

    @Test
    fun unreadableFutureOrMalformedPayloadsAreRejected() {
        val valid = WorkoutDraftJson.encode(WorkoutDraft("", listOf(DraftExercise(19))))
        for (invalid in listOf("not json", valid.replace("\"version\":1", "\"version\":2"), valid.replace("\"id\":19", "\"id\":0"))) {
            assertTrue(runCatching { WorkoutDraftJson.decode(invalid) }.isFailure)
        }
    }
}
