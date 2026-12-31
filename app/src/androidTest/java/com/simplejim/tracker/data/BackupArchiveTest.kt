package com.simplejim.tracker.data

import androidx.room.Room
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.WorkoutDraft
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.time.LocalDate
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupArchiveTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun fresh() = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java)
        .addCallback(WorkoutDatabase.INITIALIZE).build()

    private inline fun <T> WorkoutDatabase.useDb(block: (WorkoutDatabase) -> T): T =
        try { block(this) } finally { close() }

    private suspend fun ReviewFixture.cleaned(): WorkoutDatabase {
        open().openHelper.writableDatabase
        return open().also { check(it.cleanupRecovery(source)) }
    }

    private val WorkoutDatabase.db: SupportSQLiteDatabase get() = openHelper.writableDatabase

    private suspend fun WorkoutDatabase.write(file: File, encrypted: Boolean = false) =
        withTransaction { ArchiveAccess.write(db, file, encrypted) }

    private suspend fun WorkoutDatabase.replace(file: File, encrypted: Boolean = false) =
        withTransaction { ArchiveAccess.replace(db, file, encrypted) }

    private fun WorkoutDatabase.value(query: String) = db.compileStatement(query).use { it.simpleQueryForString() }

    private suspend fun WorkoutDatabase.rejected(file: File, encrypted: Boolean = false) {
        val initial = WorkoutRepository(this).readDraft()
        val settings = value("SELECT coalesce(age,'') FROM app_settings")
        val result = runCatching { replace(file, encrypted) }
        assertTrue(result.exceptionOrNull() is Exception)
        assertEquals(initial, WorkoutRepository(this).readDraft())
        assertEquals(settings, value("SELECT coalesce(age,'') FROM app_settings"))
    }

    @Test fun roundTripIncludesLargeChangesExactLoadsPartialDraftAndDeletedActivities() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val id = 9_007_199_254_740_993L // Must not round through a double.
            f.session(id, """[{"name":"Squat","sets":[{"weight":102.0625,"reps":5}]}]""")
            f.run("kept")
            f.run("removed")
            val source = f.cleaned()
            val repo = WorkoutRepository(source)
            val large = "n".repeat(2_100_000) + "\nŻ 🏋"
            // The snapshot spans two fields larger than a CursorWindow and exceeds 4 MiB.
            source.db.execSQL("UPDATE workout SET notes=? WHERE status='done'", arrayOf(large))
            source.db.execSQL("UPDATE workout_exercise SET recorded_name=?", arrayOf(large))
            val edit = repo.openEdit(id)
            val undo = repo.saveEdit(edit, edit.draft.copy(notes = "Revised"))
            val draft = WorkoutDraft(
                "Draft\n\u0000📝",
                listOf(DraftExercise(7, "", listOf(DraftSet("012.", "", "p1")))),
                LocalDate.of(2024, 2, 29),
            )
            repo.writeDraft(repo.readDraft().token, draft)
            source.cardioDao().run { delete(openEdit("removed")) }
            source.db.execSQL("UPDATE app_settings SET age='33',vo2_value='42.050',design='test'")
            val file = File(f.prefs, "roundtrip")
            val summary = source.write(file)
            assertEquals(BackupSummary(summary.createdAt, 1, 1, true, 0), summary)
            ZipFile(file).use { zip ->
                assertEquals(10, zip.size())
                assertFalse(zip.entries().asSequence().any { it.name in setOf("recovery_state.jsonl", "backup_state.jsonl") })
            }
            fresh().useDb { target ->
                val checkpoint = target.value("SELECT id FROM recovery_state")
                target.db.execSQL("UPDATE backup_state SET generation=42, completed=41")
                assertEquals(summary, target.replace(file))
                assertEquals("42|41", target.value("SELECT generation||'|'||completed FROM backup_state"))
                assertEquals(checkpoint, target.value("SELECT id FROM recovery_state"))
                assertEquals("33|42.050|test", target.value("SELECT age||'|'||vo2_value||'|'||design FROM app_settings"))
                val restored = WorkoutRepository(target)
                assertEquals(repo.readDraft(), restored.readDraft())
                assertEquals(repo.loadWorkouts(), restored.loadWorkouts())
                assertEquals(source.cardioDao().entries(), target.cardioDao().entries())
                assertEquals("1", target.value("SELECT count(*) FROM cardio_entry WHERE deleted_at IS NOT NULL"))
                // The original receipt checks the exact byte count and SHA-256 of the snapshot.
                restored.undoWorkout(undo)
                assertEquals(large, restored.loadWorkouts().single().notes)
            }
        }
    }

    @Test fun resolvedPartsAndBlockedDraftRequireProtectionAndKeepOriginalLinks() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, "!".repeat(600_000))
            f.sql("INSERT INTO workout_draft VALUES(1,8,?)", byteArrayOf(0, -1, 17))
            val source = f.cleaned()
            source.db.execSQL("UPDATE legacy_unreadable SET resolved_at=123 WHERE source='workout_sessions'")
            val file = File(f.prefs, "protected")
            assertTrue(runCatching { source.write(file) }.exceptionOrNull() is IllegalArgumentException)
            assertFalse(file.exists())
            val summary = source.write(file, true)
            assertEquals(3L, summary.recoveryParts)
            fresh().useDb { target ->
                target.rejected(file)
                assertEquals(summary, target.replace(file, true))
                val restored = WorkoutRepository(target).readDraft()
                assertTrue(restored.blocked)
                assertEquals(WorkoutRepository(source).readDraft(), restored)
                assertEquals("00FF11", target.value("SELECT hex(payload) FROM legacy_unreadable WHERE source='workout_draft'"))
                val query = """SELECT count(*) FROM legacy_unreadable l JOIN workout w ON w.id=l.workout_id
                    WHERE resolved_at=123 AND w.session_key=1 AND substr(payload,1,1)=x'21'"""
                assertEquals("2", target.value(query))
                val forged = File(f.prefs, "forged")
                rewrite(file, forged, "legacy_unreadable") { it.lines().drop(1).joinToString("\n") }
                target.rejected(forged, true)
                rewrite(file, forged, "legacy_unreadable") { it.replace("workout_sessions", "recovery_review_inputs") }
                target.rejected(forged, true)
                rewrite(file, forged, "legacy_unreadable", encrypted = false) { it }
                target.rejected(forged)
            }
        }
    }

    @Test fun damagedZipAndMalformedRowsWithFreshChecksumsDoNotReplaceData() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val file = File(f.prefs, "base")
            val forged = File(f.prefs, "forged")
            fresh().useDb { it.write(file) }
            fresh().useDb { db ->
                // Prove the fixture generates a good checksum and reaches the row reader.
                rewrite(file, forged, "workout") { it }
                db.replace(forged)
                db.db.execSQL("UPDATE app_settings SET age='47'")
                db.db.execSQL("UPDATE workout SET revision=99")
                for ((from, to) in listOf(
                    "\"draft_slot\":1" to "\"draft_slot\":2",
                    "\"revision\":0" to "\"revision\":9223372036854775807",
                    "\"revision\":0" to "\"revision\":9223372036854775808",
                    "\"revision\":0" to "\"revision\":\"0\"",
                    "\"revision\":0" to "\"revision\":0,\"revision\":1",
                    "\"draft_state\":\"empty\"" to "\"draft_state\":\"editing\"",
                    "\"zone_inferred\":0" to "\"zone_inferred\":2",
                )) {
                    rewrite(file, forged, "workout") { check(from in it); it.replace(from, to) }
                    db.rejected(forged)
                }
                rewrite(file, forged, "app_settings") { it.replace("\"settings\"", "\"unrecognized\"") }
                db.rejected(forged)
                rewrite(file, forged, "app_settings") { it.replace("\"age\":null", "\"age\":\"${"9".repeat(4097)}\"") }
                db.rejected(forged)
                file.copyTo(forged, overwrite = true)
                RandomAccessFile(forged, "rw").use { it.seek(5); it.write(99) }
                db.rejected(forged)
                forged.writeBytes(file.readBytes().dropLast(1).toByteArray())
                db.rejected(forged)
            }
        }
    }

    @Test fun unfinishedCleanupBlocksBothDirectionsInsideTheTransaction() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            fresh().useDb { db ->
                val file = File(f.prefs, "base")
                db.write(file)
                db.db.execSQL("UPDATE recovery_state SET phase='verify'")
                db.rejected(file)
                assertTrue(runCatching { db.write(file) }.exceptionOrNull() is IllegalStateException)
                db.db.execSQL("UPDATE recovery_state SET phase='ready'")
                db.replace(file)
            }
        }
    }

    /** Small, deliberately untrusted fixtures with valid per-table and whole-file digests. */
    private fun rewrite(
        file: File, output: File, table: String, encrypted: Boolean? = null, transform: (String) -> String,
    ) {
        val entries = ZipFile(file).use { zip ->
            zip.entries().asSequence().associate { entry ->
                entry.name to zip.getInputStream(entry).bufferedReader().use { it.readText() }
            }.toMutableMap()
        }
        val name = "$table.jsonl"
        val changed = transform(entries.getValue(name))
        entries[name] = changed
        val manifest = JSONObject(entries.getValue("manifest.json"))
        if (encrypted != null) manifest.put("encrypted", encrypted)
        manifest.getJSONObject("tables").getJSONObject(table)
            .put("rows", changed.count { it == '\n' })
            .put("sha256", checksum(changed.toByteArray()))
        entries["manifest.json"] = manifest.toString()
        ZipOutputStream(output.outputStream()).use { zip ->
            zip.setComment("0".repeat(44))
            for ((path, content) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        val bytes = output.readBytes()
        val digest = checksum(bytes.copyOf(bytes.size - 44))
        RandomAccessFile(output, "rw").use { it.seek(bytes.size - 44L); it.writeBytes(digest) }
    }

    private fun checksum(bytes: ByteArray) =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
}
