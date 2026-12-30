package com.simplejim.tracker.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.PendingWorkoutSave
import com.simplejim.tracker.SimpleJimTab
import com.simplejim.tracker.SimpleJimViewModel
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.data.WorkoutDatabase
import com.simplejim.tracker.data.WorkoutRepository
import com.simplejim.tracker.data.openEdit
import com.simplejim.tracker.data.saveEdit
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.ui.theme.Appearance
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** All app screens share one isolated database. The device's actual workout file is never opened. */
@RunWith(AndroidJUnit4::class)
class SavedWorkoutScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val name = "edit-screen-${UUID.randomUUID()}"
    private val database by lazy {
        Room.databaseBuilder(compose.activity.application, WorkoutDatabase::class.java, name)
            .addCallback(WorkoutDatabase.INITIALIZE).build()
    }
    private val repository by lazy { WorkoutRepository(database) }
    private val store by lazy { ReviewStore(database) }
    private val day = LocalDate.now().minusDays(3)
    private val active = WorkoutDraft("In progress", listOf(DraftExercise(1, "My draft", listOf(DraftSet("102.", "")))))
    private val list = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    private val firstReps = "Exercise 1, set 1, reps"

    @After fun removeFixture() {
        database.close()
        compose.activity.application.deleteDatabase(name)
    }

    private fun show(large: Boolean = false) {
        val completed = WorkoutDraft(
            "Training", listOf(DraftExercise(1, "Squat", listOf(DraftSet("95", "5"), DraftSet("120", "2")))), day,
        )
        runBlocking {
            val session = requireNotNull(PendingWorkoutSave().prepare(completed) { error(it) })
            val result = repository.commitWorkout(session, repository.readDraft().token, completed)
            val reviewed = requireNotNull(result.workout.exercises.single().sets.last().setId)
            store.updateSet(result.workout.id, reviewed, Confirmation(true, true))
            repository.writeDraft(result.token, active)
        }
        val app = compose.activity.application
        val model = SimpleJimViewModel(app, repository)
        val reviews = ReviewViewModel(store, model::reloadRecoveredHistory)
        val cardio = CardioViewModel(app) { database.cardioDao() }
        compose.runOnIdle { model.selectTab(SimpleJimTab.History) }
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (large) 1.4f else 1f)) {
                SimpleJimTheme(darkTheme = large) {
                    SimpleJimApp(model, cardio, reviews, Appearance.System, {}, {})
                }
            }
        }
        compose.waitUntil(10_000) { model.uiState.draftReady && reviews.recoveryReady && cardio.state.historyReady }
    }

    private fun waitFor(text: String) {
        compose.waitUntil(8_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun choose(action: String) {
        val options = "Workout options for"
        compose.waitUntil(8_000) {
            compose.onAllNodesWithContentDescription(options, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(options, substring = true).performScrollTo().performClick()
        compose.onNodeWithText(action).performClick()
        waitFor(if (action == "Edit workout") "Save changes" else "Delete this workout?")
    }

    private fun changeReps(value: String, lastSet: Int = 1) {
        compose.onNode(list).performScrollToNode(hasContentDescription(firstReps))
        val field = compose.onNodeWithContentDescription(firstReps)
        field.performTextReplacement(value)
        // Only the last reps field has Done. Next keeps a physical phone's keyboard open.
        val lastReps = "Exercise 1, set $lastSet, reps"
        compose.onNode(list).performScrollToNode(hasContentDescription(lastReps))
        compose.onNodeWithContentDescription(lastReps).performClick().performImeAction()
        waitFor("Save changes")
        compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
    }

    @Test fun cancelAndBackLeaveBothTheOriginalAndHalfTypedDraftUntouched() {
        show()
        val before = runBlocking { repository.loadWorkouts() to repository.readDraft() }
        choose("Edit workout")
        compose.onNodeWithText("Save changes").assertIsNotEnabled()
        compose.onNodeWithText("Repeat last").assertDoesNotExist()
        compose.onNodeWithContentDescription("Exercise 1, remove set 1").performScrollTo().performClick()
        compose.onNodeWithContentDescription(firstReps).assert(hasText("2"))
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Discard changes").performClick()
        compose.onNodeWithText("95.0 lb × 5  ·  120.0 lb × 2").assertIsDisplayed()
        assertEquals(before, runBlocking { repository.loadWorkouts() to repository.readDraft() })
    }

    @Test fun invalidEditStaysOpenThenSaveRefreshesHistoryAndUndoRestoresReviews() {
        show()
        val before = runBlocking { repository.loadWorkouts() to repository.readDraft() }
        choose("Edit workout")
        compose.onNodeWithContentDescription("Exercise 1, remove set 1").performScrollTo().performClick()
        changeReps("")
        compose.onNodeWithText("Can't save yet").assertIsDisplayed()
        assertEquals(before, runBlocking { repository.loadWorkouts() to repository.readDraft() })
        changeReps("9")
        waitFor("Workout updated.")
        compose.onNodeWithText("120.0 lb × 9").assertIsDisplayed()
        val after = runBlocking { repository.loadWorkouts() }
        assertEquals(before.first.single().id, after.single().id)
        assertTrue(runBlocking { store.read().confirmations(after).isEmpty() })
        compose.onNodeWithContentDescription("View Squat chart").performClick()
        waitFor("Personal record")
        compose.onNodeWithText("Reps").performClick()
        compose.onNodeWithText("9 reps").assertIsDisplayed()
        compose.onNodeWithText("Back to workout history").performClick()
        compose.onNodeWithText("Undo").assertIsDisplayed().performClick()
        waitFor("95.0 lb × 5  ·  120.0 lb × 2")
        assertEquals(before, runBlocking { repository.loadWorkouts() to repository.readDraft() })
        assertEquals(Confirmation(true, true), runBlocking { store.read().confirmations(before.first).values.single() })
        compose.onNodeWithText("Track").performClick()
        compose.onNodeWithContentDescription("Exercise 1, set 1, weight in pounds").assert(hasText("102."))
    }

    @Test fun confirmDeleteDescribesTheLatestSavedWorkoutWhenTheListIsOld() {
        show()
        runBlocking {
            val edit = repository.openEdit(repository.loadWorkouts().single().id)
            val changed = edit.draft.exercises.single().withNameInput("Deadlift")
            repository.saveEdit(edit, edit.draft.copy(exercises = listOf(changed)))
        }
        choose("Delete workout")
        compose.onNodeWithText(" · Deadlift", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals("Deadlift", runBlocking { repository.loadWorkouts().single().exercises.single().name })
    }

    @Test fun failedRefreshAfterSaveOnlyReloadsAndNeverReplaysTheEdit() {
        show()
        val sql = database.openHelper.writableDatabase
        val before = runBlocking { repository.loadWorkouts() }
        choose("Edit workout")
        // Make the post-commit read fail once, after the transaction has really succeeded.
        sql.execSQL(
            """CREATE TRIGGER break_day AFTER UPDATE OF revision ON workout WHEN NEW.status='done'
               BEGIN UPDATE workout SET local_date='unreadable' WHERE id=NEW.id; END""",
        )
        changeReps("9", lastSet = 2)
        waitFor("Reload history")
        compose.onNodeWithText("Reload history").performClick()
        waitFor("Reload history")
        sql.execSQL("DROP TRIGGER break_day")
        sql.execSQL("UPDATE workout SET local_date=? WHERE status='done'", arrayOf(day.toString()))
        compose.onNodeWithText("Reload history").performClick()
        waitFor("95.0 lb × 9  ·  120.0 lb × 2")
        assertEquals(1L, sql.compileStatement("SELECT COUNT(*) FROM change_log").use { it.simpleQueryForLong() })
        compose.onNodeWithText("Undo").performClick()
        waitFor("95.0 lb × 5  ·  120.0 lb × 2")
        assertEquals(before, runBlocking { repository.loadWorkouts() })
    }

    @Test fun newerReviewPreventsSavingAnOlderEditEvenAfterDismissingTheWarning() {
        show()
        val before = runBlocking { repository.loadWorkouts() to repository.readDraft() }
        choose("Edit workout")
        compose.onNodeWithContentDescription("Exercise 1, remove set 1").performScrollTo().performClick()
        val session = before.first.single()
        val id = requireNotNull(session.exercises.single().sets.last().setId)
        runBlocking { store.updateSet(session.id, id, Confirmation(false)) }
        compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
        waitFor("Dismiss")
        compose.onNodeWithText("Dismiss").performClick()
        compose.onNodeWithText("Save changes").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Discard changes").performClick()
        assertEquals(before, runBlocking { repository.loadWorkouts() to repository.readDraft() })
        assertEquals(Confirmation(false), runBlocking { store.read().confirmations(before.first).values.single() })
    }

    @Test fun calendarMovesAnEditedWorkoutAndKeepsUndoAccessibleAfterDeletingTheLastCard() {
        show(large = true)
        val before = runBlocking { repository.loadWorkouts() to repository.readDraft() }
        val full = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
        val originalDay = day.format(full)
        compose.onNodeWithText("Calendar").performClick()
        compose.waitUntil(8_000) {
            compose.onAllNodesWithContentDescription(originalDay, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(originalDay, substring = true).performScrollTo().performClick()
        choose("Edit workout")
        compose.onNodeWithText("Today").performScrollTo().performClick()
        compose.onNodeWithText("Save changes").performClick()
        waitFor(LocalDate.now().format(full))
        compose.onNodeWithText("Undo").assertIsDisplayed().performClick()
        waitFor(originalDay)
        choose("Delete workout")
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(before.first, runBlocking { repository.loadWorkouts() })
        choose("Delete workout")
        compose.onNodeWithText("Delete").performClick()
        waitFor("No workouts logged on this day.")
        assertTrue(runBlocking { repository.loadWorkouts().isEmpty() })
        compose.onNodeWithText("Undo").assertIsDisplayed().performClick()
        waitFor("Training")
        assertEquals(before, runBlocking { repository.loadWorkouts() to repository.readDraft() })
    }
}
