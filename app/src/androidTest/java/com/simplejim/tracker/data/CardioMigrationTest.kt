package com.simplejim.tracker.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardioMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun upgradeRetainsStrengthRecordsAndPersistsBothTypesOfCardio() = runBlocking<Unit> {
        val name = "room-cardio-migration-" + UUID.randomUUID()
        val path = context.getDatabasePath(name)
        val original = WorkoutSessionEntity(
            9, 123, "synthetic", """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]""",
        )
        // Real schema-2 format from 1.2.0, before draft sets had IDs.
        val payload = """{"version":1,"notes":"","exercises":[{"id":2,"name":"Squat","sets":[{"weight":"102.","reps":""}]}]}"""
        val draft = WorkoutDraftEntity(revision = 5, payloadJson = payload)
        path.parentFile?.mkdirs()
        try {
            SQLiteDatabase.openOrCreateDatabase(path, null).use { database ->
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS workout_sessions (id INTEGER NOT NULL PRIMARY KEY, " +
                        "performed_at INTEGER NOT NULL, notes TEXT NOT NULL, exercises_json TEXT NOT NULL)",
                )
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS workout_draft (id INTEGER NOT NULL PRIMARY KEY, " +
                        "revision INTEGER NOT NULL, payload_json TEXT)",
                )
                database.execSQL("INSERT INTO workout_sessions VALUES (9, 123, 'synthetic', ?)", arrayOf(original.exercisesJson))
                database.execSQL("INSERT INTO workout_draft VALUES (1, 5, ?)", arrayOf(payload))
                database.version = 2
            }
            val treadmill = CardioEntryEntity(
                "treadmill", 101, "TREADMILL", 1575, distanceThousandths = 2500,
                distanceUnit = "MILE", inclineThousandths = -1000,
            )
            val stairs = CardioEntryEntity("stairs", 102, "STAIRS", 930, floorThousandths = 70500, levelThousandths = 7000)
            open(name).apply {
                try {
                    assertEquals(original, workoutDao().getAllSessions().single())
                    assertEquals(draft, workoutDao().readDraft())
                    assertTrue(cardioDao().entries().isEmpty())
                    assertTrue(cardioDao().insert(treadmill) != -1L)
                    assertEquals(-1L, cardioDao().insert(treadmill))
                    assertEquals(treadmill, cardioDao().entry(treadmill.id))
                    cardioDao().insert(stairs)
                } finally {
                    close()
                }
            }
            val outdoorRun = CardioEntryEntity(
                "run", 103, "OUTDOOR_RUN", 1692, distanceThousandths = 4200, distanceUnit = "KILOMETER",
            )
            val outdoorWalk = CardioEntryEntity(
                "walk", 104, "OUTDOOR_WALK", 3750, distanceThousandths = 3750, distanceUnit = "MILE",
            )
            open(name).apply {
                try {
                    assertEquals(listOf(stairs, treadmill), cardioDao().entries())
                    cardioDao().insert(outdoorRun)
                    cardioDao().insert(outdoorWalk)
                    assertEquals(draft, workoutDao().readDraft())
                    assertEquals(original, workoutDao().getAllSessions().single())
                } finally {
                    close()
                }
            }
            open(name).apply {
                try {
                    assertEquals(listOf(outdoorWalk, outdoorRun, stairs, treadmill), cardioDao().entries())
                    assertEquals(original, workoutDao().getAllSessions().single())
                    val restored = workoutDao().readDraft()
                    assertEquals(draft, restored)
                    val set = WorkoutDraftJson.decode(requireNotNull(restored.payloadJson)).exercises.single().sets.single()
                    assertEquals("102.", set.weight)
                    assertEquals("", set.reps)
                } finally {
                    close()
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun open(name: String) = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
        .addMigrations(WorkoutDatabase.MIGRATION_1_2, WorkoutDatabase.MIGRATION_2_3)
        .build()
}
