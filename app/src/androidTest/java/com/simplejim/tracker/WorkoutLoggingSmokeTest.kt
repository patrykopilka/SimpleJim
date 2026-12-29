package com.simplejim.tracker

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.data.WorkoutRepository
import com.simplejim.tracker.model.WorkoutSet
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Run only on a dedicated test emulator or device; this adds one synthetic workout. */
@RunWith(AndroidJUnit4::class)
class WorkoutLoggingSmokeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun homeRemainsAvailableAfterStartupWithOrWithoutLocalTables() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(timeoutMillis = 10_000) {
                listOf("Set up profile", "Edit profile").any { label ->
                    compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
                }
            }
            compose.onNodeWithText("Strength profile").assertIsDisplayed()
            compose.onNodeWithText("Athlete rating").assertDoesNotExist()
            compose.onNodeWithText("Running times").assertDoesNotExist()
            compose.onNodeWithText("Athlete").performClick().assertIsSelected()
            compose.waitUntil(timeoutMillis = 10_000) {
                compose.onAllNodesWithText("Log a run").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Strength profile").assertDoesNotExist()
            compose.onNodeWithText("Log a run").performScrollTo().performClick()
            compose.onNodeWithText("Cardio").assertIsSelected()
            compose.onNodeWithText("Track").performClick()
            compose.onNodeWithText("Home").performClick()
            compose.onNodeWithText("Strength profile").assertIsDisplayed()
        }
    }

    @Test
    fun copyEditAndSaveExactlyOneWorkoutThenRelaunchActivity() {
        val name = "Smoke Squat " + UUID.randomUUID().toString().take(8)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = WorkoutRepository(context)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.onNodeWithText("Track").performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Quick add", substring = false).fetchSemanticsNodes().isNotEmpty()
            }
            val exerciseName = editable("Exercise 1 name")
            compose.onNode(verticalList).performScrollToNode(exerciseName)
            compose.onNode(exerciseName).performTextReplacement(name)
            compose.onNode(editable("Exercise 1, set 1, weight in pounds")).performTextReplacement("95")
            compose.onNode(editable("Exercise 1, set 1, reps")).performTextReplacement("8")

            openAction("Copy last set")
            compose.onNode(editable("Exercise 1, set 2, weight in pounds")).assert(hasText("95"))
            val secondReps = compose.onNode(editable("Exercise 1, set 2, reps")).assert(hasText("8"))
            compose.onAllNodes(hasSetTextAction() and hasText("95")).assertCountEquals(2)
            compose.onAllNodes(hasSetTextAction() and hasText("8")).assertCountEquals(2)
            secondReps.performTextReplacement("6")

            // The fixed save dock is deliberately hidden while the keyboard is showing.
            scenario.onActivity { activity ->
                ViewCompat.getWindowInsetsController(activity.window.decorView)
                    ?.hide(WindowInsetsCompat.Type.ime())
            }
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("Save Workout", substring = false).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Save Workout", substring = false).performClick()

            // Wait for the durable session and cleared draft before closing the Activity.
            compose.waitUntil(timeoutMillis = 5_000) {
                runBlocking { repository.loadWorkouts().any { workout -> workout.exercises.any { it.name == name } } }
            }
            val saved = runBlocking {
                repository.loadWorkouts().filter { workout -> workout.exercises.any { it.name == name } }
            }
            assertEquals(1, saved.size)
            assertNull(runBlocking { repository.readDraft().draft })
            val sets = saved.single().exercises.single().sets
            assertEquals(listOf(WorkoutSet(95.0, 8), WorkoutSet(95.0, 6)), sets.map { it.copy(setId = null) })
            assertEquals(2, sets.mapNotNull { it.setId }.distinct().size)
            assertHistoryCard(name)
            compose.onNode(hasContentDescription("View $name chart")).performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("Personal record").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Back to workout history").assertIsDisplayed()
            compose.onNodeWithText("95 lb").assertIsDisplayed()
            compose.onNodeWithText("Reps").performClick()
            compose.onNodeWithText("8 reps").assertIsDisplayed()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            assertHistoryCard(name)

            compose.onNodeWithText("Calendar").performClick()
            val day = java.time.LocalDate.now().format(
                java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL),
            )
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription(day, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasContentDescription(day, substring = true)).performScrollTo().performClick()
            compose.onNode(hasContentDescription("View $name chart")).performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("Personal record").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Back to workout history").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("Close").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasContentDescription("View $name chart")).assertIsDisplayed()
            compose.onNodeWithText("Close").performClick()
            compose.onNode(hasContentDescription("Back to workout history")).performClick()
            compose.onNodeWithText("Strength history").performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Choose an exercise", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(verticalList).performScrollToNode(hasText(name))
            compose.onNodeWithText(name).performClick()
            // The only point is also the personal record. It must bypass the exercise picker.
            compose.onNode(hasContentDescription("Weight line chart", substring = true)).performTouchInput { click(center) }
            compose.waitUntil(5000) { compose.onAllNodesWithText("Selected workout").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(day).assertIsDisplayed()
            compose.onNodeWithText(name).assertIsDisplayed()
            compose.onNodeWithText("Close").performClick()
            compose.onNodeWithText("Workout calendar").assertIsDisplayed()
            compose.onNode(hasContentDescription(day, substring = true)).performScrollTo().performClick()
            compose.onNodeWithText("Selected workout").assertDoesNotExist()
        }

        // New Activity/ViewModel; this is not an OS process restart.
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("History", substring = false).performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
            }
            assertHistoryCard(name)
        }
    }

    private fun openAction(label: String) {
        compose.onNode(verticalList).performScrollToNode(hasText(label, substring = false))
        compose.onNodeWithText(label, substring = false).performClick()
    }

    private fun assertHistoryCard(name: String) {
        compose.onNode(verticalList).performScrollToNode(hasText(name, substring = false))
        compose.onAllNodesWithText(name, substring = false).assertCountEquals(1)
        compose.onAllNodesWithText("95.0 lb × 8  ·  95.0 lb × 6", substring = false)[0].assertIsDisplayed()
    }

    private fun editable(description: String) = hasSetTextAction() and hasContentDescription(description)

    private companion object {
        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    }
}
