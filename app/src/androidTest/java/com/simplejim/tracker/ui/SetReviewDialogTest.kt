package com.simplejim.tracker.ui

import android.content.Context
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.data.WorkoutExercise
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.data.WorkoutSet
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetReviewDialogTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = "set-review-test-${UUID.randomUUID()}"
    private val preferences = context.getSharedPreferences(store, Context.MODE_PRIVATE)
    private val press = WorkoutExercise("Bench Press", listOf(WorkoutSet(135.0, 5)))
    private val workout = WorkoutSession(12, 1_700_000_000_000L, "", listOf(press))
    private val key = SetKey(12, 0, 0)

    @After
    fun removeTestPreferences() {
        context.deleteSharedPreferences(store)
    }

    @Test
    fun explicitTechniqueAndEffortSurviveReopeningAndResetRemovesBoth() {
        val history = listOf(workout)
        val reviews = SetReviews(history, preferences)
        compose.setContent {
            SimpleJimTheme { SetReviewDialog(history, reviews) {} }
        }
        compose.onNodeWithText("Bench Press").assertExists()
        compose.onNodeWithText("135 lb × 5", substring = true).assertExists()
        compose.onNodeWithText("pause the bar", substring = true).assertExists()
        compose.onNodeWithText("Reset").assertIsNotEnabled()
        compose.onNodeWithText("Tested to failure").assertDoesNotExist()
        compose.onNodeWithText("Yes").performClick()
        compose.onNodeWithText("Tested to failure").assertIsOff().performClick()
        compose.onNodeWithText("Tested to failure").assertIsOn()
        compose.runOnIdle {
            assertEquals(Confirmation(true, true), SetReviews(history, preferences).confirmations[key])
        }
        compose.onNodeWithText("No").performClick().assertIsSelected()
        compose.onNodeWithText("Tested to failure").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(Confirmation(false), SetReviews(history, preferences).confirmations[key])
        }
        compose.onNodeWithText("Reset").performClick()
        compose.runOnIdle {
            assertTrue(reviews.confirmations.isEmpty())
            assertTrue(SetReviews(history, preferences).confirmations.isEmpty())
        }
    }

    @Test
    fun duplicateSetsHaveIndependentReviewsAndChangedSourcesCannotInheritThem() {
        val duplicate = press.copy(sets = press.sets + press.sets)
        val saved = workout.copy(exercises = listOf(duplicate))
        val reviews = SetReviews(listOf(saved), preferences)
        reviews.update(key, Confirmation(true, true))
        val copy = key.copy(setIndex = 1)
        reviews.update(copy, Confirmation(false))
        val changed = duplicate.copy(sets = listOf(WorkoutSet(140.0, 5), duplicate.sets[1]))
        val edited = saved.copy(exercises = listOf(changed))
        assertEquals(mapOf(copy to Confirmation(false)), SetReviews(listOf(edited), preferences).confirmations)
        assertTrue(SetReviews(listOf(saved.copy(hasUnreadableDetails = true)), preferences).confirmations.isEmpty())
        assertEquals(reviews.confirmations, SetReviews(listOf(saved), preferences).confirmations)
    }

    @Test
    fun eligibilityUsesOriginalPositionsAndRejectsUnknownInvalidFutureAndUnreadableSets() {
        val mixed = workout.copy(exercises = listOf(
            WorkoutExercise("Leg Press", press.sets),
            WorkoutExercise("Pull Ups", listOf(WorkoutSet(-5.0, 1), WorkoutSet(0.0, 6))),
            WorkoutExercise("Back Squat", listOf(WorkoutSet(100.0, 11), WorkoutSet(0.0, 5))),
            press,
        ))
        val sets = reviewableSets(
            listOf(
                mixed.copy(id = 13, performedAt = mixed.performedAt + 1),
                mixed.copy(id = 14, hasUnreadableDetails = true),
                mixed,
            ),
            now = mixed.performedAt,
        )
        assertEquals(listOf(SetKey(12, 1, 1), SetKey(12, 3, 0)), sets.map { it.key })
    }
}
