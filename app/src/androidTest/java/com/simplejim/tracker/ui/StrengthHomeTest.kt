package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.data.WorkoutExercise
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.data.WorkoutSet
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.ExerciseTemplate
import com.simplejim.tracker.standards.LoadConvention
import com.simplejim.tracker.standards.Muscle
import com.simplejim.tracker.standards.StandardRow
import com.simplejim.tracker.standards.StrengthProfile
import com.simplejim.tracker.standards.strengthProfile
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StrengthHomeTest {
    @get:Rule val compose = createComposeRule()

    private val press = ExerciseTemplate("Sample press", hasStandards = true, load = LoadConvention.BAR, muscle = Muscle.CHEST)
    private val row = press.copy(name = "Sample row", muscle = Muscle.BACK)
    private val other = press.copy(name = "Sample lift", muscle = Muscle.OTHER)
    private val templates = listOf(press, row, other)
    private val catalog = ExerciseCatalog(templates, templates.associate { it.name to listOf(
        StandardRow("M", "lb", "overall", null, listOf(20.0, 40.0, 60.0, 80.0, 100.0)),
        StandardRow("F", "lb", "overall", null, listOf(10.0, 20.0, 30.0, 40.0, 50.0)),
    ) })
    private val history = mutableStateOf(emptyList<WorkoutSession>())
    private val reference = mutableStateOf("M")
    private var added = ""
    private var openedTrack = false

    private fun workout(template: ExerciseTemplate, weight: Double, reps: Int) = listOf(
        WorkoutSession(1L, 1000L, "", listOf(WorkoutExercise(template.name, listOf(WorkoutSet(weight, reps))))),
    )

    private fun show(compact: Boolean = false, draft: Boolean = false, error: Boolean = false) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (compact) Density(density.density, 1.5f) else density) {
                SimpleJimTheme(darkTheme = compact) {
                    StrengthHome(
                        modifier = if (compact) Modifier.width(320.dp) else Modifier,
                        profile = strengthProfile(history.value, catalog, reference.value),
                        catalog = catalog,
                        referenceSex = reference.value,
                        onReferenceChange = { reference.value = it },
                        onTrack = { openedTrack = true },
                        onAdd = { added = it },
                        canAdd = !error,
                        loadFailed = false,
                        draftError = error,
                        hasDraft = draft,
                    )
                }
            }
        }
    }

    private fun scrollTo(label: String) {
        val list = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        compose.onNode(list).performScrollToNode(hasText(label))
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    @Test
    fun savedSetUpdatesHomeAndOpensTheSelectedComparisonWithoutTyping() {
        show()
        compose.onNodeWithText("Your first strength level").assertIsDisplayed()
        compose.runOnIdle { history.value = workout(press, 60.0, 6) }
        scrollTo("1 of 10 rated")
        scrollTo("Intermediate")
        compose.onNodeWithText("Sample press   72 lb est. 1RM").assertIsDisplayed()
        scrollTo("Female")
        compose.onNodeWithText("Female").performClick().assertIsSelected()
        scrollTo("Elite")
        compose.onNodeWithText("Chest").performClick()
        scrollTo("Sample press")
        compose.onNodeWithText("Sample press").performClick()
        compose.onNodeWithText("Estimated 1RM · Sample press · 60 lb × 6").performScrollTo().assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("72")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Meets the Elite threshold").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun missingGroupsFilterQuickAddAndNeverCountAsBelowBeginner() {
        history.value = workout(press, 11.25, 1)
        show(compact = true)
        scrollTo("Below Beginner")
        compose.onNodeWithText("Sample press   11.25 lb single").assertIsDisplayed()
        scrollTo("Back")
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("1 of 1 exercises").assertIsDisplayed()
        compose.onNodeWithText("Sample press").assertDoesNotExist()
        compose.onNodeWithText("Sample row").performClick()
        compose.runOnIdle { assertEquals(row.name, added) }
    }

    @Test
    fun otherLiftsDoNotFillSpokesAndDraftCanBeResumed() {
        history.value = workout(other, 90.0, 1)
        show(draft = true)
        compose.onNodeWithText("Resume workout").performClick()
        compose.runOnIdle { assertEquals(true, openedTrack) }
        scrollTo("Other lifts have individual ratings only")
        scrollTo("0 of 10 rated")
        scrollTo("1 rated")
    }

    @Test
    fun unreadableDraftRemainsVisibleEvenWithRatedHistory() {
        history.value = workout(press, 95.0, 1)
        show(error = true)
        compose.onNodeWithText("Draft needs attention · Open Track").performClick()
        compose.runOnIdle { assertEquals(true, openedTrack) }
        scrollTo("1 of 10 rated")
    }

    @Test
    fun pickerWaitsForHistoryAndUsesSavedReference() {
        val profile = mutableStateOf<StrengthProfile?>(null)
        compose.setContent {
            SimpleJimTheme { BrowseExercisesButton(catalog, true, {}, profile.value) }
        }
        compose.onNodeWithText("Browse").performClick()
        compose.onNodeWithContentDescription("Compare Sample press").performClick()
        compose.onNodeWithText("Strength standards").assertDoesNotExist()
        compose.runOnIdle { profile.value = strengthProfile(workout(press, 60.0, 6), catalog, "F") }
        compose.onNodeWithText("Meets the Elite threshold").performScrollTo().assertIsDisplayed()
    }
}
