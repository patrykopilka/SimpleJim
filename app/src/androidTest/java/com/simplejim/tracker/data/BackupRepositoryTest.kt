package com.simplejim.tracker.data

import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.PendingWorkoutSave
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.scoring.RunReview
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** A provider can revoke access, truncate a write, or change a file after the picker closes. */
internal class TestFolder : BackupDocuments, AutoCloseable {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(target.cacheDir, "backup-test-${UUID.randomUUID()}").apply { check(mkdirs()) }
    val tree: Uri = Uri.parse("content://test/folder")
    val files = mutableMapOf<Uri, File>()
    var revoked = false
    var truncated = false
    var allowDeletion = true
    var onSafety: () -> Unit = {}

    fun device() = object : ContextWrapper(target) {
        private val dir = File(root, UUID.randomUUID().toString()).apply { check(mkdirs()) }
        override fun getCacheDir() = dir
        override fun getNoBackupFilesDir() = dir
        override fun getFilesDir() = dir
    }

    override fun grant(folder: Uri) { check(!revoked) }
    override fun release(folder: Uri) {}
    override fun create(folder: Uri, name: String): Uri {
        check(!revoked)
        val uri = Uri.withAppendedPath(folder, name)
        check(uri !in files)
        files[uri] = File(root, name)
        if (name.startsWith("simplejim-safety-")) onSafety()
        return uri
    }

    override fun write(document: Uri): OutputStream {
        check(!revoked)
        return files.getValue(document).outputStream()
    }

    override fun read(document: Uri): InputStream {
        check(!revoked)
        val file = files.getValue(document)
        return if (truncated) file.readBytes().copyOf(3).inputStream() else file.inputStream()
    }

    override fun remove(document: Uri) {
        check(allowDeletion)
        check(files.remove(document)!!.delete())
    }
    override fun close() { root.deleteRecursively() }
}

