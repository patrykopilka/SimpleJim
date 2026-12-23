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
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.LoadConvention
import com.simplejim.tracker.standards.Muscle
import com.simplejim.tracker.standards.StandardRow
import com.simplejim.tracker.standards.StrengthDashboard
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.standards.strengthDashboard
import com.simplejim.tracker.standards.strengthTimeline
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneOffset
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

    private val person = mutableStateOf<LifterProfile?>(null)
    private val range = mutableStateOf<StrengthRange?>(null)
    private val now = Instant.parse("2026-12-22T12:00:00Z")

    private fun show(
        compact: Boolean = false,
        draft: Boolean = false,
        error: Boolean = false,
        exercises: ExerciseCatalog = catalog,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (compact) Density(density.density, 1.5f) else density) {
                SimpleJimTheme(darkTheme = compact) {
                    StrengthHome(
                        modifier = if (compact) Modifier.width(320.dp) else Modifier,
                        timeline = strengthTimeline(history.value, exercises, reference.value, person.value, now, ZoneOffset.UTC),
                        selectedRange = range.value,
                        onRangeChange = { range.value = it },
                        catalog = exercises,
                        referenceSex = reference.value,
                        onReferenceChange = { reference.value = it },
                        onProfileChange = { person.value = it },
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
    fun comparingSnapshotsKeepsZeroAndMissingDistinctAndShowsTheSetsBehindTheChange() {
        val first = workout(press, 15.0, 1).single().copy(performedAt = Instant.parse("2026-11-01T12:00:00Z").toEpochMilli())
        val later = workout(press, 60.0, 6).single().copy(id = 2, performedAt = now.toEpochMilli())
        val newGroup = workout(row, 40.0, 1).single().copy(id = 3, performedAt = now.toEpochMilli())
        history.value = listOf(later, first, newGroup)
        show()
        compose.onNodeWithContentDescription("1 month ago").performClick().assertIsSelected()
        scrollTo("1 higher   ·   1 new")
        scrollTo("No earlier rating")
        scrollTo("0 → 3  (+3)")
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Previously 0, now 3, up 3"))
            .assertIsDisplayed()
        compose.onNodeWithText("Chest").performClick()
        scrollTo("1 month ago  ·  Below Beginner  ·  0/5")
        compose.onNodeWithText("Sample press  ·  15 lb single", substring = true).assertIsDisplayed()
        scrollTo("3M")
        compose.onNodeWithContentDescription("3 months ago").performClick()
        scrollTo("Only your current levels are shown")
        compose.onNodeWithText("0 → 3  (+3)").assertDoesNotExist()
        scrollTo("All")
        compose.onNodeWithContentDescription("All time").performClick()
        scrollTo("First day per group")
        scrollTo("1 higher   ·   1 unchanged")
        scrollTo("First rated day  ·  Below Beginner  ·  0/5")
        scrollTo("Now")
        compose.onNodeWithContentDescription("Current only").performClick()
        scrollTo("All-time bests  ·  Beginner to Elite")
        compose.onNodeWithText("0 → 3  (+3)").assertDoesNotExist()
    }

    @Test
    fun addingASecondReferenceCanLowerTheCombinedScoreWithoutChangingTheOriginalLift() {
        val incline = press.copy(name = "Incline")
        val levels = listOf(20.0, 40.0, 60.0, 80.0, 100.0)
        val references = ExerciseCatalog(
            listOf(press, incline),
            mapOf(
                press.name to listOf(StandardRow("M", "lb", "age", 30.0, levels)),
                incline.name to listOf(StandardRow("M", "lb", "bodyweight", 160.0, levels)),
            ),
        )
        person.value = LifterProfile("M", 30, BigDecimal("160"), "lb")
        history.value = workout(press, 80.0, 1) + workout(incline, 40.0, 1).single().copy(id = 2, performedAt = now.toEpochMilli())
        show(exercises = references)
        compose.onNodeWithContentDescription("All time").performClick()
        scrollTo("1 group rated lower")
        scrollTo("4 → 3  (-1)")
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Previously 4, now 3, down 1"))
            .assertIsDisplayed()
        compose.onNodeWithText("Chest").performClick()
        scrollTo("First rated day  ·  Advanced  ·  4/5")
        scrollTo("Weight 2/5  ·  Age 4/5")
    }

    @Test
    fun selectedHistoryReflectsNewSetsAndReferenceChangesInDarkMode() {
        history.value = workout(press, 40.0, 1)
        show(compact = true)
        compose.onNodeWithContentDescription("1 year ago").performScrollTo().performClick()
        scrollTo("2 → 2  (unchanged)")
        compose.runOnIdle {
            history.value += workout(press, 70.0, 1).single().copy(id = 2, performedAt = now.toEpochMilli())
        }
        scrollTo("2 → 3  (+1)")
        scrollTo("Female")
        compose.onNodeWithText("Female").performClick()
        scrollTo("4 → 5  (+1)")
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
    fun oneEstimateKeepsHalfLevelsAndOpensOnTheCorrectMetricOrAgeRow() {
        val metric = StandardRow("M", "kg", "bodyweight", 80.0, listOf(10.0, 20.0, 40.0, 50.0, 60.0))
        val age = StandardRow("M", "lb", "age", 35.0, listOf(10.0, 20.0, 30.0, 40.0, 50.0))
        val rows = listOf(metric, metric.copy(axis = 85.0), age, age.copy(axis = 30.0)) + catalog.standards.getValue(press.name)
        history.value = workout(press, 60.0, 6)
        show(exercises = ExerciseCatalog(listOf(press), mapOf(press.name to rows)))
        compose.runOnIdle { person.value = LifterProfile("M", 33, BigDecimal("81.5"), "kg") }
        scrollTo("Intermediate+")
        compose.onNodeWithText("3.5/5").assertIsDisplayed()
        compose.onNodeWithText("Weight 80 kg").assertDoesNotExist()
        compose.onNodeWithText("Age 35").assertDoesNotExist()
        compose.onNodeWithText("Chest").performClick()
        scrollTo("Weight 2/5  ·  Age 5/5")
        scrollTo("Weight 80 kg")
        compose.onNodeWithText("Weight 80 kg").performClick()
        compose.onNodeWithText("Change bodyweight · 80 kg").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Meets the Novice threshold").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Age").performScrollTo().performClick()
        compose.onNodeWithText("Change age · 35 years").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Meets the Elite threshold").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun changesInProfileRecalculateTheSingleScoreAndShowMissingAgeRatingsAccurately() {
        val weight = StandardRow("M", "lb", "bodyweight", 175.0, listOf(20.0, 40.0, 75.0, 100.0, 130.0))
        val older = StandardRow("M", "lb", "age", 60.0, listOf(20.0, 30.0, 50.0, 60.0, 100.0))
        val younger = weight.copy(dimension = "age", axis = 30.0)
        val rows = listOf(weight, older, younger)
        history.value = workout(press, 60.0, 6)
        person.value = LifterProfile("M", 60, BigDecimal("175"), "lb")
        show(compact = true, exercises = ExerciseCatalog(listOf(press), mapOf(press.name to rows)))
        scrollTo("Intermediate")
        scrollTo("3/5")
        compose.runOnIdle { person.value = person.value?.copy(age = 30) }
        scrollTo("Novice")
        scrollTo("2/5")
        compose.runOnIdle { person.value = person.value?.copy(age = 72) }
        scrollTo("Sample press · Weight only")
        scrollTo("2/5")
        compose.onNodeWithText("Chest").performClick()
        scrollTo("Weight 175 lb")
        compose.onNodeWithText("Age 60").assertDoesNotExist()
    }

    @Test
    fun changingTheTableFollowsItsWinningSetForBodyweightAndAddedLoad() {
        val pull = ExerciseTemplate("Pull Ups", hasStandards = true, muscle = Muscle.BACK)
        val reps = StandardRow("M", "reps", "bodyweight", 160.0, listOf(1.0, 2.0, 4.0, 6.0, 8.0))
        val added = StandardRow("M", "load-lb", "bodyweight", 160.0, listOf(-10.0, 0.0, 20.0, 40.0, 60.0))
        val rows = listOf(
            reps, added,
            reps.copy(dimension = "age", axis = 30.0, levels = listOf(1.0, 4.0, 8.0, 10.0, 12.0)),
            added.copy(dimension = "age", axis = 30.0, levels = listOf(-10.0, 0.0, 5.0, 10.0, 20.0)),
        )
        val moves = ExerciseCatalog(listOf(pull), mapOf(pull.name to rows))
        val both = workout(pull, 0.0, 6) + workout(pull, 20.0, 1)
        val profile = strengthDashboard(both, moves, "M", LifterProfile("M", 30, BigDecimal("160"), "lb"))
        compose.setContent { SimpleJimTheme { BrowseExercisesButton(moves, true, {}, profile) } }
        compose.onNodeWithText("Browse").performClick()
        compose.onNodeWithContentDescription("Compare Pull Ups").performClick()
        compose.onNodeWithText("Logged reps · Pull Ups · 0 lb × 6").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Meets the Advanced threshold").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Age").performScrollTo().performClick()
        compose.onNodeWithText("Logged single · Pull Ups · 20 lb × 1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Meets the Elite threshold").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Bodyweight").performScrollTo().performClick()
        compose.onNodeWithText("Logged reps · Pull Ups · 0 lb × 6").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pickerWaitsForHistoryAndUsesSavedReference() {
        val profile = mutableStateOf<StrengthDashboard?>(null)
        compose.setContent {
            SimpleJimTheme { BrowseExercisesButton(catalog, true, {}, profile.value) }
        }
        compose.onNodeWithText("Browse").performClick()
        compose.onNodeWithContentDescription("Compare Sample press").performClick()
        compose.onNodeWithText("Strength standards").assertDoesNotExist()
        compose.runOnIdle { profile.value = strengthDashboard(workout(press, 60.0, 6), catalog, "F", null) }
        compose.onNodeWithText("Meets the Elite threshold").performScrollTo().assertIsDisplayed()
    }
}
