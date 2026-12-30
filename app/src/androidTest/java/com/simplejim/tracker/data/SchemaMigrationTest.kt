package com.simplejim.tracker.data

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.RoomDatabase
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
    private val latest = tables + setOf("recovery_state", "change_log")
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

    // validateDroppedTables=false is necessary for the frozen originals. Compare
    // every other application object with a clean creation, including index definitions.
    private fun SupportSQLiteDatabase.schema(legacy: Boolean): List<String> {
        val names = retained.joinToString(",") { "'$it'" }
        val filter = if (legacy) "IN" else "NOT IN"
        return column(
            """SELECT type||':'||name||':'||coalesce(sql,'') FROM sqlite_master
               WHERE tbl_name $filter ($names) AND tbl_name NOT IN ('android_metadata','room_master_table')
               ORDER BY type,name""",
        ).map { it.replace(Regex("[\\s`]"), "") }
    }

    @Test fun exportedThreeUpgradesInPlaceAndMatchesFreshFour() = fixture { name, migration ->
        val notes = "a🧰\u0000".repeat(440_000)
        val bad = "x🚲".repeat(520_000)
        val originals = helper.createDatabase(name, 3).use { db ->
            val rows = """[{"name":" Squat  ","sets":[{"weight":1.005,"reps":2},{"weight":102.0625,"reps":3}]}]"""
            db.execSQL("INSERT INTO workout_sessions VALUES(11,8,?,?)", arrayOf(notes, rows))
            db.execSQL("INSERT INTO workout_sessions VALUES(12,9,'intact','[]')")
            db.execSQL("INSERT INTO workout_draft VALUES(1,17,?)", arrayOf(bad))
            db.execSQL("INSERT INTO cardio_entries VALUES('x',10,'UNKNOWN',2,NULL,NULL,NULL,NULL,NULL)")
            db.schema(legacy = true)
        }
        val baseline = helper.createDatabase("$name-new", 4)
        val objects = "SELECT type||':'||name FROM sqlite_master WHERE type IN ('index','trigger','view') ORDER BY name"
        val fresh = try {
            baseline.run {
                assertEquals(tables, applicationTables())
                column(objects) to schema(legacy = false)
            }
        } finally {
            baseline.close()
            context.deleteDatabase("$name-new")
        }
        helper.runMigrationsAndValidate(name, 4, false, migration).use { db ->
            assertEquals(tables + retained, db.applicationTables())
            assertEquals(originals, db.schema(legacy = true))
            assertEquals(fresh.second, db.schema(legacy = false))
            assertEquals(fresh.first, db.column(objects).filterNot { it == "index:sqlite_autoindex_cardio_entries_1" })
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

    @Test fun exportedFourUpgradesWithoutRetiringEvidenceAndMatchesFreshFive() = fixture { name, migration ->
        val fresh = Room.databaseBuilder(context, WorkoutDatabase::class.java, "$name-new")
            .addCallback(WorkoutDatabase.INITIALIZE).build()
        val schema = try {
            fresh.openHelper.writableDatabase.run {
                assertEquals(latest, applicationTables())
                assertEquals(listOf("ready"), column("SELECT phase FROM recovery_state"))
                schema(legacy = false)
            }
        } finally {
            fresh.close()
            context.deleteDatabase("$name-new")
        }
        helper.createDatabase(name, 3).use { db ->
            db.execSQL("INSERT INTO workout_sessions VALUES(21,42,'keep','[]')")
        }
        helper.runMigrationsAndValidate(name, 4, false, migration).close()
        helper.runMigrationsAndValidate(name, 5, false, WorkoutDatabase.MIGRATION_4_5).use { db ->
            assertEquals(latest + retained, db.applicationTables())
            assertEquals(schema, db.schema(legacy = false))
            assertEquals(listOf("verify"), db.column("SELECT phase FROM recovery_state"))
            assertEquals(listOf("keep"), db.column("SELECT notes FROM workout_sessions WHERE id=21"))
            assertEquals(listOf("keep"), db.column("SELECT notes FROM workout WHERE session_key=21"))
            assertTrue(db.column("PRAGMA foreign_key_check").isEmpty())
        }
    }

    @Test fun nativeFourHasNoLegacyWork() = fixture { name, _ ->
        helper.createDatabase(name, 4).close()
        helper.runMigrationsAndValidate(name, 5, true, WorkoutDatabase.MIGRATION_4_5).use { db ->
            assertEquals(latest, db.applicationTables())
            assertEquals(listOf("ready"), db.column("SELECT phase FROM recovery_state"))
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

    @Test fun foreignKeyCheckRejectsAnOrphanBeforeCommit() = fixture { name, migration ->
        helper.createDatabase(name, 3).close()
        var rejected = false
        val inject = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val fault = object : SupportSQLiteDatabase by db {
                    override fun query(query: String): android.database.Cursor {
                        if (query == "PRAGMA foreign_key_check") {
                            db.execSQL("PRAGMA defer_foreign_keys=ON")
                            db.execSQL("INSERT INTO exercise_alias VALUES ('a','bench','missing',1,1,NULL)")
                        }
                        return db.query(query)
                    }
                }
                try {
                    migration.migrate(fault)
                } catch (failure: IllegalStateException) {
                    rejected = failure.message == "Unlinked history"
                    throw failure
                }
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(name, 4, false, inject).close() }.isFailure)
        assertTrue(rejected)
        helper.runMigrationsAndValidate(name, 4, false, migration).use {
            assertEquals(listOf("0"), it.column("SELECT count(*) FROM exercise_alias"))
        }
    }

    @Test fun sqliteFullRollsBackAndUpgradeRetriesWithMoreSpace() = fixture { name, migration ->
        helper.createDatabase(name, 3).use {
            it.execSQL("INSERT INTO workout_sessions VALUES(12,9,'keep','[]')")
        }
        var full = false
        val constrained = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Constrain only this connection. Never fill the test device's filesystem.
                val pages = db.column("PRAGMA page_count").single().toLong()
                check(db.column("PRAGMA max_page_count=$pages").single().toLong() == pages)
                try {
                    migration.migrate(db)
                } catch (failure: android.database.sqlite.SQLiteFullException) {
                    full = true
                    throw failure
                }
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(name, 4, false, constrained).close() }.isFailure)
        assertTrue(full)
        helper.runMigrationsAndValidate(name, 4, false, migration).use {
            assertEquals(listOf("keep"), it.column("SELECT notes FROM workout WHERE session_key=12"))
        }
    }

    @Test fun concurrentFreshOpenCreatesOneSlotAndEnforcesForeignKeys() {
        // Scheduling determines which pooled connection answers the first query.
        repeat(10) { checkConcurrentFreshOpen() }
    }

    private fun checkConcurrentFreshOpen() = fixture { name, _ ->
        val db = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
            .openHelperFactory(PreservingOpenHelper()).addCallback(WorkoutDatabase.INITIALIZE).build()
        val threads = java.util.concurrent.Executors.newFixedThreadPool(2)
        val start = java.util.concurrent.CyclicBarrier(2)
        try {
            val attempts = List(2) {
                threads.submit<List<String>> {
                    start.await(10, java.util.concurrent.TimeUnit.SECONDS)
                    db.openHelper.writableDatabase.column("SELECT id FROM workout WHERE draft_slot=1")
                }
            }
            assertEquals(1, attempts.map { it.get(20, java.util.concurrent.TimeUnit.SECONDS).single() }.distinct().size)
            val active = db.openHelper.writableDatabase
            assertEquals(listOf("1"), active.column("PRAGMA foreign_keys"))
            val orphan = runCatching { active.execSQL("INSERT INTO exercise_alias VALUES ('a','bench','missing',1,1,NULL)") }
            assertTrue(orphan.exceptionOrNull() is android.database.sqlite.SQLiteConstraintException)
        } finally {
            threads.shutdownNow()
            db.close()
            File(context.noBackupFilesDir, "$name.opened").delete()
        }
    }

    @Test fun foreignKeysAreEnabledOnTheWriterAndASeparateWalReader() = fixture { name, _ ->
        val db = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .openHelperFactory(PreservingOpenHelper()).addCallback(WorkoutDatabase.INITIALIZE).build()
        val reader = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val active = db.openHelper.writableDatabase
            // Pin the primary connection so the other thread must use a pooled reader.
            active.beginTransactionNonExclusive()
            try {
                assertEquals(listOf("1"), active.column("PRAGMA foreign_keys"))
                // A bare PRAGMA may request the busy writer, so use a read-only SELECT.
                val value = reader.submit<List<String>> { active.column("SELECT * FROM pragma_foreign_keys") }
                assertEquals(listOf("1"), value.get(10, java.util.concurrent.TimeUnit.SECONDS))
            } finally {
                active.endTransaction()
            }
        } finally {
            reader.shutdownNow()
            db.close()
            File(context.noBackupFilesDir, "$name.opened").delete()
        }
    }

    @Test fun emptyVersionsAndFreshCreationKeepOneStableDraftAcrossTwoReopens() {
        for (version in 0..3) fixture { name, migration ->
            if (version > 0) {
                val old = helper.createDatabase(name, 3)
                old.use {
                    if (version < 3) it.execSQL("DROP TABLE cardio_entries")
                    if (version < 2) it.execSQL("DROP TABLE workout_draft")
                    if (version < 3) {
                        it.execSQL("DROP TABLE room_master_table")
                        it.version = version
                    }
                    if (version == 3) it.execSQL("INSERT INTO workout_draft VALUES(1,17,NULL)")
                }
            }
            // Malformed leftover preferences must never be touched during fresh creation.
            val directory = File(context.cacheDir, "$name/shared_prefs")
            if (version == 0) {
                check(directory.mkdirs())
                File(directory, "set_reviews.xml").writeText("<map>")
            }
            try {
                var slot: String? = null
                repeat(3) {
                    val storage = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
                        .addCallback(WorkoutDatabase.INITIALIZE)
                        .addMigrations(WorkoutDatabase.MIGRATION_4_5, WorkoutDatabase.MIGRATION_1_2, WorkoutDatabase.MIGRATION_2_3, migration)
                        .build()
                    try {
                        val db = storage.openHelper.writableDatabase
                        assertEquals(5, db.version)
                        assertEquals(if (version == 0) latest else latest + retained, db.applicationTables())
                        val id = db.column("SELECT id FROM workout").single()
                        if (slot == null) slot = id
                        assertEquals(slot, id)
                        val revision = if (version == 3) 17 else 0
                        assertEquals(listOf("empty:$revision"), db.column(
                            "SELECT draft_state||':'||revision FROM workout WHERE status='draft' AND draft_slot=1",
                        ))
                        assertEquals(listOf(if (version == 0) "0" else "3"), db.column(
                            "SELECT count(*) FROM legacy_unreadable WHERE source='recovery_review_inputs'",
                        ))
                        assertTrue(db.column("SELECT id FROM cardio_entry").isEmpty())
                        assertTrue(db.column("PRAGMA foreign_key_check").isEmpty())
                    } finally {
                        storage.close()
                    }
                }
            } finally {
                if (version == 0) File(context.cacheDir, name).deleteRecursively()
            }
        }
    }
}
