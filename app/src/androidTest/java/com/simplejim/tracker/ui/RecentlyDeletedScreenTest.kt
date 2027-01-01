package com.simplejim.tracker.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.PendingWorkoutSave
import com.simplejim.tracker.SimpleJimTab
import com.simplejim.tracker.SimpleJimViewModel
import com.simplejim.tracker.WorkoutAction
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.data.BackupRepository
import com.simplejim.tracker.data.DeletedActivity
import com.simplejim.tracker.data.DeletedWorkout
import com.simplejim.tracker.data.RecentlyDeleted
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.data.TestFolder
import com.simplejim.tracker.data.WorkoutDatabase
import com.simplejim.tracker.data.WorkoutRepository
import com.simplejim.tracker.data.WorkoutRevisionConflict
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.ui.theme.Appearance
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecentlyDeletedScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val ready = mutableStateOf(true)
    private val idle = mutableStateOf(true)
    private val historyFailed = mutableStateOf(false)
    private val day = LocalDate.of(2024, 2, 29)
    private var now = 1_750_000_000_000L
    private val lift = DeletedActivity("workout", 1, now, day, DeletedWorkout("Squat", 1, 4, false))
    private var rows = listOf(lift)
    private lateinit var model: RecentlyDeletedViewModel
    private val writes = mutableListOf<DeletedActivity>()

    @After fun closeModel() {
        if (::model.isInitialized) compose.runOnIdle { model.viewModelScope.cancel() }
    }

    private fun waitFor(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun open() {
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Recently deleted").performClick()
    }

    private fun show(
        large: Boolean = false,
        read: suspend () -> List<DeletedActivity> = { rows },
        restore: suspend (DeletedActivity) -> Unit = {},
        refresh: () -> Unit = {},
        retry: () -> Unit = { historyFailed.value = false; ready.value = true },
    ): StateRestorationTester {
        model = RecentlyDeletedViewModel(
            compose.activity.application, read, { writes += it; restore(it) }, { 0 }, { now },
        )
        val rotation = StateRestorationTester(compose)
        rotation.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, if (large) 1.5f else 1f)) {
                SimpleJimTheme(darkTheme = large) {
                    MoreButton({ error("Unexpected backup") }, deleted = model::show)
                    if (model.visible) {
                        RecentlyDeletedScreen(
                            model, ready.value, idle.value, historyFailed.value,
                            retryHistory = retry,
                            refreshHistory = refresh,
                        )
                    }
                }
            }
        }
        open()
        return rotation
    }

    private fun selectWorkout() {
        val action = hasContentDescription("Restore Strength workout", substring = true)
        compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToNode(action)
        compose.onNode(action).performScrollTo().assertIsEnabled().performClick()
    }

    @Test fun largeDarkListWaitsForRecoveryAndSavesAndDisallowsRestoringUnreadableRows() {
        ready.value = false
        idle.value = false
        rows = listOf(DeletedActivity("broken", 1, now, null), lift.copy(deletedAt = now - 29 * 86_400_000L))
        var reads = 0
        show(large = true, read = { reads++; rows })
        waitFor("Finish recovery")
        compose.runOnIdle { ready.value = true }
        waitFor("Wait for pending")
        assertEquals(0, reads)
        compose.runOnIdle { idle.value = true }
        waitFor("can’t be read")
        compose.onNodeWithText("can’t be read", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Restore This activity", substring = true).assertDoesNotExist()
        selectWorkout()
        compose.onNodeWithText("Restore this activity?").assertIsDisplayed()
        compose.runOnIdle { idle.value = false }
        compose.onNodeWithText("Restore activity").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { idle.value = true }
        compose.onNodeWithText("1 day left", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        assertTrue(writes.isEmpty())
    }

    @Test fun expiredConfirmationAndExpiredRowsAreRetiredOnResume() {
        val rotation = show()
        selectWorkout()
        compose.runOnIdle { now += 30 * 86_400_000L }
        rotation.emulateSavedInstanceStateRestore()
        waitFor("No recently deleted activities")
        compose.onNodeWithText("Restore activity").assertDoesNotExist()
        compose.onNodeWithText("The 30 days", substring = true).assertIsDisplayed()
        assertTrue(writes.isEmpty())
    }

    @Test fun readFailureAndWriteFailureAllowRetryAndAStaleRequestReloads() {
        var reads = 0
        show(
            read = { if (reads++ == 0) error("Unavailable") else rows },
            restore = {
                if (writes.size == 1) error("No space")
                rows = emptyList()
                throw WorkoutRevisionConflict()
            },
        )
        compose.onNodeWithText("Retry").performClick()
        selectWorkout()
        compose.onNodeWithText("Restore activity").performClick()
        waitFor("Couldn’t restore")
        selectWorkout()
        compose.onNodeWithText("Restore activity").performClick()
        waitFor("changed or expired")
        compose.onNodeWithText("No recently deleted activities").assertIsDisplayed()
        assertEquals(listOf(lift, lift), writes)
        assertEquals(3, reads)
    }

    @Test fun rotatingWhileRestoringAndRetryingHistoryNeverRepeatsTheWrite() {
        val saved = CompletableDeferred<Unit>()
        val rotation = show(
            restore = { saved.await(); rows = emptyList() },
            refresh = { historyFailed.value = true; ready.value = false },
        )
        selectWorkout()
        rotation.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Restore activity").performClick()
        waitFor("Restoring activity")
        compose.onNodeWithText("Close").assertIsNotEnabled()
        rotation.emulateSavedInstanceStateRestore()
        compose.runOnIdle { saved.complete(Unit) }
        waitFor("Couldn’t refresh")
        compose.onNodeWithText("Reload history").performClick()
        waitFor("No recently deleted activities")
        compose.onNodeWithText("Activity restored.").assertIsDisplayed()
        assertEquals(listOf(lift), writes)
    }

    @Test fun closeAfterRepeatedHistoryFailuresAllowsReadOnlyRecovery() {
        dismissAfterFailedRefresh {
            compose.onNodeWithText("Close").assertIsEnabled().performClick()
        }
    }

    @Test fun backAfterRepeatedHistoryFailuresAllowsReadOnlyRecovery() {
        dismissAfterFailedRefresh {
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        }
    }

    private fun dismissAfterFailedRefresh(dismiss: () -> Unit) {
        var retries = 0
        var reads = 0
        show(
            read = { reads++; rows },
            restore = { rows = emptyList() },
            refresh = { historyFailed.value = true; ready.value = false },
            retry = {
                retries++
                if (retries == 2) {
                    historyFailed.value = false
                    ready.value = true
                }
            },
        )
        selectWorkout()
        compose.onNodeWithText("Restore activity").performClick()
        waitFor("Couldn’t refresh")
        compose.onNodeWithText("Reload history").performClick()
        compose.onNodeWithText("Reload history").assertIsDisplayed()
        dismiss()
        compose.waitUntil(10_000) { !model.visible }
        compose.onNodeWithText("Close").assertDoesNotExist()
        open()
        compose.onNodeWithText("Restore activity").assertDoesNotExist()
        assertEquals(1, reads)
        compose.onNodeWithText("Reload history").performClick()
        waitFor("No recently deleted activities")
        assertEquals(2, reads)
        assertEquals(2, retries)
        assertEquals(listOf(lift), writes)
    }

    /** Real repositories and history models, all isolated from the device's own data. */
    @Test fun restoringBothKindsReloadsReviewsAndHistoryAndKeepsDrafts() = TestFolder().use { folder ->
        val app = compose.activity.application
        val db = Room.inMemoryDatabaseBuilder(app, WorkoutDatabase::class.java)
            .addCallback(WorkoutDatabase.INITIALIZE).build()
        val repository = WorkoutRepository(db)
        val store = ReviewStore(db)
        val saved = WorkoutDraft("Saved", listOf(DraftExercise(1, "Squat", listOf(DraftSet("95", "5")))))
        val draft = WorkoutDraft("Draft", listOf(DraftExercise(1, "Row", listOf(DraftSet("102.", "")))))
        val run = CardioEntry("run", 1_700_000_000_000, "OUTDOOR_RUN", 1_500, 5_000, "KILOMETER")
        val review = RunReview(allOut = true, confirmed = true)
        val session = runBlocking {
            val original = checkNotNull(PendingWorkoutSave().prepare(saved) { error(it) })
            val committed = repository.commitWorkout(original, repository.readDraft().token, saved)
            val set = committed.workout.exercises.single().sets.single()
            store.updateSet(committed.workout.id, checkNotNull(set.setId), Confirmation(true, true))
            repository.writeDraft(committed.token, draft)
            val dao = db.cardioDao()
            dao.insert(run)
            store.updateRun(run.id, review)
            dao.delete(dao.openEdit(run.id))
            committed.workout
        }
        val workouts = SimpleJimViewModel(app, repository)
        val cardio = CardioViewModel(app) { db.cardioDao() }
        val reviews = ReviewViewModel(store) {
            workouts.reloadRecoveredHistory()
            cardio.reloadRecoveredHistory()
        }
        val backups = BackupViewModel(app, BackupRepository(folder.device(), db, folder))
        model = RecentlyDeletedViewModel(app, RecentlyDeleted(db))
        try {
            compose.runOnIdle {
                workouts.selectTab(SimpleJimTab.History)
                cardio.edit { it.copy(duration = "12:", distance = "2.") }
            }
            compose.setContent {
                SimpleJimTheme(darkTheme = false) {
                    SimpleJimApp(workouts, cardio, reviews, Appearance.System, {}, {}, backups = backups, deleted = model)
                }
            }
            compose.waitUntil(10_000) {
                workouts.uiState.draftReady && reviews.recoveryReady && cardio.state.historyReady
            }
            compose.runOnIdle { workouts.requestChange(session.id, WorkoutAction.Delete) }
            waitFor("More → Recently deleted")
            compose.onNodeWithText("Delete").performClick()
            waitFor("Workout deleted.")
            open()
            waitFor("1 exercise")
            selectWorkout()
            compose.onNodeWithText("Restore activity").performClick()
            waitFor("Activity restored.")
            assertEquals(session, workouts.uiState.history.single())
            assertEquals(Confirmation(true, true), reviews.snapshot?.confirmations(workouts.uiState.history)?.values?.single())
            assertNull(workouts.change)
            compose.onNodeWithContentDescription("Restore Outdoor run", substring = true).performScrollTo().performClick()
            compose.onNodeWithText("Restore activity").performClick()
            waitFor("No recently deleted activities")
            compose.onNodeWithText("Close").performClick()
            waitFor("95.0 lb × 5")
            assertEquals(run.id, cardio.state.entries.single().id)
            assertEquals(review, reviews.snapshot?.runs?.get(run.id))
            assertEquals("12:", cardio.state.draft.duration)
            assertEquals("2.", cardio.state.draft.distance)
            assertEquals(draft, workouts.uiState.currentDraft())
            assertEquals(draft, runBlocking { repository.readDraft().draft })
        } finally {
            compose.runOnIdle {
                listOf(workouts, cardio, reviews, backups, model).forEach { it.viewModelScope.cancel() }
            }
            db.close()
        }
    }
}
