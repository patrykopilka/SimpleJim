package com.simplejim.tracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.PendingWorkoutSave
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.standards.LifterProfile
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpreadsheetExporterTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val run = CardioEntry("r", 1700000000000, "OUTDOOR_RUN", 1500, 5000, "KILOMETER")
    private val lift = WorkoutDraft("Private notes", listOf(
        DraftExercise(1, "Squat", listOf(DraftSet("102.0625", "5"))),
    ))

    private fun test(action: suspend TestSpreadsheetFolder.(WorkoutDatabase) -> Unit) = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(target, WorkoutDatabase::class.java)
            .addCallback(WorkoutDatabase.INITIALIZE).build()
        try {
            db.settings.reload()
            TestSpreadsheetFolder().action(db)
        } finally {
            db.close()
        }
    }

    private fun TestSpreadsheetFolder.text(result: SpreadsheetResult, file: String) =
        files(result.folder).getValue("$file.csv").toString(Charsets.UTF_8)

    @Test fun onlyCurrentCommittedVersionsAreVisibleIncludingAfterUndo() = test { db ->
        val history = WorkoutRepository(db)
        val saved = history.commitWorkout(checkNotNull(PendingWorkoutSave().prepare(lift) { error(it) }),
            history.readDraft().token, lift)
        history.writeDraft(saved.token, WorkoutDraft("Hidden", listOf(
            DraftExercise(2, "Private draft", listOf(DraftSet("102.", ""))),
        )))
        val draft = history.readDraft()
        val id = history.loadWorkouts().single().id
        val dao = db.cardioDao()
        dao.insert(run)
        val export = SpreadsheetExporter(target, db, SpreadsheetDocuments(this))
        val original = export.export(tree)
        assertTrue(text(original, "sets").contains(",Squat,1,102.0625,lb,5,"))
        assertFalse(text(original, "sets").contains("Private"))
        val edit = history.openEdit(id)
        val exercise = edit.draft.exercises.single()
        val change = history.saveEdit(edit, edit.draft.copy(exercises = listOf(
            exercise.copy(sets = listOf(exercise.sets.single().copy(weight = "112"))),
        )))
        val activity = dao.openEdit(run.id)
        val revised = dao.saveEdit(activity, activity.entry.copy(durationSeconds = 1521))
        val changed = export.export(tree)
        assertTrue(text(changed, "sets").contains(",112,lb,5,"))
        assertFalse(text(changed, "sets").contains("102.0625"))
        assertTrue(text(changed, "cardio").contains(",1521,s,5,km,"))
        assertFalse(text(changed, "cardio").contains("1500"))
        history.undoWorkout(change)
        dao.undo(revised)
        val deleted = history.deleteWorkout(history.openEdit(id))
        val removed = dao.delete(dao.openEdit(run.id))
        val empty = export.export(tree)
        assertEquals(0, empty.sets)
        assertEquals(0, empty.cardio)
        assertFalse(text(empty, "sets").contains("Squat"))
        history.undoWorkout(deleted)
        dao.undo(removed)
        val restored = export.export(tree)
        for (key in listOf("sets", "cardio", "bodyweight")) assertEquals(text(original, key), text(restored, key))
        assertEquals(draft, history.readDraft())
    }

    @Test fun restoringOneActivityAtATimeReturnsOnlyItsOriginalRowsToCsv() = test { db ->
        val history = WorkoutRepository(db)
        val request = checkNotNull(PendingWorkoutSave().prepare(lift) { error(it) })
        val saved = history.commitWorkout(request, history.readDraft().token, lift)
        history.writeDraft(saved.token, WorkoutDraft("Hidden", listOf(
            DraftExercise(2, "Private draft", listOf(DraftSet("102.", ""))),
        )))
        val draft = history.readDraft()
        val cardio = db.cardioDao()
        cardio.insert(run)
        val export = SpreadsheetExporter(target, db, SpreadsheetDocuments(this))
        val original = export.export(tree)
        history.deleteWorkout(history.openEdit(saved.workout.id))
        cardio.delete(cardio.openEdit(run.id))
        val hidden = export.export(tree)
        assertEquals(0, hidden.sets)
        assertEquals(0, hidden.cardio)

        val bin = RecentlyDeleted(db)
        bin.restore(bin.entries().single { it.workout != null })
        val partial = export.export(tree)
        assertEquals(text(original, "sets"), text(partial, "sets"))
        assertEquals(text(hidden, "cardio"), text(partial, "cardio"))
        bin.restore(bin.entries().single())
        val restored = export.export(tree)
        assertEquals(text(original, "cardio"), text(restored, "cardio"))
        assertEquals(text(original, "sets"), text(restored, "sets"))
        assertEquals(draft, history.readDraft())
    }

    @Test fun flushedProfileAndHistoryShareOneSnapshotEvenWhenTheProviderTriggersAnEdit() = test { db ->
        val export = SpreadsheetExporter(target, db, SpreadsheetDocuments(this))
        db.settings.saveProfile(LifterProfile("M", 29, "72.500".toBigDecimal(), "kg"))
        var edited = false
        onWrite = {
            if (!edited) {
                edited = true
                assertFalse(db.inTransaction())
                db.openHelper.writableDatabase.execSQL("UPDATE app_settings SET bodyweight='88'")
                runBlocking { db.cardioDao().insert(run) }
            }
        }
        val first = export.export(tree)
        assertTrue(edited)
        assertEquals(0, first.cardio)
        assertTrue(text(first, "bodyweight").endsWith("current_profile,,72.500,kg\r\n"))
        assertFalse(text(first, "cardio").contains("Outdoor run"))
        val second = export.export(tree)
        assertTrue(text(second, "bodyweight").endsWith("current_profile,,88,kg\r\n"))
        assertTrue(text(second, "cardio").contains("Outdoor run"))
    }

    @Test fun incompleteRecoveryAndFailedSettingsBlockPublication() = test { db ->
        val export = SpreadsheetExporter(target, db, SpreadsheetDocuments(this))
        val sql = db.openHelper.writableDatabase
        onWrite = { fail("Should not start writing") }
        sql.execSQL("UPDATE recovery_state SET phase='verify'")
        assertTrue(runCatching { export.export(tree) }.exceptionOrNull() is IllegalStateException)
        sql.execSQL("UPDATE recovery_state SET phase='ready'")
        sql.execSQL("CREATE TRIGGER reject BEFORE UPDATE ON app_settings BEGIN SELECT RAISE(ABORT,'failed'); END")
        db.settings.saveTheme("dark")
        assertTrue(runCatching { export.export(tree) }.exceptionOrNull() is IllegalStateException)
        assertTrue(db.settings.saveFailed.value)
    }

    @Test fun retryDoesNotAcknowledgePendingBackupsOrLeavePrivateStagingFiles() = test { db ->
        TestFolder().use { backup ->
            val device = backup.device()
            val copies = BackupRepository(device, db, backup)
            copies.chooseFolder(backup.tree)
            val status = copies.status()
            db.cardioDao().insert(run)
            val staging = File(device.cacheDir, "spreadsheet-export")
            val export = SpreadsheetExporter(device, db, SpreadsheetDocuments(this))
            revoked = true
            assertTrue(runCatching { export.export(tree) }.isFailure)
            assertFalse(staging.exists())
            revoked = false
            assertEquals(1, export.export(tree).cardio)
            assertFalse(staging.exists())
            assertEquals(status, copies.status())
            assertEquals(1, backup.files.size)
            copies.automaticIfDue()
            assertEquals(2, backup.files.size)
        }
    }

    @Test fun retainedRecoveryBytesAreNeverExportedAndAnUnusableWeightIsFlagged() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, """[{"name":"Squat","sets":[{"weight":42,"reps":3},{"private":"secret"}]}]""")
            f.sql("INSERT INTO cardio_entries(id,recorded_at,kind,duration_seconds) VALUES('id',1700000000000,'STAIRS',900)")
            f.preference("comparison") { putString("bodyweight", "60.500") }
            f.open().openHelper.writableDatabase
            val db = f.open()
            check(db.cleanupRecovery(f.source))
            val folder = TestSpreadsheetFolder()
            val result = SpreadsheetExporter(target, db, SpreadsheetDocuments(folder)).export(folder.tree)
            assertEquals(1, result.incompleteWorkouts)
            assertEquals(1, result.incompleteCardio)
            assertEquals(1, result.sets)
            assertTrue(result.invalidWeight)
            assertEquals(0, result.bodyweight)
            assertTrue(folder.text(result, "sets").contains(",42,lb,3,true"))
            assertTrue(folder.text(result, "cardio").contains(",Stair machine,,,,,,,,,true"))
            assertFalse(folder.text(result, "sets").contains("secret"))
            assertFalse(folder.text(result, "bodyweight").contains("60.500"))
        }
    }
}