@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val run = CardioEntry("run", 1700000000000, "OUTDOOR_RUN", 1500, 5000, "KILOMETER")
    private val draft = WorkoutDraft("in progress", listOf(DraftExercise(1, "Squat", listOf(DraftSet("102.", "")))))
    private val saved = WorkoutDraft("saved", listOf(DraftExercise(1, "Squat", listOf(DraftSet("102.0625", "5")))))

    private fun test(action: suspend TestFolder.(WorkoutDatabase, BackupRepository) -> Unit) = runBlocking<Unit> {
        TestFolder().use { folder ->
            val db = fresh()
            try {
                folder.action(db, BackupRepository(folder.device(), db, folder))
            } finally {
                db.close()
            }
        }
    }

    private fun fresh() = Room.inMemoryDatabaseBuilder(target, WorkoutDatabase::class.java)
        .addCallback(WorkoutDatabase.INITIALIZE).build()

    private fun WorkoutDatabase.generation() = openHelper.writableDatabase
        .compileStatement("SELECT generation FROM backup_state").use { it.simpleQueryForLong() }

    private suspend fun expected(problem: BackupProblem, block: suspend () -> Unit) {
        val failure = runCatching { block() }.exceptionOrNull()
        assertEquals(failure?.stackTraceToString(), problem, (failure as? BackupFailure)?.problem)
    }

    @Test fun cleanInstallRestoresHistoryReviewsSettingsAndDraftAndKeepsItsOwnFolder() = test { source, copies ->
        val history = WorkoutRepository(source)
        val request = checkNotNull(PendingWorkoutSave().prepare(saved) { error(it) })
        val result = history.commitWorkout(request, history.readDraft().token, saved)
        history.writeDraft(result.token, draft)
        source.cardioDao().insert(run)
        ReviewStore(source).updateRun(run.id, RunReview(confirmed = true))
        source.settings.reload()
        source.settings.saveTheme("dark")
        source.settings.saveGroup("F")
        copies.chooseFolder(tree)
        val original = files.keys.single()
        assertArrayEquals(files.getValue(original).readBytes(), copies.shareFile().readBytes())
        val targetDb = fresh()
        try {
            val restore = BackupRepository(device(), targetDb, this)
            assertNull(restore.status().folder)
            val newFolder = Uri.parse("content://test/other")
            restore.chooseFolder(newFolder)
            val preview = restore.preview(restore.open(original))
            assertTrue(preview.incoming.hasDraft)
            assertEquals(1L, preview.incoming.cardio)
            assertEquals(1L, preview.incoming.workouts)
            assertEquals(0L, preview.current.workouts)
            assertTrue(WorkoutRepository(targetDb).loadWorkouts().isEmpty())
            // Replace the picker's document. Only the private, previewed bytes are eligible.
            files.getValue(original).writeText("different")
            restore.restore(preview)
            val restored = WorkoutRepository(targetDb)
            assertEquals(history.loadWorkouts(), restored.loadWorkouts())
            assertEquals(history.readDraft(), restored.readDraft())
            assertEquals(source.cardioDao().entries(), targetDb.cardioDao().entries())
            assertEquals(ReviewStore(source).read().runs, ReviewStore(targetDb).read().runs)
            assertEquals("dark", targetDb.settings.values.value.themeKey)
            assertEquals("F", targetDb.settings.values.value.group)
            assertEquals(newFolder, restore.status().folder)
            val safety = files.keys.single { "simplejim-safety-" in it.toString() }
            restore.preview(restore.open(safety)).use { assertEquals(0L, it.incoming.workouts) }
            repeat(11) { restore.backUpNow() }
            assertTrue(safety in files && original in files)
            assertEquals(12, files.size)
        } finally {
            targetDb.close()
        }
    }

    @Test fun restoringOneEntryFromAnArchiveInvalidatesOlderPreviewsAndSchedulesANewCopy() = test { db, copies ->
        val cardio = db.cardioDao()
        cardio.insert(run)
        val reviews = ReviewStore(db)
        reviews.updateRun(run.id, RunReview(confirmed = true))
        val original = cardio.entries().single()
        cardio.delete(cardio.openEdit(run.id))
        copies.chooseFolder(tree)
        val file = files.keys.single()
        val deleted = RecentlyDeleted(db).entries().single()
        val targetDb = fresh()
        try {
            val imported = BackupRepository(device(), targetDb, this)
            imported.chooseFolder(Uri.parse("content://test/other"))
            imported.restore(imported.preview(imported.open(file)))
            imported.automaticIfDue()
            val before = files.size
            val bin = RecentlyDeleted(targetDb)
            imported.preview(imported.open(file)).use { preview ->
                assertEquals(0L, preview.incoming.cardio)
                val restoredDeletion = bin.entries().single()
                assertEquals(deleted, restoredDeletion)
                bin.restore(restoredDeletion)
                expected(BackupProblem.Changed) { imported.restore(preview) }
            }
            assertEquals(original.copy(revision = deleted.revision + 1), targetDb.cardioDao().entries().single())
            assertEquals(RunReview(confirmed = true), ReviewStore(targetDb).read().runs[run.id])
            imported.automaticIfDue()
            assertEquals(before + 1, files.size)
            imported.preview(imported.open(files.keys.last())).use { assertEquals(1L, it.incoming.cardio) }
        } finally {
            targetDb.close()
        }
    }

    @Test fun importingAnOldBackupKeepsTheOriginalExpiryAndCleanupLeavesARestorableCopy() = test { db, copies ->
        val history = WorkoutRepository(db)
        val request = checkNotNull(PendingWorkoutSave().prepare(saved) { error(it) })
        val result = history.commitWorkout(request, history.readDraft().token, saved)
        history.writeDraft(result.token, draft)
        val edit = history.openEdit(result.workout.id)
        history.undoWorkout(history.saveEdit(edit, edit.draft.copy(notes = "edited")))
        history.deleteWorkout(history.openEdit(result.workout.id))
        val deleted = RecentlyDeleted(db).entries().single()
        val cutoff = Instant.ofEpochMilli(deleted.deletedAt).plus(Duration.ofDays(30))
        val before = RecentlyDeleted(db, Clock.fixed(cutoff.minusMillis(1), ZoneOffset.UTC))
        val expired = RecentlyDeleted(db, Clock.fixed(cutoff, ZoneOffset.UTC))
        copies.chooseFolder(tree)
        val original = files.keys.single()
        val bytes = files.getValue(original).readBytes()

        assertEquals(1, expired.cleanup())
        copies.restore(copies.preview(copies.open(original)))
        assertEquals(deleted, before.entries().single())
        assertTrue(expired.entries().isEmpty())
        copies.automaticIfDue()
        val count = files.size
        copies.preview(copies.open(original)).use { preview ->
            assertEquals(1, expired.cleanup())
            expected(BackupProblem.Changed) { copies.restore(preview) }
        }
        copies.automaticIfDue()
        assertEquals(count + 1, files.size)
        // Archive validation rejects orphaned edit and deletion logs, including consumed Undo records.
        copies.restore(copies.preview(copies.open(files.keys.last())))
        assertTrue(before.entries().isEmpty())
        assertTrue(history.loadWorkouts().isEmpty())
        assertEquals(draft, history.readDraft().draft)
        assertArrayEquals(bytes, files.getValue(original).readBytes())
    }

    @Test fun badReadbackAndAccessLossKeepLastGoodFileAndRetryNeverSavesTwice() = test { db, copies ->
        val local = device()
        val automatic = BackupRepository(local, db, this)
        automatic.chooseFolder(tree)
        val checked = automatic.shareFile().readBytes()
        val last = automatic.status().lastBackup
        db.cardioDao().insert(run)
        revoked = true
        expected(BackupProblem.Write) { automatic.automaticIfDue() }
        val reopened = BackupRepository(local, db, this)
        assertEquals(BackupProblem.Write, reopened.status().problem)
        assertEquals(last, reopened.status().lastBackup)
        revoked = false
        truncated = true
        expected(BackupProblem.Write) { reopened.automaticIfDue() }
        truncated = false
        assertArrayEquals(checked, reopened.shareFile().readBytes())
        reopened.automaticIfDue()
        assertNull(reopened.status().problem)
        val count = files.size
        reopened.automaticIfDue()
        assertEquals(count, files.size)
        assertEquals(1, db.cardioDao().entries().size)
        copies.automaticIfDue() // A different installation has no grant.
        assertEquals(count, files.size)
    }

    @Test fun wrongPasswordAndModifiedCiphertextDoNotChangeDataOrWriteSafetyCopies() = test { db, copies ->
        val password = UUID.randomUUID().toString().toCharArray()
        copies.setPassword(password)
        copies.chooseFolder(tree)
        val file = files.keys.single()
        db.cardioDao().insert(run)
        copies.open(file).use { selected ->
            assertTrue(selected.encrypted)
            expected(BackupProblem.InvalidFile) { copies.preview(selected, charArrayOf('x')) }
            copies.preview(selected, password).use { assertEquals(0L, it.incoming.cardio) }
        }
        val original = files.getValue(file).readBytes()
        original[original.lastIndex] = (original.last().toInt() xor 1).toByte()
        files.getValue(file).writeBytes(original)
        copies.open(file).use { selected ->
            expected(BackupProblem.InvalidFile) { copies.preview(selected, password) }
        }
        assertTrue(runCatching { copies.shareFile() }.isFailure)
        assertEquals(1, db.cardioDao().entries().size)
        assertEquals(1, files.size)
    }

    @Test fun safetyFailureInterruptionAndDraftChangeAllPreserveTheLiveVersion() = test { db, copies ->
        copies.chooseFolder(tree)
        db.cardioDao().insert(run)
        val repo = WorkoutRepository(db)
        val input = files.keys.single()
        copies.preview(copies.open(input)).use { preview ->
            truncated = true
            expected(BackupProblem.SafetyCopy) { copies.restore(preview) }
            truncated = false
            assertEquals(1, db.cardioDao().entries().size)
            val sql = db.openHelper.writableDatabase
            sql.execSQL("CREATE TRIGGER interrupted BEFORE INSERT ON workout BEGIN SELECT RAISE(ABORT,'stop'); END")
            assertTrue(runCatching { copies.restore(preview) }.isFailure)
            sql.execSQL("DROP TRIGGER interrupted")
            assertEquals(1, db.cardioDao().entries().size)
            assertEquals(1L, db.generation())
            repo.writeDraft(repo.readDraft().token, draft)
            expected(BackupProblem.Changed) { copies.restore(preview) }
            assertEquals(draft, repo.readDraft().draft)
        }
        copies.preview(copies.open(input)).use { preview ->
            onSafety = { db.openHelper.writableDatabase.execSQL("UPDATE backup_state SET generation=generation+1") }
            expected(BackupProblem.Changed) { copies.restore(preview) }
            assertEquals(1, db.cardioDao().entries().size)
            assertEquals(draft, repo.readDraft().draft)
        }
    }

    @Test fun draftChangesIgnoreAutomaticBackupButEveryCommittedHistoryChangeCountsOnce() = test { db, copies ->
        copies.chooseFolder(tree)
        val history = WorkoutRepository(db)
        val token = history.writeDraft(history.readDraft().token, saved)
        copies.automaticIfDue()
        assertEquals(1, files.size)
        val request = checkNotNull(PendingWorkoutSave().prepare(saved) { error(it) })
        val result = history.commitWorkout(request, token, saved)
        history.commitWorkout(request, token, saved)
        assertEquals(1L, db.generation())
        val edit = history.openEdit(result.workout.id)
        history.undoWorkout(history.saveEdit(edit, edit.draft.copy(notes = "edited")))
        history.undoWorkout(history.deleteWorkout(history.openEdit(result.workout.id)))
        assertEquals(5L, db.generation())
        val cardio = db.cardioDao()
        cardio.insert(run)
        assertEquals(-1L, cardio.insert(run))
        val before = cardio.openEdit(run.id)
        cardio.undo(cardio.saveEdit(before, before.entry.copy(durationSeconds = 1510)))
        cardio.undo(cardio.delete(cardio.openEdit(run.id)))
        ReviewStore(db).updateRun(run.id, RunReview(confirmed = true))
        assertEquals(11L, db.generation())
        copies.setAutomatic(false)
        copies.automaticIfDue()
        assertEquals(1, files.size)
        copies.setAutomatic(true)
        assertEquals(2, files.size)
    }

    @Test fun observerDetectsCommittedSqlChangesAndMissedSavesOnReopen() = runBlocking<Unit> {
        TestFolder().use { folder ->
            val db = fresh()
            val copies = BackupRepository(folder.device(), db, folder)
            val observed = Channel<Long>(Channel.UNLIMITED)
            try {
                copies.chooseFolder(folder.tree)
                val observer = launch {
                    copies.observe {
                        copies.automaticIfDue()
                        observed.send(db.generation())
                    }
                }
                try {
                    withTimeout(10_000) {
                        assertEquals(0L, observed.receive())
                        db.cardioDao().insert(run)
                        while (observed.receive() != 1L) continue
                        ReviewStore(db).updateRun(run.id, RunReview(confirmed = true))
                        while (observed.receive() != 2L) continue
                    }
                } finally {
                    observer.cancelAndJoin()
                }
                copies.automaticIfDue()
                assertEquals(3, folder.files.size)
            } finally {
                db.close()
            }
        }
    }

    @Test fun revokedRecoveryAndRetainedBytesBlockExportAndRestoreEvenAfterPreview() = test { db, copies ->
        copies.chooseFolder(tree)
        val original = files.keys.single()
        copies.preview(copies.open(original)).use { preview ->
            db.openHelper.writableDatabase.execSQL("UPDATE recovery_state SET phase='verify'")
            expected(BackupProblem.Recovery) { copies.restore(preview) }
            expected(BackupProblem.Recovery) { copies.backUpNow() }
            assertEquals(1, files.size)
        }
        ReviewFixture().use { f ->
            f.session(9, "damaged")
            f.open().openHelper.writableDatabase
            val migrated = f.open()
            check(migrated.cleanupRecovery(f.source))
            migrated.openHelper.writableDatabase.execSQL("UPDATE legacy_unreadable SET resolved_at=12")
            val protected = BackupRepository(device(), migrated, this)
            expected(BackupProblem.PasswordRequired) { protected.chooseFolder(tree) }
            assertEquals(1, files.size)
            val password = UUID.randomUUID().toString().toCharArray()
            protected.setPassword(password)
            expected(BackupProblem.PasswordRequired) { protected.setPassword(null) }
            protected.preview(protected.open(files.keys.last()), password).use {
                assertTrue(it.incoming.recoveryParts > 0)
            }
        }
    }

    @Test fun deletionFailureIsVisibleAndRetriedAfterAnotherCheckedCopy() = test { _, copies ->
        copies.chooseFolder(tree)
        allowDeletion = false
        repeat(10) { copies.backUpNow() }
        assertEquals(11, files.size)
        assertEquals(BackupProblem.Cleanup, copies.status().problem)
        allowDeletion = true
        copies.backUpNow()
        assertEquals(10, files.size)
        assertNull(copies.status().problem)
    }

    @Test fun androidCopyIsPreservedOutsideTheStagingPathUntilConfirmed() = test { db, copies ->
        copies.chooseFolder(tree)
        val local = device()
        val staged = File(local.filesDir, "cloud/latest.simplejim")
        files.values.single().copyTo(staged)
        db.cardioDao().insert(run)
        val restored = BackupRepository(local, db, this)
        assertTrue(restored.status().cloudAvailable)
        assertFalse(staged.exists())
        restored.chooseFolder(tree)
        restored.preview(restored.open(null)).use {
            assertEquals(0L, it.incoming.cardio)
            assertEquals(1L, it.current.cardio)
            restored.restore(it)
        }
        assertFalse(restored.status().cloudAvailable)
        assertTrue(db.cardioDao().entries().isEmpty())
    }

    @Test fun returningToAFolderAfterReopenResumesOnlyItsOwnTenCopyLimit() = test { db, otherInstall ->
        val local = device()
        val first = BackupRepository(local, db, this)
        val secondFolder = Uri.parse("content://test/second")
        first.chooseFolder(tree)
        repeat(9) { first.backUpNow() }
        val original = files.keys.toList()
        assertEquals(10, original.size)

        // Neither the safety copy nor another installation's backup belongs in rotation.
        first.restore(first.preview(first.open(original.last())))
        val safety = files.keys.last()
        assertTrue(safety.lastPathSegment!!.startsWith("simplejim-safety-"))
        otherInstall.chooseFolder(tree)
        val foreign = files.keys.last()
        val inFirst = files.keys.toSet()

        first.chooseFolder(secondFolder)
        repeat(9) { first.backUpNow() }
        val inSecond = files.keys - inFirst
        assertEquals(10, inSecond.size)
        assertTrue(files.keys.containsAll(inFirst))
        val replaced = original[1]
        files.getValue(replaced).writeText("replaced outside SimpleJim")

        val reopened = BackupRepository(local, db, this)
        reopened.chooseFolder(tree)
        assertFalse(original.first() in files)
        assertTrue(files.keys.containsAll(original.drop(1)))
        repeat(20) { reopened.backUpNow() }
        val preserved = setOf(safety, foreign, replaced)
        val newest = files.keys - inSecond - preserved
        assertEquals(10, newest.size)
        assertTrue(newest.none { it in original })
        assertTrue(files.keys.containsAll(inSecond + preserved))
        assertEquals("replaced outside SimpleJim", files.getValue(replaced).readText())

        // The second folder must also resume its own rotation on the next switch.
        BackupRepository(local, db, this).chooseFolder(secondFolder)
        assertFalse(inSecond.first() in files)
        assertTrue(files.keys.containsAll(inSecond.drop(1) + newest + preserved))
        assertEquals(20 + preserved.size, files.size)
    }

    @Test fun pruningSkipsDocumentsThatWereReplacedOutsideSimpleJim() = test { _, copies ->
        copies.chooseFolder(tree)
        val original = files.values.single()
        original.writeText("unrelated")
        repeat(12) { copies.backUpNow() }
        assertEquals("unrelated", original.readText())
        assertEquals(11, files.size)
    }
}
