package com.simplejim.tracker.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageProtectionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun fixture(test: (String, File) -> Unit) {
        val name = "damage-" + UUID.randomUUID()
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        try {
            test(name, file)
        } finally {
            context.deleteDatabase(name)
            File(context.noBackupFilesDir, "$name.opened").delete()
            File(context.noBackupFilesDir, "$name.before8").deleteRecursively()
            File(context.noBackupFilesDir, "$name.before8.partial").deleteRecursively()
        }
    }

    private fun open(name: String, factory: PreservingOpenHelper, block: (SupportSQLiteDatabase) -> Unit) {
        val room = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
            .openHelperFactory(factory).addCallback(WorkoutDatabase.INITIALIZE).build()
        try {
            block(room.openHelper.writableDatabase)
        } finally {
            room.close()
        }
    }

    @Test fun corruptedHeaderNeverBecomesEmptyHistory() = fixture { name, file ->
        open(name, PreservingOpenHelper()) { }
        RandomAccessFile(file, "rw").use { it.writeBytes("damaged fixture!") }
        val original = file.readBytes()
        val factory = PreservingOpenHelper()
        for (attempt in listOf(factory, factory, PreservingOpenHelper())) {
            assertTrue(runCatching { open(name, attempt) {} }.isFailure)
            assertArrayEquals(original, file.readBytes())
        }
    }

    @Test fun aDamagedTablePageDuringReadDoesNotDeleteTheFile() = fixture { name, file ->
        var offset = 0L
        open(name, PreservingOpenHelper()) { db ->
            db.execSQL("CREATE TABLE invented (v TEXT)")
            db.execSQL("INSERT INTO invented VALUES ('fictional workout')")
            val page = db.query("SELECT rootpage FROM sqlite_master WHERE name='invented'")
                .use { it.moveToFirst(); it.getLong(0) }
            val size = db.query("PRAGMA page_size").use { it.moveToFirst(); it.getLong(0) }
            offset = (page - 1) * size
        }
        RandomAccessFile(file, "rw").use { it.seek(offset); it.write(0xff) }
        val factory = PreservingOpenHelper()
        val failure = runCatching {
            open(name, factory) { db ->
                db.execSQL("CREATE TABLE test_wal (v INTEGER)")
                db.query("SELECT v FROM invented").use { it.moveToFirst() }
            }
        }
        assertTrue(failure.isFailure)
        assertTrue(file.length() > offset)
        assertTrue(factory.unavailable.value)
        assertTrue(runCatching { open(name, factory) {} }.isFailure)
    }

    @Test fun emptyInterruptedInstallAndTruncatedPreviouslyOpenedFileDiffer() = fixture { name, file ->
        file.createNewFile()
        open(name, PreservingOpenHelper()) { db -> assertEquals(8, db.version) }
        RandomAccessFile(file, "rw").use { it.setLength(0) }
        assertTrue(runCatching { open(name, PreservingOpenHelper()) {} }.isFailure)
        assertEquals(0L, file.length())
    }

    @Test fun zeroVersionWithHistoryIsNeverInitializedAsFresh() = fixture { name, file ->
        context.openOrCreateDatabase(name, 0, null).use {
            it.execSQL("CREATE TABLE workout_sessions (id INTEGER PRIMARY KEY)")
            it.execSQL("INSERT INTO workout_sessions VALUES (7)")
            it.version = 0
        }
        val factory = PreservingOpenHelper()
        assertTrue(runCatching { open(name, factory) {} }.isFailure)
        assertTrue(factory.unavailable.value)
        assertTrue(file.length() > 0)
        context.openOrCreateDatabase(name, 0, null).use {
            assertEquals(0, it.version)
            it.rawQuery("SELECT id FROM workout_sessions", null).use { rows ->
                assertTrue(rows.moveToFirst())
                assertEquals(7, rows.getInt(0))
            }
        }
    }

    @Test fun emptyMainWithRollbackJournalIsAmbiguousEvenWithoutAnOpenMarker() {
        for (previouslyOpened in listOf(false, true)) fixture { name, file ->
            val marker = File(context.noBackupFilesDir, "$name.opened")
            if (previouslyOpened) check(marker.createNewFile())
            check(file.createNewFile())
            val journal = File(file.path + "-journal")
            val evidence = "invented journal".encodeToByteArray()
            journal.writeBytes(evidence)
            repeat(2) {
                val factory = PreservingOpenHelper()
                val attempt = runCatching { open(name, factory) {} }
                assertTrue(attempt.exceptionOrNull() is android.database.sqlite.SQLiteDatabaseCorruptException)
                assertTrue(factory.unavailable.value)
                assertEquals(previouslyOpened, marker.exists())
                assertTrue(file.exists())
                assertEquals(0L, file.length())
                assertArrayEquals(evidence, journal.readBytes())
            }
        }
    }

    @Test fun missingDatabaseWithTransactionEvidenceIsPreserved() = fixture { name, file ->
        val wal = File(file.path + "-wal")
        val evidence = "invented sidecar".toByteArray()
        wal.writeBytes(evidence)
        assertTrue(runCatching { open(name, PreservingOpenHelper()) {} }.isFailure)
        assertFalse(file.exists())
        assertArrayEquals(evidence, wal.readBytes())
    }

    @Test fun committedRowInWalSurvivesInterruptedProcessAndUpgrade() = fixture { name, file ->
        // Reproduce an interrupted writer on a disposable fixture. There are no concurrent
        // writers, and no open handles to the copy the upgrade will use.
        val source = "$name-source"
        try {
            context.openOrCreateDatabase(source, 0, null).use { writer ->
                assertTrue(writer.enableWriteAheadLogging())
                writer.execSQL(
                    "CREATE TABLE workout_sessions(id INTEGER NOT NULL PRIMARY KEY, performed_at INTEGER NOT NULL, " +
                        "notes TEXT NOT NULL, exercises_json TEXT NOT NULL)",
                )
                writer.version = 1
                writer.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { check(it.moveToFirst()) }
                writer.execSQL("INSERT INTO workout_sessions VALUES (1,1,'only in wal','[]')")
                val original = context.getDatabasePath(source)
                val wal = File(original.path + "-wal")
                assertTrue(wal.length() > 32)
                original.copyTo(file)
                wal.copyTo(File(file.path + "-wal"))
            }
            val upgraded = isolatedStorage(
                context, name,
                Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
                    .openHelperFactory(PreservingOpenHelper { File(context.cacheDir, "$name/shared_prefs") }),
            )
            try {
                upgraded.openHelper.writableDatabase.query("SELECT notes FROM workout WHERE status='done'").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("only in wal", it.getString(0))
                }
            } finally {
                upgraded.close()
            }
            val copy = File(context.noBackupFilesDir, "$name.before8/$name")
            SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY).use { snapshot ->
                assertEquals(1, snapshot.version)
                snapshot.rawQuery("SELECT notes FROM workout_sessions", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("only in wal", it.getString(0))
                }
            }
        } finally {
            context.deleteDatabase(source)
        }
    }
}
