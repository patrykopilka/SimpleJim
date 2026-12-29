package com.simplejim.tracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.PendingWorkoutSave
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.isBackdatedWorkout
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.strength.sourceSetLabel
import com.simplejim.tracker.ui.formatSessionDate
import com.simplejim.tracker.workoutPerformedAt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackdatedWorkoutTest {
    private fun memory(): WorkoutDatabase {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java)
            .addCallback(WorkoutDatabase.INITIALIZE)
            .build()
    }

    @Test
    fun delayedSaveAndLostResultRetryKeepTapTimeInHistoryAndCharts() = runBlocking<Unit> {
        val database = memory()
        try {
            val repository = WorkoutRepository(database)
            val tap = ZonedDateTime.parse("2026-12-31T23:59:59.123+09:00[Asia/Tokyo]")
            val millis = tap.toInstant().toEpochMilli()
            for (chosen in listOf(null, tap.toLocalDate())) {
                val draft = WorkoutDraft("", listOf(DraftExercise(1, "Squat", listOf(DraftSet("95", "5")))), chosen)
                val token = repository.writeDraft(repository.readDraft().token, draft)
                var clock = tap
                val save = PendingWorkoutSave { clock }
                val session = requireNotNull(save.prepare(draft) { error(it) })
                // The worker reaches the queued write on another day in another zone.
                clock = tap.plusDays(2).withZoneSameInstant(ZoneId.of("America/New_York"))
                val first = repository.commitWorkout(session, token, draft)
                val retry = requireNotNull(save.prepare(draft.copy()) { error(it) })
                val result = repository.commitWorkout(retry, token, draft)
                assertEquals(first, result)
                val saved = repository.loadWorkouts().first()
                assertEquals(result.workout, saved)
                assertEquals(millis, saved.savedAt)
                assertEquals(millis, saved.performedAt)
                assertEquals(tap.toLocalDate(), saved.localDate)
                assertEquals(tap.zone.id, saved.zoneId)
                assertFalse(isBackdatedWorkout(saved.savedAt, saved.performedAt))
                assertTrue(formatSessionDate(saved, Locale.US).contains(" at 11:59"))
                val point = repository.loadStrengthHistory().getValue("squat").sessions.single { it.sessionId == saved.id }
                val label = sourceSetLabel(point.heaviestActual, Locale.US, TimeZone.getTimeZone("UTC"))
                assertTrue(label.contains("11:59:59"))
            }
            // Both taps used the same millisecond. Only the numeric key should move.
            assertEquals(listOf(millis + 1, millis), repository.loadWorkouts().map { it.id })
        } finally {
            database.close()
        }
    }

    @Test
    fun restoringAndSavingTwoPastWorkoutsLeavesTheLatestWorkoutAndBothTrendPointsIntact() = runBlocking<Unit> {
        val database = memory()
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
                assertNull(repository.readDraft().draft)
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
