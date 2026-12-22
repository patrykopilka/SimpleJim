package com.simplejim.tracker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutDraftJsonTest {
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
        val sets = draft.exercises.single().sets
        assertEquals(2, sets.map { it.id }.distinct().size)
        assertTrue(sets.all { it.weight == "102." && it.reps == "" })
        assertEquals(draft, WorkoutDraftJson.decode(legacy))
        assertEquals(draft, WorkoutDraftJson.decode(WorkoutDraftJson.encode(draft)))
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
    fun unreadableFutureOrMalformedPayloadsAreRejected() {
        val valid = WorkoutDraftJson.encode(WorkoutDraft("", listOf(DraftExercise(19))))
        for (invalid in listOf("not json", valid.replace("\"version\":1", "\"version\":2"), valid.replace("\"id\":19", "\"id\":0"))) {
            assertTrue(runCatching { WorkoutDraftJson.decode(invalid) }.isFailure)
        }
    }
}
