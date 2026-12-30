package com.simplejim.tracker.data

import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Record device-specific costs without making correctness depend on emulator speed. */
@RunWith(AndroidJUnit4::class)
class LargeHistoryMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val name = "large-history-${UUID.randomUUID()}"
    private val directory = File(target.cacheDir, name)
    private val path = target.getDatabasePath(name)
    private val input = object : ContextWrapper(target) {
        override fun getDataDir() = directory
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            error("Only the synthetic preference XML is available")
    }
    @get:Rule val helper = MigrationTestHelper(instrumentation, WorkoutDatabase::class.java)

    @Test fun largeUpgradeCanRollBackRetryAndReopen() = runBlocking<Unit> {
        try {
            seed()
            val sampling = AtomicBoolean(true)
            val monitor = thread(name = "upgrade-sampler") { sample(sampling) }
            try {
                val start = SystemClock.elapsedRealtime()
                interruptUpgrade()
                val retry = SystemClock.elapsedRealtime()
                val database = open()
                try {
                    val db = database.openHelper.writableDatabase
                    val upgraded = SystemClock.elapsedRealtime()
                    verifyHistory(database)
                    val ready = SystemClock.elapsedRealtime()
                    Log.i(
                        TAG,
                        "rollbackMs=${retry - start} retryOpenMs=${upgraded - retry} " +
                            "historyMs=${ready - upgraded} retryThroughHistoryMs=${ready - retry}",
                    )
                    assertEquals(20, count(db, "DISTINCT workout_id", "legacy_unreadable"))
                    assertEquals(10_000, count(db, "*", "set_entry WHERE technique_ok IS NOT NULL"))
                    assertEquals(2_500, count(db, "*", "set_entry WHERE original_position=0 AND to_failure=1"))
                    assertEquals(2_500, count(db, "*", "set_entry WHERE original_position=5 AND technique_ok=0"))
                    assertEquals(5_000, count(db, "*",
                        "set_entry WHERE original_position IN (10,19) AND technique_ok=1 AND to_failure=0"))
                    db.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
                } finally {
                    database.close()
                }
                val restart = SystemClock.elapsedRealtime()
                val reopened = open()
                try {
                    verifyHistory(reopened)
                    Log.i(TAG, "reopenThroughHistoryMs=${SystemClock.elapsedRealtime() - restart}")
                    val cleanup = SystemClock.elapsedRealtime()
                    check(reopened.cleanupRecovery(input))
                    Log.i(TAG, "cleanupMs=${SystemClock.elapsedRealtime() - cleanup}")
                    verifyHistory(reopened)
                    val sql = reopened.openHelper.readableDatabase
                    assertEquals(20, count(sql, "DISTINCT workout_id", "legacy_unreadable"))
                    assertEquals(10_000, count(sql, "*", "set_entry WHERE technique_ok IS NOT NULL"))
                    assertEquals(0, count(sql, "*", "legacy_unreadable WHERE source='recovery_review_inputs'"))
                } finally {
                    reopened.close()
                }
            } finally {
                sampling.set(false)
                monitor.join()
            }
        } finally {
            target.deleteDatabase(name)
            directory.deleteRecursively()
        }
    }

    private fun open() = Room.databaseBuilder(target, WorkoutDatabase::class.java, name)
        .addMigrations(WorkoutDatabase.MIGRATION_4_5, WorkoutDatabase.MIGRATION_3_4(input))
        .addCallback(WorkoutDatabase.INITIALIZE)
        .build()

    private fun count(db: SupportSQLiteDatabase, field: String, from: String): Int =
        db.query("SELECT COUNT($field) FROM $from").use {
            check(it.moveToFirst())
            it.getInt(0)
        }

    private suspend fun verifyHistory(database: WorkoutDatabase) {
        val history = WorkoutRepository(database).loadWorkouts()
        assertEquals(2_520, history.size)
        assertEquals(20, history.count { it.hasUnreadableDetails })
        assertEquals(50_000, history.sumOf { row -> row.exercises.sumOf { it.sets.size } })
        assertTrue(history.last().notes == largeText())
        assertEquals(1_500, database.cardioDao().entries().size)
    }

    private fun interruptUpgrade() {
        val upgrade = WorkoutDatabase.MIGRATION_3_4(input)
        var converted = false
        val interrupted = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                upgrade.migrate(db)
                converted = true
                error("Synthetic failure before commit")
            }
        }
        val result = runCatching { helper.runMigrationsAndValidate(name, 4, false, interrupted).close() }
        assertTrue("Failure must occur after all rows were converted", converted && result.isFailure)
        target.openOrCreateDatabase(name, 0, null).use { db ->
            assertEquals(3, db.version)
            db.rawQuery("SELECT count(*) FROM workout_sessions", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(2_520, it.getInt(0))
            }
        }
    }

    private fun largeText() = "x🚲".repeat(500_000) // 2.5 MB in UTF-8

    private fun seed() {
        val sets = (1..20).joinToString(",") { """{"weight":110,"reps":5}""" }
        val json = """[{"name":"Synthetic lift","sets":[$sets]}]"""
        val prefs = File(directory, "shared_prefs")
        check(prefs.mkdirs())
        File(prefs, "set_reviews.xml").bufferedWriter().use { writer ->
            writer.appendLine("<map>")
            val choices = mapOf(0 to "tested", 5 to "excluded", 10 to "met", 19 to "met")
            repeat(2_500) { i ->
                val id = BASE_TIME + i
                for ((position, choice) in choices) {
                    val key = "$id/0/$position/$id/${110.0.toBits()}/5/Synthetic lift"
                    writer.appendLine("""<string name="$key">$choice</string>""")
                }
            }
            writer.appendLine("</map>")
        }
        helper.createDatabase(name, 3).use { db ->
            db.beginTransaction()
            try {
                val large = largeText()
                repeat(2_520) { i ->
                    val details = when {
                        i < 2_500 -> json
                        i == 2_500 -> large
                        else -> "damaged-$i"
                    }
                    val id = BASE_TIME + i
                    db.execSQL("INSERT INTO workout_sessions VALUES(?,?,?,?)",
                        arrayOf<Any>(id, id, if (i == 0) large else "", details))
                }
                repeat(1_500) { i ->
                    db.execSQL(
                        "INSERT INTO cardio_entries VALUES(?,?,'OUTDOOR_RUN',1500,5000,'KILOMETER',NULL,NULL,NULL)",
                        arrayOf<Any>("synthetic-$i", BASE_TIME + i),
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    // Poll both the fixture files (including journals/WAL) and volume-wide free space.
    // Free-space deltas include temporary files and unrelated device activity.
    private fun sample(sampling: AtomicBoolean) {
        fun databaseBytes() = listOf("", "-wal", "-shm", "-journal").sumOf { File("$path$it").length() }
        val initial = databaseBytes()
        val free = directory.usableSpace
        var peak = initial
        var minFree = free
        var peakPss = 0L
        var latency = 0L
        do {
            peak = maxOf(peak, databaseBytes())
            minFree = minOf(minFree, directory.usableSpace)
            peakPss = maxOf(peakPss, Debug.getPss())
            val start = SystemClock.elapsedRealtime()
            instrumentation.runOnMainSync {}
            latency = maxOf(latency, SystemClock.elapsedRealtime() - start)
            Thread.sleep(100)
        } while (sampling.get())
        Log.i(TAG, "sourceBytes=$initial peakDbBytes=$peak freeSpaceDeltaBytes=${free - minFree} " +
            "peakPssKiB=$peakPss maxMainQueueMs=$latency")
    }

    private companion object {
        const val TAG = "SimpleJimBenchmark"
        const val BASE_TIME = 1_700_000_000_000L
    }
}
