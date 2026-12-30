package com.simplejim.tracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.SimpleJimUiState
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.strength.LoadUnit
import java.util.UUID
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
        val array = """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]"""
        val original = listOf(
            WorkoutSessionEntity(3, 300, "Joined", "$array$array"),
            WorkoutSessionEntity(2, 200, "Junk", "$array /* unexpected */"),
            WorkoutSessionEntity(1, 100, "Valid", " \n$array\t\r\n "),
        )
        withLegacyStrength(original) { database ->
            val repository = WorkoutRepository(database)
            val history = repository.loadWorkouts()
            assertEquals(listOf(true, true, false), history.map { it.hasUnreadableDetails })
            assertFalse(SimpleJimUiState(history = history).canRepeatLastWorkout)
            assertTrue(SimpleJimUiState(history = history.takeLast(1)).canRepeatLastWorkout)
            val sessions = repository.loadStrengthHistory().getValue("squat").sessions
            assertEquals(listOf(1L), sessions.map { it.sessionId })
            assertEquals(original, database.originalSessions())
        }
    }

    @Test
    fun strengthReadUsesOnlyCommittedValidSetsAndLeavesDraftAlone() = runBlocking<Unit> {
        val originalSessions = listOf(
            WorkoutSessionEntity(3, 300, "", "not JSON"),
            WorkoutSessionEntity(2, 200, "", """[{"name":"Squat","sets":[{"reps":7}]}]"""),
            WorkoutSessionEntity(1, 100, "", """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]"""),
        )
        withLegacyStrength(originalSessions) { database ->
            val repository = WorkoutRepository(database)
            val initial = repository.readDraft()
            val draft = WorkoutDraft("Not history", listOf(DraftExercise(1, "Deadlift", listOf(DraftSet("255", "3")))))
            val payload = WorkoutDraftJson.encode(draft)
            val token = repository.writeDraft(initial.token, draft)

            // Startup reads all sessions before restoring the draft, including malformed rows.
            val history = repository.loadWorkouts()
            assertEquals(listOf(3L, 2L, 1L), history.map { it.id })
            assertEquals(emptyList<WorkoutExercise>(), history.first().exercises)
            assertEquals(draft, repository.readDraft().draft)
            repeat(2) {
                val result = repository.loadStrengthHistory()
                assertEquals(setOf("squat"), result.keys)
                val set = result.getValue("squat").sessions.single().heaviestActual
                assertEquals(1L, set.sessionId)
                assertEquals(LoadUnit.Pounds, set.load.unit)
                assertEquals(95.0, set.load.value, 0.0)
                assertEquals(43.09127515, set.load.toKilograms(), 1e-9)
                // Compare complete rows, including the exact original JSON of invalid sets.
                assertEquals(originalSessions, database.originalSessions())
                assertEquals(token, repository.readDraft().token)
                assertEquals(payload, WorkoutDraftJson.encode(requireNotNull(repository.readDraft().draft)))
            }
        }
    }

    private fun WorkoutDatabase.originalSessions(): List<WorkoutSessionEntity> = openHelper.readableDatabase.query(
        "SELECT id, performed_at, notes, exercises_json FROM workout_sessions ORDER BY performed_at DESC, id DESC",
    ).use { rows ->
        buildList {
            while (rows.moveToNext()) {
                add(WorkoutSessionEntity(rows.getLong(0), rows.getLong(1), rows.getString(2), rows.getString(3)))
            }
        }
    }

    // Malformed data is a legacy input, so exercise the real migration instead of writing bad v4 records.
    private suspend fun withLegacyStrength(
        original: List<WorkoutSessionEntity>,
        test: suspend (WorkoutDatabase) -> Unit,
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "strength-input-" + UUID.randomUUID()
        try {
            context.openOrCreateDatabase(name, 0, null).use { db ->
                db.execSQL(
                    "CREATE TABLE workout_sessions (id INTEGER NOT NULL PRIMARY KEY, " +
                        "performed_at INTEGER NOT NULL, notes TEXT NOT NULL, exercises_json TEXT NOT NULL)",
                )
                for (row in original) {
                    db.execSQL(
                        "INSERT INTO workout_sessions VALUES (?, ?, ?, ?)",
                        arrayOf<Any>(row.id, row.performedAt, row.notes, row.exercisesJson),
                    )
                }
                db.version = 1
            }
            val database = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
                .addMigrations(WorkoutDatabase.MIGRATION_4_5,
                    WorkoutDatabase.MIGRATION_1_2, WorkoutDatabase.MIGRATION_2_3, isolatedMigration(context, name),
                ).build()
            try {
                test(database)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
