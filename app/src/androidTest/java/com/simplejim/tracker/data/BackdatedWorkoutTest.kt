package com.simplejim.tracker.data

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.workoutPerformedAt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackdatedWorkoutTest {
    @Test
    fun restoringAndSavingTwoPastWorkoutsLeavesTheLatestWorkoutAndBothTrendPointsIntact() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
        try {
            val repository = WorkoutRepository(database)
            val now = Instant.parse("2026-09-11T17:23:00Z")
            val date = LocalDate.of(2023, 3, 12)
            val zone = ZoneId.of("America/Los_Angeles")
            val recent = WorkoutSession(
                now.toEpochMilli(), now.toEpochMilli(), "Recent",
                listOf(WorkoutExercise("Squat", listOf(WorkoutSet(200.0, 5)))),
            )
            val recentDraft = WorkoutDraft(
                "Recent", listOf(DraftExercise(1, "Squat", listOf(DraftSet("200", "5")))),
            )
            var token = repository.commitWorkout(recent, repository.readDraft().token, recentDraft).token
            val original = repository.loadWorkouts().single()
            for (i in 1..2) {
                val draft = WorkoutDraft(
                    "Older $i",
                    listOf(DraftExercise(1, "Squat", listOf(DraftSet("120", "5")))),
                    date,
                )
                token = repository.writeDraft(token, draft)
                val restored = requireNotNull(repository.readDraft().draft)
                assertEquals(draft, restored)
                assertEquals(i, repository.loadWorkouts().size)
                val time = now.plusSeconds(i.toLong())
                val workout = WorkoutSession(
                    time.toEpochMilli(), requireNotNull(workoutPerformedAt(restored.performedDate, time, zone)),
                    restored.notes, listOf(WorkoutExercise("Squat", listOf(WorkoutSet(120.0, 5)))),
                    localDate = date, zoneId = zone.id,
                )
                token = repository.commitWorkout(workout, token, restored).token
                assertNull(repository.readDraft().payloadJson)
            }
            val history = repository.loadWorkouts()
            assertEquals(original, repository.loadWorkouts().first())
            assertEquals(listOf("Recent", "Older 2", "Older 1"), history.map { it.notes })
            val trend = repository.loadStrengthHistory().getValue("squat")
            assertEquals(history.map { it.id }.reversed(), trend.sessions.map { it.sessionId })
            assertEquals(date, Instant.ofEpochMilli(trend.sessions.first().performedAt).atZone(zone).toLocalDate())
            assertEquals(recent.id, trend.heaviestActual.sessionId)
        } finally {
            database.close()
        }
    }
}
