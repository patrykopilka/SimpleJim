package com.simplejim.tracker.data

import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.SimpleJimUiState
import com.simplejim.tracker.strength.legacyStrengthSets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryReadTest {
    @Test
    fun aValidPrefixCannotBeRepeatedOrCountedAsARecord() {
        val array = """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]"""
        for (suffix in listOf(array, " \n[]", "junk", " /* tail */", "\u0000junk")) {
            val raw = array + suffix
            val row = WorkoutSessionEntity(2, 300, "Original note", raw).toDomainModel()
            assertEquals(WorkoutSession(2, 300, "Original note", emptyList(), hasUnreadableDetails = true), row)
            assertFalse(SimpleJimUiState(history = listOf(row)).canRepeatLastWorkout)
            assertTrue(legacyStrengthSets(2, 300, raw).isEmpty())
        }
    }

    @Test
    fun jsonWhitespaceAndBracketsInsideNamesAreValid() {
        val array = """[{"name":"Squat ] [","sets":[{"weight":95,"reps":8}]}]"""
        val raw = " \n$array\r\n\t "
        val row = WorkoutSessionEntity(2, 300, "", raw).toDomainModel()
        assertTrue(SimpleJimUiState(history = listOf(row)).canRepeatLastWorkout)
        assertEquals("Squat ] [", row.exercises.single().name)
        assertEquals("Squat ] [", legacyStrengthSets(2, 300, raw).single().exerciseName)
    }

    @Test
    fun unreadableExerciseJsonKeepsSessionMetadataAndDoesNotBlockOtherRows() {
        val unreadable = WorkoutSessionEntity(2, 300, "Original note", "not JSON")
        val valid = WorkoutSessionEntity(1, 200, "", """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]""")
        val history = listOf(unreadable, valid).map { it.toDomainModel() }
        assertEquals(WorkoutSession(2, 300, "Original note", emptyList(), hasUnreadableDetails = true), history.first())
        assertFalse(SimpleJimUiState(history = history).canRepeatLastWorkout)
        assertTrue(SimpleJimUiState(history = history.reversed()).canRepeatLastWorkout)
        assertEquals(WorkoutSet(95.0, 8), history.last().exercises.single().sets.single())
    }

    @Test
    fun missingWeightIsNotARepeatableZeroAndOtherValidSetsStayVisible() {
        val mixed = WorkoutSessionEntity(
            1, 200, "", """[{"name":"Squat","sets":[{"weight":0,"reps":7},{"reps":7}]}]""",
        ).toDomainModel()
        assertTrue(runCatching { mixed.toEntity() }.exceptionOrNull() is IllegalArgumentException)
        assertFalse(SimpleJimUiState(history = listOf(mixed)).canRepeatLastWorkout)
        assertEquals(listOf(WorkoutSet(0.0, 7)), mixed.exercises.single().sets)

        val zero = WorkoutSessionEntity(
            2, 300, "", """[{"name":"Squat","sets":[{"weight":0,"reps":7}]}]""",
        ).toDomainModel()
        assertTrue(SimpleJimUiState(history = listOf(zero)).canRepeatLastWorkout)
    }

    @Test
    fun emptyLegacySessionRemainsReadableButCannotReplaceTheDraft() {
        val original = WorkoutSession(1, 200, "Old notes", emptyList())
        val restored = original.toEntity().toDomainModel()
        assertEquals(original, restored)
        assertFalse(SimpleJimUiState(history = listOf(restored)).canRepeatLastWorkout)
    }
}
