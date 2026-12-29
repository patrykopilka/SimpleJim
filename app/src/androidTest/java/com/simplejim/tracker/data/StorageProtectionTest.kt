package com.simplejim.tracker.data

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
        }
    }

    private fun open(name: String, factory: PreservingOpenHelper, block: (SupportSQLiteDatabase) -> Unit) {
        val room = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
            .openHelperFactory(factory).build()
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
        open(name, PreservingOpenHelper()) { db -> assertTrue(db.version >= 3) }
        RandomAccessFile(file, "rw").use { it.setLength(0) }
        assertTrue(runCatching { open(name, PreservingOpenHelper()) {} }.isFailure)
        assertEquals(0L, file.length())
    }
}
