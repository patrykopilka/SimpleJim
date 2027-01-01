package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.RunReview
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecentlyDeletedTest {
    private val lifts = """[
        {"name":"Squat","sets":[{"weight":102.0625,"reps":5},{"weight":95,"reps":4}]},
        {"name":"Row","sets":[{"weight":40,"reps":8}]}
    ]"""

    private suspend fun ReviewFixture.cleaned(): WorkoutDatabase {
        open().openHelper.writableDatabase
        return open().also { check(it.cleanupRecovery(source)) }
    }

    private fun WorkoutDatabase.number(sql: String) =
        openHelper.readableDatabase.compileStatement(sql).use { it.simpleQueryForLong() }

    private fun WorkoutDatabase.at(time: Long) =
        RecentlyDeleted(this, Clock.fixed(Instant.ofEpochMilli(time), ZoneOffset.UTC))

    @Test fun reopeningRestoresOnlyTheLastSavedSetsWithOriginalIdsReviewsNotesAndDraft() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(42, lifts)
            val db = f.cleaned()
            val history = WorkoutRepository(db)
            val reviews = ReviewStore(db)
            val first = history.loadWorkouts().single().exercises.first().sets.first()
            reviews.updateSet(42, checkNotNull(first.setId), Confirmation(true, true))
            val draft = WorkoutDraft("typing", listOf(DraftExercise(3, "Row", listOf(DraftSet("102.", "")))))
            history.writeDraft(history.readDraft().token, draft)
            val slot = history.readDraft()
            val edit = history.openEdit(42)
            val squat = edit.draft.exercises.first()
            val day = LocalDate.of(2020, 2, 29)
            history.saveEdit(edit, edit.draft.copy(notes = "Saved", performedDate = day,
                exercises = listOf(squat.copy(sets = squat.sets.take(1)))))
            val saved = history.loadWorkouts()
            val choices = reviews.read().confirmations(saved)
            assertEquals(listOf(Confirmation(true, true)), choices.values.toList())
            assertTrue(RecentlyDeleted(db).entries().isEmpty())
            val undo = history.deleteWorkout(history.openEdit(42))
            assertTrue(history.loadStrengthHistory().isEmpty())
            val reopened = f.open()
            val bin = RecentlyDeleted(reopened)
            val item = bin.entries().single()
            assertEquals(DeletedWorkout("Squat", 1, 1, false), item.workout)
            assertEquals(day, item.date)
            bin.restore(item)
            val after = WorkoutRepository(reopened)
            assertEquals(saved, after.loadWorkouts())
            assertEquals(choices, ReviewStore(reopened).read().confirmations(saved))
            assertEquals(slot, after.readDraft())
            assertEquals(setOf("squat"), after.loadStrengthHistory().keys)
            assertTrue(bin.entries().isEmpty())
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { after.undoWorkout(undo) } }
            assertEquals(saved, WorkoutRepository(f.open()).loadWorkouts())
        }
    }

    @Test fun allCardioKindsPreserveKeysUnitsDatePrecisionAndReviewsAfterRestart() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.run("legacy")
            val db = f.cleaned()
            val dao = db.cardioDao()
            val at = 1_700_000_000_000L
            dao.insert(CardioEntry("t", at, "TREADMILL", 1500, 3107, "MILE", -1001))
            dao.insert(CardioEntry("s", at, "STAIRS", 900, floorThousandths = 81234, levelThousandths = 0))
            dao.insert(CardioEntry("w", at, "OUTDOOR_WALK", 3600, 3001, "MILE", hasTime = false))
            val choice = RunReview(allOut = true, confirmed = true, excluded = true)
            ReviewStore(db).updateRun("legacy", choice)
            val saved = dao.entries()
            assertEquals(4, saved.size)
            for (entry in saved) dao.delete(dao.openEdit(entry.id))
            val reopened = f.open()
            val bin = RecentlyDeleted(reopened)
            val items = bin.entries()
            assertEquals(4, items.size)
            assertEquals(items.map { it.deletedAt }.sortedDescending(), items.map { it.deletedAt })
            assertFalse(items.single { it.cardio?.id == "w" }.cardio!!.hasTime)
            assertNotEquals("legacy", items.single { it.cardio?.id == "legacy" }.id)
            for (item in items) bin.restore(item)
            assertEquals(saved.map { it.copy(revision = it.revision + 2) }, reopened.cardioDao().entries())
            assertEquals(choice, ReviewStore(reopened).read().runs["legacy"])
            assertTrue(bin.entries().isEmpty())
        }
    }

    @Test fun staleRestoreCannotUndoAnotherDeletionOrReplayAfterImmediateUndo() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.run("r")
            val db = f.cleaned()
            val dao = db.cardioDao()
            val bin = RecentlyDeleted(db)
            val undo = dao.delete(dao.openEdit("r"))
            val first = bin.entries().single()
            dao.undo(undo)
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { bin.restore(first) } }
            val next = dao.delete(dao.openEdit("r"))
            val second = bin.entries().single()
            assertThrows(WorkoutRevisionConflict::class.java) {
                runBlocking { bin.restore(first.copy(deletedAt = second.deletedAt)) }
            }
            assertThrows(WorkoutRevisionConflict::class.java) {
                runBlocking { bin.restore(second.copy(deletedAt = second.deletedAt - 1)) }
            }
            assertNull(dao.entry("r"))
            bin.restore(second)
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { bin.restore(second) } }
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { dao.undo(next) } }
            assertEquals(1, dao.entries().size)
        }
    }

    @Test fun recoveryAndFailedWritesLeaveTheDeletionIntactAndRetryable() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(7, lifts)
            val db = f.cleaned()
            val history = WorkoutRepository(db)
            val bin = RecentlyDeleted(db)
            history.deleteWorkout(history.openEdit(7))
            val item = bin.entries().single()
            val sql = db.openHelper.writableDatabase
            val counter = "SELECT generation FROM backup_state"
            val before = db.number(counter)
            sql.execSQL("UPDATE recovery_state SET phase='verify'")
            assertThrows(IllegalStateException::class.java) { runBlocking { bin.entries() } }
            assertThrows(IllegalStateException::class.java) { runBlocking { bin.restore(item) } }
            sql.execSQL("UPDATE recovery_state SET phase='ready'")
            sql.execSQL("""CREATE TRIGGER fail_queue BEFORE UPDATE OF generation ON backup_state
                           BEGIN SELECT RAISE(ABORT,'interrupted'); END""")
            assertThrows(android.database.SQLException::class.java) { runBlocking { bin.restore(item) } }
            assertEquals(before, db.number(counter))
            assertEquals(1L, db.number("SELECT count(*) FROM change_log WHERE deleted_at IS NULL"))
            assertTrue(history.loadWorkouts().isEmpty())
            assertEquals(item, bin.entries().single())
            sql.execSQL("DROP TRIGGER fail_queue")
            bin.restore(item)
            assertEquals(before + 1, db.number(counter))
            assertEquals(7L, history.loadWorkouts().single().id)
        }
    }

    @Test fun unreadableHiddenRecordsDoNotBreakHealthyHistoryOrOtherRestores() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(3, lifts)
            f.run("broken")
            f.run("healthy")
            val db = f.cleaned()
            val history = WorkoutRepository(db)
            history.deleteWorkout(history.openEdit(3))
            for (entry in db.cardioDao().entries()) db.deleteCardio(db.openCardioEdit(entry.id))
            val sql = db.openHelper.writableDatabase
            sql.execSQL("UPDATE set_entry SET reps=0")
            sql.execSQL("UPDATE cardio_entry SET zone='bad zone' WHERE entry_key='broken'")
            val bin = RecentlyDeleted(db)
            val items = bin.entries()
            val damaged = items.single { it.workout == null && it.cardio == null }
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { bin.restore(damaged) } }
            assertThrows(IllegalStateException::class.java) { runBlocking { bin.restore(items.single { it.workout != null }) } }
            assertTrue(history.loadWorkouts().isEmpty())
            bin.restore(items.single { it.cardio?.id == "healthy" })
            assertEquals("healthy", db.cardioDao().entries().single().id)
            assertEquals(2, bin.entries().size)
        }
    }

    @Test fun eligibilityUsesElapsedTimeAndIsCheckedAgainInsideTheRestore() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.run("r")
            val db = f.cleaned()
            db.deleteCardio(db.openCardioEdit("r"))
            val item = RecentlyDeleted(db).entries().single()
            val day = 86_400_000L
            val expiry = item.deletedAt + 30 * day
            assertEquals(30, item.daysLeft(item.deletedAt - day))
            assertEquals(29, item.daysLeft(item.deletedAt + day))
            assertEquals(1, item.daysLeft(expiry - 1))
            assertEquals(0, item.daysLeft(expiry))
            assertEquals(item, db.at(expiry - 1).entries().single())
            assertTrue(db.at(expiry).entries().isEmpty())
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { db.at(expiry).restore(item) } }
            assertNull(db.cardioDao().entry("r"))
            db.at(expiry - 1).restore(item)
            assertNotNull(db.cardioDao().entry("r"))
        }
    }
}
