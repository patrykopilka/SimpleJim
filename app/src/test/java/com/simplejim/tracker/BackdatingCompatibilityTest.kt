package com.simplejim.tracker

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.foundationalTimeline
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdatingCompatibilityTest {
    @Test
    fun earlierDraftRetainsDateExerciseAndPartialWeightAcrossEditAndRestore() {
        val draft = WorkoutDraftJson.decode("""
            {"version":1,"notes":"test","performedDate":"2025-12-03","exercises":[
                {"id":4,"name":"Military Press","sets":[{"id":"row","weight":"102.","reps":""}]}
            ]}
        """.trimIndent())
        val edited = draft.exercises.single().editSet("row") { it.withRepsInput("3") }
        val restored = WorkoutDraftJson.decode(WorkoutDraftJson.encode(draft.copy(exercises = listOf(edited))))
        assertEquals(LocalDate.of(2025, 12, 3), restored.performedDate)
        assertEquals("102.", restored.exercises.single().sets.single().weight)
        assertEquals("Military Press", restored.exercises.single().nameForSave)
        assertTrue(SimpleJimUiState(draftDate = restored.performedDate).currentDraft().hasMeaningfulInput())
    }

    @Test
    fun previousAndNewBackfillsUseWorkoutDayButOnlyOriginalGenericBenchIsPaused() {
        val now = Instant.parse("2026-12-23T18:30:00Z")
        val zone = ZoneOffset.UTC
        fun session(saved: Long, date: String, name: String, lb: Double): WorkoutSession =
            WorkoutSession(saved, workoutPerformedAt(LocalDate.parse(date), now, zone)!!, "",
                listOf(WorkoutExercise(name, listOf(WorkoutSet(lb, 1)))))
        val old = session(now.toEpochMilli() - 3, "2025-12-20", "Bench Press", 160.0)
        val generic = session(now.toEpochMilli() - 2, "2025-12-20", "Bench Press", 300.0)
        val paused = session(now.toEpochMilli() - 1, "2026-11-12", "Paused Bench Press", 185.0)
        val log = foundationalTimeline(
            listOf(old, generic, paused), LifterProfile("M", 58, BigDecimal("217.5"), "lb"),
            emptyMap(), now, zone, setOf(old.id),
        )
        assertEquals(old.id, log.past.getValue(StrengthRange.ONE_YEAR).lifts.getValue(Lift.BENCH).source.key.sessionId)
        assertEquals(old.id, log.past.getValue(StrengthRange.SIX_MONTHS).lifts.getValue(Lift.BENCH).source.key.sessionId)
        assertEquals(paused.id, log.current.lifts.getValue(Lift.BENCH).source.key.sessionId)
        assertEquals(paused.id, log.recent.lifts.getValue(Lift.BENCH).source.key.sessionId)
    }
}
