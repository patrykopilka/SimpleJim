package com.simplejim.tracker.data

import com.simplejim.tracker.SimpleJimUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryReadTest {
    @Test
    fun unreadableExerciseJsonKeepsSessionMetadataAndDoesNotBlockOtherRows() {
        val unreadable = WorkoutSessionEntity(2, 300, "Original note", "not JSON")
        val valid = WorkoutSessionEntity(1, 200, "", """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]""")
        val history = listOf(unreadable, valid).map { it.toDomainModel() }
        assertEquals(WorkoutSession(2, 300, "Original note", emptyList()), history.first())
        assertFalse(SimpleJimUiState(history = history).canRepeatLastWorkout)
        assertTrue(SimpleJimUiState(history = history.reversed()).canRepeatLastWorkout)
        assertEquals(WorkoutSet(95.0, 8), history.last().exercises.single().sets.single())
    }
}
