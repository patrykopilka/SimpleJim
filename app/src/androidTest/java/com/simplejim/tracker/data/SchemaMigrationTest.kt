package com.simplejim.tracker.data

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SchemaMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    @get:Rule val helper = MigrationTestHelper(instrumentation, WorkoutDatabase::class.java)
    private val tables = setOf("exercise", "exercise_alias", "workout", "workout_exercise",
        "set_entry", "cardio_entry", "legacy_unreadable")
    private val retained = setOf("workout_sessions", "workout_draft", "cardio_entries")

    private fun fixture(block: (String, Migration) -> Unit) {
        val name = "upgrade-" + UUID.randomUUID()
        val isolated = object : ContextWrapper(context) {
            override fun getDataDir() = File(context.cacheDir, name)
        }
        try {
            block(name, WorkoutDatabase.MIGRATION_3_4(isolated))
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun SupportSQLiteDatabase.column(sql: String): List<String> = query(sql).use {
        buildList { while (it.moveToNext()) add(it.getString(0)) }
    }

    private fun SupportSQLiteDatabase.applicationTables() = column(
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT IN ('android_metadata','room_master_table')",
    ).toSet()

    @Test fun exportedThreeUpgradesInPlaceAndMatchesFreshFour() = fixture { name, migration ->
        val notes = "a🧰\u0000".repeat(440_000)
        val bad = "x🚲".repeat(520_000)
        helper.createDatabase(name, 3).use { db ->
            val rows = """[{"name":" Squat  ","sets":[{"weight":1.005,"reps":2},{"weight":102.0625,"reps":3}]}]"""
            db.execSQL("INSERT INTO workout_sessions VALUES(11,8,?,?)", arrayOf(notes, rows))
            db.execSQL("INSERT INTO workout_sessions VALUES(12,9,'intact','[]')")
            db.execSQL("INSERT INTO workout_draft VALUES(1,17,?)", arrayOf(bad))
            db.execSQL("INSERT INTO cardio_entries VALUES('x',10,'UNKNOWN',2,NULL,NULL,NULL,NULL,NULL)")
        }
        val baseline = Room.databaseBuilder(context, WorkoutDatabase::class.java, "$name-new")
            .addCallback(WorkoutDatabase.INITIALIZE).build()
        val objects = "SELECT type||':'||name FROM sqlite_master WHERE type IN ('index','trigger','view') ORDER BY name"
        val fresh = try {
            baseline.openHelper.writableDatabase.run {
                assertEquals(tables, applicationTables())
                column(objects)
            }
        } finally {
            baseline.close()
            context.deleteDatabase("$name-new")
        }
        helper.runMigrationsAndValidate(name, 4, false, migration).use { db ->
            assertEquals(tables + retained, db.applicationTables())
            assertEquals(fresh, db.column(objects).filterNot { it == "index:sqlite_autoindex_cardio_entries_1" })
            assertTrue(db.column("PRAGMA foreign_key_check").isEmpty())
            assertEquals(listOf("ok"), db.column("PRAGMA quick_check"))
            assertEquals(listOf("1"), db.column(
                "SELECT notes=(SELECT notes FROM workout_sessions WHERE id=11) FROM workout WHERE session_key=11",
            ))
            assertEquals(listOf("0","0"), db.column("SELECT details_incomplete FROM workout WHERE status='done'"))
            assertEquals(listOf("1005"), db.column("SELECT load_thousandths FROM set_entry WHERE position=0"))
            assertEquals(listOf("102.0625"), db.column("SELECT load_exact_text FROM set_entry WHERE position=1"))
            assertEquals(listOf("1"), db.column("SELECT details_incomplete FROM cardio_entry WHERE entry_key='x'"))
            assertEquals(listOf("17:blocked"), db.column("SELECT revision||':'||draft_state FROM workout WHERE draft_slot=1"))
            var offset = 0
            val expected = bad.toByteArray()
            db.query("SELECT payload FROM legacy_unreadable WHERE source='workout_draft' ORDER BY part").use { rows ->
                while (rows.moveToNext()) {
                    val bytes = rows.getBlob(0)
                    assertTrue(bytes.size <= 512 * 1024)
                    assertArrayEquals(expected.copyOfRange(offset, offset + bytes.size), bytes)
                    offset += bytes.size
                }
            }
            assertEquals(expected.size, offset)
        }
    }

    @Test fun interruptedConversionRollsBackIncludingVersionAndCanRetry() = fixture { name, migration ->
        helper.createDatabase(name, 3).use { it.execSQL("INSERT INTO workout_sessions VALUES(1,1,'original','[]')") }
        val interrupt = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migration.migrate(db)
                db.execSQL("UPDATE workout_sessions SET notes='uncommitted'")
                error("simulated interruption")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(name, 4, false, interrupt).close() }.isFailure)
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals(3, db.version)
            db.rawQuery("SELECT notes FROM workout_sessions", null).use {
                assertTrue(it.moveToFirst())
                assertEquals("original", it.getString(0))
            }
        }
        helper.runMigrationsAndValidate(name, 4, false, migration).use {
            assertEquals(listOf("original"), it.column("SELECT notes FROM workout WHERE status='done'"))
        }
    }
}
