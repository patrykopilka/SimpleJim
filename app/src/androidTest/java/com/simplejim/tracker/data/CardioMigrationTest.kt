package com.simplejim.tracker.data

import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.cardio.CardioEntry
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardioMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val exercise = """[{"name":"Squat","sets":[{"weight":95,"reps":8}]}]"""
    // The schema-2 format predates draft set IDs.
    private val payload = """{"version":1,"notes":"","exercises":[{"id":2,"name":"Squat","sets":[{"weight":"102.","reps":""}]}]}"""

    @Test fun fromOneRetainsStrengthAndAddsAnEmptyDraftAndCardio() = upgrade(1)
    @Test fun fromTwoRetainsStrengthAndPartialDraftAndAddsCardio() = upgrade(2)

    private fun upgrade(version: Int) = runBlocking<Unit> {
        val name = "room-cardio-migration-" + UUID.randomUUID()
        val source = object : ContextWrapper(context) {
            override fun getDataDir() = File(context.cacheDir, name)
        }
        try {
            context.openOrCreateDatabase(name, 0, null).use { db ->
                db.execSQL(
                    "CREATE TABLE workout_sessions (id INTEGER NOT NULL PRIMARY KEY, " +
                        "performed_at INTEGER NOT NULL, notes TEXT NOT NULL, exercises_json TEXT NOT NULL)",
                )
                db.execSQL("INSERT INTO workout_sessions VALUES (9, 123, 'synthetic', ?)", arrayOf(exercise))
                if (version == 2) {
                    db.execSQL(
                        "CREATE TABLE workout_draft (id INTEGER NOT NULL PRIMARY KEY, " +
                            "revision INTEGER NOT NULL, payload_json TEXT)",
                    )
                    db.execSQL("INSERT INTO workout_draft VALUES (1, 5, ?)", arrayOf(payload))
                }
                db.version = version
            }

            val zone = ZoneId.of("Asia/Tokyo")
            fun CardioEntry.stamped() = copy(localDate = day(zone), zoneId = zone.id)
            val treadmill = CardioEntry(
                "treadmill", 101, "TREADMILL", 1575, distanceThousandths = 2500,
                distanceUnit = "MILE", inclineThousandths = -1000,
            ).stamped()
            val stairs = CardioEntry(
                "stairs", 102, "STAIRS", 930, floorThousandths = 70500, levelThousandths = 7000,
            ).stamped()
            val run = CardioEntry("run", 103, "OUTDOOR_RUN", 1692, 4200, "KILOMETER").stamped()
            val walk = CardioEntry("walk", 104, "OUTDOOR_WALK", 3750, 3750, "MILE").stamped()

            suspend fun reopen(expected: List<CardioEntry>, block: suspend (CardioDao) -> Unit) {
                val db = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
                    .addMigrations(WorkoutDatabase.MIGRATION_4_5,
                        WorkoutDatabase.MIGRATION_1_2, WorkoutDatabase.MIGRATION_2_3,
                        WorkoutDatabase.MIGRATION_3_4(source),
                    )
                    .addCallback(WorkoutDatabase.INITIALIZE)
                    .build()
                try {
                    checkHistoryAndDraft(db, version)
                    val dao = db.cardioDao()
                    assertEquals(expected, dao.entries())
                    block(dao)
                } finally {
                    db.close()
                }
            }

            reopen(emptyList()) { dao ->
                assertTrue(dao.insert(treadmill) != -1L)
                assertEquals(-1L, dao.insert(treadmill))
                assertEquals(treadmill, dao.entry(treadmill.id))
                assertTrue(dao.insert(stairs) != -1L)
            }
            reopen(listOf(stairs, treadmill)) { dao ->
                assertTrue(dao.insert(run) != -1L)
                assertTrue(dao.insert(walk) != -1L)
            }
            reopen(listOf(walk, run, stairs, treadmill)) { dao ->
                assertEquals(walk, dao.entry(walk.id))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private suspend fun checkHistoryAndDraft(db: WorkoutDatabase, version: Int) {
        val sql = db.openHelper.readableDatabase
        assertEquals(5, sql.version)
        // The three input tables stay intact, even after new cardio writes and reopens.
        sql.query("SELECT id, performed_at, notes, exercises_json FROM workout_sessions").use {
            assertTrue(it.moveToFirst())
            assertEquals(9L, it.getLong(0))
            assertEquals(123L, it.getLong(1))
            assertEquals("synthetic", it.getString(2))
            assertEquals(exercise, it.getString(3))
            assertFalse(it.moveToNext())
        }
        sql.query("SELECT id, revision, payload_json FROM workout_draft").use {
            if (version == 2) {
                assertTrue(it.moveToFirst())
                assertEquals(1L, it.getLong(0))
                assertEquals(5L, it.getLong(1))
                assertEquals(payload, it.getString(2))
            }
            assertFalse(it.moveToNext())
        }
        sql.query("SELECT * FROM cardio_entries").use { assertFalse(it.moveToFirst()) }
        sql.query("SELECT from_v3, zone_inferred FROM workout WHERE status='done'").use {
            assertTrue(it.moveToFirst())
            assertEquals(1, it.getInt(0))
            assertEquals(1, it.getInt(1))
        }
        sql.query("SELECT from_v3, zone_inferred FROM cardio_entry").use {
            while (it.moveToNext()) {
                assertEquals(0, it.getInt(0))
                assertEquals(0, it.getInt(1))
            }
        }
        sql.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }

        val repository = WorkoutRepository(db)
        val history = repository.loadWorkouts().single()
        assertEquals(9L, history.id)
        assertEquals(9L, history.savedAt)
        assertEquals(123L, history.performedAt)
        assertEquals("synthetic", history.notes)
        val zone = ZoneId.of(requireNotNull(history.zoneId))
        assertEquals(Instant.ofEpochMilli(history.performedAt).atZone(zone).toLocalDate(), history.localDate)
        assertFalse(history.hasUnreadableDetails)
        val squat = history.exercises.single()
        assertEquals("Squat", squat.name)
        val set = squat.sets.single()
        assertEquals(95.0, set.weight, 0.0)
        assertEquals(8, set.reps)
        assertFalse(set.setId.isNullOrBlank())

        val stored = repository.readDraft()
        assertFalse(stored.blocked)
        if (version == 1) {
            assertEquals(0L, stored.revision)
            assertNull(stored.draft)
        } else {
            assertEquals(5L, stored.revision)
            assertEquals(WorkoutDraftJson.decode(payload), stored.draft)
            val partial = requireNotNull(stored.draft).exercises.single().sets.single()
            assertEquals("102.", partial.weight)
            assertEquals("", partial.reps)
        }
    }
}
