package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.DraftValidation
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.validateForSave
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecoveryCleanupTest {
    private val squat = """[{"name":"Squat","sets":[{"weight":90,"reps":5}]}]"""
    private val key = "1/0/0/1700000000000/${90.0.toBits()}/5/Squat"

    private fun WorkoutDatabase.count(from: String) =
        openHelper.readableDatabase.compileStatement("SELECT COUNT(*) FROM $from").use { it.simpleQueryForLong() }

    @Test fun skippedVersionWaitsForReopenAndDoesNotReplayResetsDraftOrNewSaves() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, squat)
            f.sql("INSERT INTO workout_draft VALUES(1,17,'bad draft')")
            f.run("old")
            f.preference("run_reviews") { putStringSet("old", setOf("confirmed")) }
            f.preference("set_reviews") { putString(key, "tested") }
            val db = f.open()
            val reviews = ReviewStore(db)
            val repo = WorkoutRepository(db)
            val original = repo.loadWorkouts().single()
            assertFalse(db.cleanupRecovery(f.source))
            assertEquals(RecoveryStatus.Reopen, reviews.read().recovery)
            assertThrows(IllegalStateException::class.java) { runBlocking { repo.openEdit(1) } }
            reviews.updateSet(1, original.exercises.single().sets.single().setId!!, Confirmation())
            reviews.updateRun("old", RunReview(excluded = true))
            db.cardioDao().insert(CardioEntry("new", 1750000000000, "STAIRS", 900, floorThousandths = 2000))
            val slot = repo.writeDraft(repo.readDraft().token, null)
            val draft = WorkoutDraft("new", listOf(DraftExercise(1, "Squat", listOf(DraftSet("91", "2")))))
            val exercises = (draft.validateForSave() as DraftValidation.Ready).exercises
            val saved = repo.commitWorkout(WorkoutSession(1750000000000, 1750000000000, "new", exercises), slot, draft)
            repo.writeDraft(saved.token, WorkoutDraft("today", listOf(DraftExercise(1, "Row", listOf(DraftSet("102.", ""))))))
            val current = repo.readDraft()
            val history = repo.loadWorkouts()
            val cardio = db.cardioDao().entries()
            assertEquals(1L, db.count("workout WHERE status='retired_draft'"))
            val reopened = f.open()
            assertTrue(reopened.cleanupRecovery(f.source))
            assertEquals(0L, reopened.count("workout WHERE status='retired_draft'"))
            assertEquals(0L, reopened.count("legacy_unreadable"))
            assertEquals(0L, reopened.count("sqlite_master WHERE name IN ('workout_sessions','workout_draft','cardio_entries')"))
            val fresh = f.open()
            assertTrue(fresh.cleanupRecovery(f.source))
            assertEquals(current, WorkoutRepository(fresh).readDraft())
            assertEquals(history, WorkoutRepository(fresh).loadWorkouts())
            assertEquals(cardio, fresh.cardioDao().entries())
            val snapshot = ReviewStore(fresh).read()
            assertEquals(RecoveryStatus.Ready, snapshot.recovery)
            assertEquals(mapOf("old" to RunReview(excluded = true)), snapshot.runs)
            assertTrue(snapshot.confirmations(history).isEmpty())
            fresh.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
        }
    }

    @Test fun interruptedCleanupOnBothSidesOfCommitPreservesTheRightSourcesAndRetries() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, squat)
            f.preference("set_reviews") { putString(key, "met") }
            val main = f.prefs.resolve("set_reviews.xml")
            val backup = main.copyTo(f.prefs.resolve("set_reviews.xml.bak"))
            main.writeText("<map>")
            // Version 8 now imports appearance. Keep the same interrupted file and a
            // committed Android backup, neither of which review cleanup may change.
            f.preference("appearance") { putString("theme", "dark") }
            val other = f.prefs.resolve("appearance.xml")
            val committed = other.readBytes()
            val appearanceBackup = other.copyTo(f.prefs.resolve("appearance.xml.bak"))
            other.writeText("untouched")
            f.open().openHelper.writableDatabase
            val db = f.open()
            val sql = db.openHelper.writableDatabase
            fun interrupt(phase: String) {
                sql.execSQL("""CREATE TRIGGER pause BEFORE UPDATE ON recovery_state WHEN NEW.phase='$phase'
                    BEGIN SELECT RAISE(ABORT,'simulated interruption'); END""")
            }
            interrupt("files")
            assertFalse(db.cleanupRecovery(f.source))
            assertTrue(main.exists() && backup.exists())
            assertEquals(1L, db.count("workout_sessions"))
            assertEquals(4L, db.count("legacy_unreadable WHERE source='recovery_review_inputs'"))
            sql.execSQL("DROP TRIGGER pause")
            interrupt("ready")
            assertFalse(db.cleanupRecovery(f.source))
            assertEquals(1L, db.count("recovery_state WHERE phase='files'"))
            assertEquals(0L, db.count("legacy_unreadable WHERE source='recovery_review_inputs'"))
            assertFalse(main.exists() || backup.exists())
            assertEquals(RecoveryStatus.Retry, ReviewStore(db).read().recovery)
            assertThrows(IllegalStateException::class.java) { runBlocking { WorkoutRepository(db).openEdit(1) } }
            sql.execSQL("DROP TRIGGER pause")
            val next = f.open()
            assertTrue(next.cleanupRecovery(f.source))
            assertEquals("untouched", other.readText())
            assertTrue(committed.contentEquals(appearanceBackup.readBytes()))
            next.settings.reload()
            assertEquals("dark", next.settings.values.value.themeKey)
            assertEquals(1L, WorkoutRepository(next).openEdit(1).sessionId)
        }
    }

    @Test fun changedReviewFileStopsCleanupAndLeavesHealthyHistoryAvailable() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, squat)
            f.preference("set_reviews") { putString(key, "met") }
            f.open().openHelper.writableDatabase
            val main = f.prefs.resolve("set_reviews.xml")
            val original = main.readBytes()
            main.writeText("newer")
            val db = f.open()
            assertFalse(db.cleanupRecovery(f.source))
            assertEquals("newer", main.readText())
            assertEquals(1L, db.count("workout_sessions"))
            val repo = WorkoutRepository(db)
            assertEquals(1L, repo.loadWorkouts().single().id)
            val draft = WorkoutDraft("still logging", listOf(DraftExercise(1)))
            repo.writeDraft(repo.readDraft().token, draft)
            main.writeBytes(original)
            assertTrue(db.cleanupRecovery(f.source))
            assertEquals(draft, repo.readDraft().draft)
        }
    }

    @Test fun dismissingOneWarningIsAtomicRetryableAndCannotChangeNewerChoices() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, squat)
            f.run("a")
            val raw = "<map>" + "x".repeat(550_000)
            for (name in listOf("set_reviews", "run_reviews", "bench_rollout")) {
                f.prefs.resolve("$name.xml").writeText(raw)
            }
            f.open().openHelper.writableDatabase
            val db = f.open()
            assertTrue(db.cleanupRecovery(f.source))
            val store = ReviewStore(db)
            val history = WorkoutRepository(db).loadWorkouts()
            store.updateSet(1, history.single().exercises.single().sets.single().setId!!, Confirmation(false))
            store.updateRun("a", RunReview(confirmed = true))
            val before = store.read()
            assertEquals(ReviewIssue.entries.toSet(), before.issues)
            val sql = db.openHelper.writableDatabase
            sql.execSQL("""CREATE TRIGGER interrupt BEFORE UPDATE ON legacy_unreadable WHEN OLD.part=1
                         BEGIN SELECT RAISE(ABORT,'stop'); END""")
            assertThrows(Exception::class.java) { runBlocking { store.dismiss(ReviewIssue.Sets) } }
            assertEquals(0L, db.count("legacy_unreadable WHERE resolved_at IS NOT NULL"))
            sql.execSQL("DROP TRIGGER interrupt")
            store.dismiss(ReviewIssue.Sets)
            assertTrue(store.read().setWarning)
            assertEquals(2L, db.count("legacy_unreadable WHERE resolved_at IS NOT NULL"))
            val reopened = f.open()
            val next = ReviewStore(reopened)
            assertEquals(setOf(ReviewIssue.Bench, ReviewIssue.Runs), next.read().issues)
            next.dismiss(ReviewIssue.Bench)
            assertFalse(next.read().setWarning)
            assertTrue(next.read().runWarning)
            next.dismiss(ReviewIssue.Runs)
            val after = next.read()
            assertTrue(after.issues.isEmpty())
            assertEquals(before.confirmations(history), after.confirmations(history))
            assertEquals(before.runs, after.runs)
            reopened.openHelper.readableDatabase.query(
                "SELECT payload FROM legacy_unreadable ORDER BY source,part",
            ).use { rows ->
                repeat(3) {
                    check(rows.moveToNext())
                    val first = rows.getBlob(0)
                    check(rows.moveToNext())
                    assertArrayEquals(raw.toByteArray(), first + rows.getBlob(0))
                }
                assertFalse(rows.moveToNext())
            }
        }
    }
}
