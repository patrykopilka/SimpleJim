package com.simplejim.tracker.data

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.SimpleJimViewModel
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.ui.ReviewViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecoveryHistoryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val squat = """[{"name":"Squat","sets":[{"weight":100,"reps":5}]}]"""
    private val draft = WorkoutDraft("In progress", listOf(DraftExercise(1, "Row", listOf(DraftSet("102.", "")))))

    private suspend fun await(ready: () -> Boolean) = withTimeout(10_000) {
        while (!ready()) delay(20)
    }

    @Test fun oneInactiveSetMustNotBlockHealthyWorkoutOrLogging() = checkAfterMismatch(
        """UPDATE set_entry SET done=0 WHERE workout_exercise_id IN (
            SELECT e.id FROM workout_exercise e JOIN workout w ON w.id=e.workout_id WHERE w.session_key=1
        )""",
    )

    @Test fun oneInvalidDateMustNotBlockHealthyWorkoutOrLogging() = checkAfterMismatch(
        "UPDATE workout SET local_date='not-an-iso-date' WHERE session_key=1",
    )

    @Test fun wrongHeaderTypesCannotHideOtherWorkouts() {
        for (column in listOf("notes", "zone", "local_date", "session_key", "performed_at", "saved_at", "details_incomplete")) {
            checkAfterMismatch("UPDATE workout SET $column=x'ff' WHERE session_key=1")
        }
    }

    @Test fun oversizedNoteAndUnreadableExerciseCannotHideOtherWorkouts() {
        checkAfterMismatch("UPDATE workout SET notes=CAST(zeroblob(4194305) AS TEXT) WHERE session_key=1")
        checkAfterMismatch(
            "UPDATE workout_exercise SET recorded_name=x'ff' WHERE workout_id=(SELECT id FROM workout WHERE session_key=1)",
        )
    }

    @Test fun wrongSetTypesCannotHideOtherWorkouts() {
        for (column in listOf("load_unit", "reps", "load_thousandths", "load_exact_text")) {
            checkAfterMismatch(
                """UPDATE set_entry SET $column=x'ff' WHERE workout_exercise_id IN (
                    SELECT e.id FROM workout_exercise e JOIN workout w ON w.id=e.workout_id WHERE w.session_key=1
                )""",
            )
        }
    }

    private fun checkAfterMismatch(damage: String) = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, squat)
            f.session(2, squat)
            f.open().openHelper.writableDatabase
            val db = f.open()
            val sql = db.openHelper.writableDatabase
            val repo = WorkoutRepository(db)
            repo.writeDraft(repo.readDraft().token, draft)
            sql.execSQL("UPDATE set_entry SET technique_ok=1, to_failure=1 WHERE done=1")
            sql.execSQL(damage)
            assertEquals("ok", sql.compileStatement("PRAGMA integrity_check").use { it.simpleQueryForString() })
            sql.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            assertFalse(db.cleanupRecovery(f.source))
            val reviews = ReviewStore(db).read()
            assertEquals(RecoveryStatus.Retry, reviews.recovery)
            assertThrows(IllegalStateException::class.java) { runBlocking { repo.openEdit(2) } }
            assertFalse(repo.readDraft().blocked)

            val model = SimpleJimViewModel(app, repo)
            await { !model.uiState.draftBusy }
            val state = model.uiState
            assertTrue(damage, state.historyReady)
            assertEquals(2L, state.history.single().id)
            assertEquals(2L, reviews.confirmations(state.history).keys.single().sessionId)
            assertEquals(2L, repo.loadStrengthHistory().values.single().sessions.single().sessionId)
            assertTrue(state.draftReady)
            assertNull(state.draftStorageError)
            assertEquals(draft, state.currentDraft())

            instrumentation.runOnMainSync {
                val set = draft.exercises.single().sets.single()
                model.draftInputs.updateSetWeight(1, set.id, "102.5")
                model.draftInputs.updateSetReps(1, set.id, "3")
                model.saveWorkout()
            }
            await { !model.uiState.draftBusy }
            assertNotNull(damage, model.uiState.lastSavedId)
            assertEquals(listOf(model.uiState.lastSavedId, 2L), repo.loadWorkouts().map { it.id })
            assertFalse(db.cleanupRecovery(f.source))
            assertEquals(2L, sql.compileStatement("SELECT count(*) FROM workout_sessions").use { it.simpleQueryForLong() })
        }
    }

    @Test fun retryAfterRepairRefreshesWorkoutBeforeUnlockingAndKeepsLiveDraft() = runBlocking<Unit> {
        for (interruptReload in listOf(false, true)) ReviewFixture().use { f ->
            f.session(1, squat)
            f.open().openHelper.writableDatabase
            val db = f.open()
            val sql = db.openHelper.writableDatabase
            sql.execSQL("UPDATE set_entry SET reps=8")
            val repo = WorkoutRepository(db)
            val model = SimpleJimViewModel(app, repo)
            var interrupt = interruptReload
            val reviews = ReviewViewModel(ReviewStore(db, f.source)) {
                if (interrupt) {
                    interrupt = false
                    error("Interrupted history read")
                }
                model.reloadRecoveredHistory()
            }
            await { !model.uiState.draftBusy && reviews.canWrite }
            assertFalse(reviews.recoveryReady)
            assertEquals(8, model.uiState.history.single().exercises.single().sets.single().reps)

            sql.execSQL("UPDATE set_entry SET reps=5")
            instrumentation.runOnMainSync {
                val exercise = model.uiState.draftExercises.single()
                model.draftInputs.updateSetWeight(exercise.id, exercise.sets.single().id, "102.")
                reviews.retryRecovery()
            }
            if (interruptReload) {
                await { reviews.failed || reviews.recoveryReady }
                assertTrue(reviews.failed)
                assertFalse(reviews.recoveryReady)
                instrumentation.runOnMainSync { reviews.refresh() }
            }
            await { reviews.recoveryReady }
            assertEquals(5, repo.loadWorkouts().single().exercises.single().sets.single().reps)
            assertEquals(5, model.uiState.history.single().exercises.single().sets.single().reps)
            await { model.uiState.pendingDraftWrites == 0 }
            val live = model.uiState.currentDraft()
            assertEquals("102.", live.exercises.single().sets.single().weight)
            assertEquals("", live.exercises.single().sets.single().reps)
            assertEquals(live, repo.readDraft().draft)

            // After verification the same converted row must fail a bad read visibly.
            // The draft still opens, and retrying history alone must not rewrite it.
            val stored = repo.readDraft()
            val day = model.uiState.history.single().localDate
            sql.execSQL("UPDATE workout SET local_date=NULL WHERE session_key=1")
            val reopened = SimpleJimViewModel(app, repo)
            await { !reopened.uiState.draftBusy }
            assertTrue(reopened.uiState.historyLoadFailed)
            assertFalse(reopened.uiState.historyReady)
            assertTrue(reopened.uiState.draftReady)
            assertEquals(live, reopened.uiState.currentDraft())
            sql.execSQL("UPDATE workout SET local_date=? WHERE session_key=1", arrayOf(day.toString()))
            instrumentation.runOnMainSync { reopened.retryInitialHistory() }
            await { reopened.uiState.historyReady }
            assertEquals(model.uiState.history, reopened.uiState.history)
            assertEquals(stored, repo.readDraft())
        }
    }
}
