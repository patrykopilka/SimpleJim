package com.simplejim.tracker.data

import com.simplejim.tracker.model.WorkoutExercise
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.SimpleJimUiState
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.strength.LoadUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StrengthHistoryRepositoryTest {
    @Test
    fun trailingContentCannotBecomeARepeatOrStrengthRecord() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
        try {
            val dao = database.workoutDao()
            val array = """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]"""
            val original = listOf(
                WorkoutSessionEntity(3, 300, "Joined", "$array$array"),
                WorkoutSessionEntity(2, 200, "Junk", "$array /* unexpected */"),
                WorkoutSessionEntity(1, 100, "Valid", " \n$array\t\r\n "),
            )
            original.forEach { dao.insertSession(it) }
            val repository = WorkoutRepository(database)
            val history = repository.loadWorkouts()
            assertEquals(listOf(true, true, false), history.map { it.hasUnreadableDetails })
            assertFalse(SimpleJimUiState(history = history).canRepeatLastWorkout)
            assertTrue(SimpleJimUiState(history = history.takeLast(1)).canRepeatLastWorkout)
            val sessions = repository.loadStrengthHistory().getValue("squat").sessions
            assertEquals(listOf(1L), sessions.map { it.sessionId })
            assertEquals(original, dao.getAllSessions())
        } finally {
            database.close()
        }
    }

    @Test
    fun strengthReadUsesOnlyCommittedValidSetsAndLeavesDraftAlone() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java).build()
        try {
            val dao = database.workoutDao()
            dao.insertSession(WorkoutSessionEntity(3, 300, "", "not JSON"))
            dao.insertSession(WorkoutSessionEntity(2, 200, "", """[{"name":"Squat","sets":[{"reps":7}]}]"""))
            dao.insertSession(WorkoutSessionEntity(1, 100, "", """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]"""))
            val repository = WorkoutRepository(database)
            val initial = repository.readDraft()
            val draft = WorkoutDraft("Not history", listOf(DraftExercise(1, "Deadlift", listOf(DraftSet("255", "3")))))
            val payload = WorkoutDraftJson.encode(draft)
            val revision = repository.writeDraft(initial.revision, payload)

            val originalSessions = dao.getAllSessions()
            // Startup reads all sessions before restoring the draft, including malformed rows.
            val history = repository.loadWorkouts()
            assertEquals(listOf(3L, 2L, 1L), history.map { it.id })
            assertEquals(emptyList<WorkoutExercise>(), history.first().exercises)
            assertEquals(draft, WorkoutDraftJson.decode(requireNotNull(repository.readDraft().payloadJson)))
            repeat(2) {
                val result = repository.loadStrengthHistory()
                assertEquals(setOf("squat"), result.keys)
                val set = result.getValue("squat").sessions.single().heaviestActual
                assertEquals(1L, set.sessionId)
                assertEquals(LoadUnit.Pounds, set.load.unit)
                assertEquals(95.0, set.load.value, 0.0)
                assertEquals(43.09127515, set.load.toKilograms(), 1e-9)
                // Compare complete rows, including the exact original JSON of invalid sets.
                assertEquals(originalSessions, dao.getAllSessions())
                assertEquals(revision, repository.readDraft().revision)
                assertEquals(payload, repository.readDraft().payloadJson)
            }
        } finally {
            database.close()
        }
    }
}
