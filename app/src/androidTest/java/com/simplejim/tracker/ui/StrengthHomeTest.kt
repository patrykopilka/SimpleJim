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
import androidx.compose.ui.test.assertIsNotEnabled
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
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.foundationalTimeline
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
    private val catalog = ExerciseCatalog(listOf(press), mapOf(press.name to listOf(
        StandardRow("M", "lb", "overall", null, listOf(20.0, 40.0, 60.0, 80.0, 100.0)),
        StandardRow("F", "lb", "overall", null, listOf(10.0, 20.0, 30.0, 40.0, 50.0)),
    )))
    private val athlete = LifterProfile("M", 58, BigDecimal("217.5"), "lb")
    private val person = mutableStateOf<LifterProfile?>(athlete)
    private val range = mutableStateOf<StrengthRange?>(null)
    private val history = mutableStateOf(emptyList<WorkoutSession>())
    private val confirmations = mutableStateOf(emptyMap<SetKey, Confirmation>())
    private val now = Instant.parse("2026-12-22T12:00:00Z")
    private var added = ""
    private var openedTrack = false
    private var openedHistory = false
    private var reviewed = false

    private fun lift(name: String, lb: Double, reps: Int = 1) = WorkoutExercise(name, listOf(WorkoutSet(lb, reps)))
    private fun session(id: Long, age: Long, vararg lifts: WorkoutExercise) =
        WorkoutSession(id, now.minusSeconds(age * 86400).toEpochMilli(), "", lifts.toList())

    private fun show(compact: Boolean = false, draft: Boolean = false, error: Boolean = false) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (compact) Density(density.density, 1.5f) else density) {
                SimpleJimTheme(darkTheme = compact) {
                    StrengthHome(
                        modifier = if (compact) Modifier.width(320.dp) else Modifier,
                        timeline = foundationalTimeline(history.value, person.value, confirmations.value, now, ZoneOffset.UTC),
                        selectedRange = range.value,
                        onRangeChange = { range.value = it },
                        lifter = person.value,
                        referenceSex = "M",
                        onProfileChange = { person.value = it },
                        hasHistory = history.value.isNotEmpty(),
                        onReview = { reviewed = true },
                        onHistory = { openedHistory = true },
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

    private fun find(label: String, partial: Boolean = false) = compose.onNodeWithText(label, substring = partial)
    private fun scrollTo(label: String, partial: Boolean = false) {
        val list = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        compose.onNode(list).performScrollToNode(hasText(label, substring = partial))
        find(label, partial).assertIsDisplayed()
    }

    @Test
    fun profileCanBeSetUpWithoutTheCatalogAndRemovingItHidesScores() {
        person.value = null
        history.value = listOf(session(1, 0, lift("Paused Bench Press", 210.0)))
        show()
        find("Set up profile").assertIsDisplayed().performClick()
        find("Lifter profile").assertIsDisplayed()
        find("Cancel").performScrollTo().performClick()
        compose.runOnIdle { person.value = athlete }
        scrollTo("1 of 6 scored")
        scrollTo("Edit profile")
        find("Edit profile").performClick()
        find("Remove profile").performScrollTo().performClick()
        find("Remove").performClick()
        find("Set up profile").assertIsDisplayed()
        find("Overall strength", true).assertDoesNotExist()
        find("Last 90 days").assertDoesNotExist()
    }

    @Test
    fun juniorSeesPersonalProgressOnlyAndCanOpenSavedHistory() {
        person.value = athlete.copy(age = 17)
        history.value = listOf(session(1, 0, lift("Deadlift", 250.0)))
        show()
        find("Personal progress").assertIsDisplayed()
        find("Overall strength", true).assertDoesNotExist()
        find("Last 90 days").assertDoesNotExist()
        find("View strength history").performClick()
        compose.runOnIdle { assertEquals(true, openedHistory) }
    }

    @Test
    fun missingGroupsOfferScoringLiftsAndNeverBecomeZero() {
        show()
        scrollTo("0 of 6 scored")
        scrollTo("Glutes and hamstrings")
        find("Glutes and hamstrings").performClick()
        scrollTo("Log Deadlift")
        find("Log Deadlift").performClick()
        compose.runOnIdle { assertEquals("Deadlift", added) }
        find("0 · Beginner").assertDoesNotExist()
    }

    @Test
    fun backAndArmsExposeSeparateLiftsAndPartialGroups() {
        history.value = listOf(session(1, 0, lift("Pull Ups", 25.0), lift("Strict Curl", 80.0)))
        show()
        scrollTo("2 of 6 scored")
        scrollTo("Back")
        find("Back").performClick()
        scrollTo("Log Pull Ups")
        scrollTo("Log Pendlay Row")
        scrollTo("Arms")
        find("Arms").performClick()
        scrollTo("Biceps · Strict Curl")
        scrollTo("Triceps · Close Grip Bench Press")
        compose.runOnIdle {
            history.value = history.value + session(2, 0, lift("Close Grip Bench Press", 200.0))
        }
        scrollTo("Close Grip Bench Press · 200 lb × 1", true)
    }

    @Test
    fun olderGroupStaysOnTheRadarAndKeepsItsEarlierSources() {
        history.value = listOf(session(1, 387, lift("Paused Bench Press", 200.0)))
        show()
        find("No recent score").assertIsDisplayed()
        compose.onNodeWithContentDescription("1 year ago").performClick().assertIsSelected()
        scrollTo("1 unchanged")
        scrollTo("1 of 6 scored")
        scrollTo("Chest")
        find("Chest").performClick()
        scrollTo("Earlier · At least 75.4  (steady)")
        scrollTo("No score in the last 90 days")
        scrollTo("Paused Bench Press · 75.4", true)
    }

    @Test
    fun overallAndExpandedLiftsShowIndependentBestsAndRespectReviews() {
        val old = session(
            1, 400, lift("Paused Bench Press", 265.0), lift("Squat", 386.0), lift("Pendlay Row", 217.5),
        )
        val recent = session(
            2, 90, lift("Paused Bench Press", 212.0), lift("Squat", 308.8), lift("Pendlay Row", 174.0),
        )
        history.value = listOf(recent, old)
        show()
        find("Overall strength · All-time best").assertIsDisplayed()
        find("At least 99.97 · Advanced").assertIsDisplayed()
        compose.onNode(
            hasText("Last 90 days") and hasText("At least 80 · Intermediate") and hasText("Provisional", substring = true),
        ).assertIsDisplayed()
        scrollTo("Chest")
        find("Chest").performClick()
        val today = now.atZone(ZoneOffset.UTC).toLocalDate()
        scrollTo("Paused Bench Press · 265 lb × 1 · ${today.minusDays(400).display()}")
        scrollTo("Paused Bench Press · 212 lb × 1 · ${today.minusDays(90).display()}")
        compose.runOnIdle { confirmations.value = mapOf(SetKey(2, 0, 0) to Confirmation(false)) }
        scrollTo("No score in the last 90 days")
        scrollTo("No recent score")
        find("At least 99.97 · Advanced").assertIsDisplayed()
    }

    @Test
    fun excludingTheOnlyRatingHidesComparisonControlsAndChanges() {
        history.value = listOf(session(1, 0, lift("Paused Bench Press", 200.0)))
        show()
        compose.onNodeWithContentDescription("1 month ago").performClick().assertIsSelected()
        compose.runOnIdle { confirmations.value = mapOf(SetKey(1, 0, 0) to Confirmation(false)) }
        compose.onNodeWithContentDescription("1 month ago").assertDoesNotExist()
        find("No earlier score").assertDoesNotExist()
        scrollTo("0 of 6 scored")
        find("No earlier score").assertDoesNotExist()
    }

    @Test
    fun changingProfileUpdatesScoresAndAllComparesTheFirstDay() {
        history.value = listOf(
            session(1, 500, lift("Paused Bench Press", 100.0)),
            session(2, 0, lift("Paused Bench Press", 200.0)),
        )
        show()
        compose.onNodeWithContentDescription("All time").performClick()
        find("First day per group").assertIsDisplayed()
        scrollTo("Earlier · At least 37.7  (+37.7)", true)
        find("At least 75.4").assertIsDisplayed()
        compose.runOnIdle { person.value = athlete.copy(sex = "F") }
        find("Earlier · At least 37.7", true).assertDoesNotExist()
        scrollTo("1 higher")
    }

    @Test
    fun techniqueAndEffortChangeTheScoreWithoutModifyingTheSet() {
        val original = session(1, 0, lift("Barbell Bench Press", 200.0))
        history.value = listOf(original)
        show()
        scrollTo("0 of 6 scored")
        find("Review sets").performClick()
        compose.runOnIdle {
            assertEquals(true, reviewed)
            confirmations.value = mapOf(SetKey(1, 0, 0) to Confirmation(true))
        }
        scrollTo("At least 75.4")
        compose.runOnIdle { confirmations.value = mapOf(SetKey(1, 0, 0) to Confirmation(true, true)) }
        scrollTo("75.4")
        compose.runOnIdle { assertEquals(original, history.value.single()) }
    }

    @Test
    fun compactDarkViewShowsTheTwoDumbbellExampleAndPreservesDraftAccess() {
        history.value = listOf(session(1, 0, lift("Dumbbell Bench Press", 80.0, 5)))
        show(compact = true, draft = true)
        find("Resume workout").performClick()
        compose.runOnIdle { assertEquals(true, openedTrack) }
        scrollTo("Chest")
        find("Chest").performClick()
        scrollTo("Best all-time and in the last 90 days")
        scrollTo("At least 82.3 · Intermediate")
        scrollTo("Estimated 1RM · 218.3 lb")
        scrollTo("Dumbbell Bench Press · 80 lb × 5", true)
    }

    @Test
    fun stalledDraftLeavesReviewAndHistoryAvailableButDisablesAdding() {
        history.value = listOf(session(1, 0, lift("Deadlift", 280.0)))
        show(error = true)
        find("Draft needs attention", true).assertIsDisplayed()
        scrollTo("Quads")
        find("Quads").performClick()
        scrollTo("Log Squat")
        find("Log Squat").assertIsNotEnabled()
        scrollTo("View strength history")
    }

    @Test
    fun completeRegionsGiveAnOverallScoreAndHelpExplainsNewLevels() {
        history.value = listOf(session(
            1, 0, lift("Paused Bench Press", 265.0), lift("Strict Standing Overhead Press", 172.0),
            lift("Back Squat", 386.0), lift("Deadlift", 448.0), lift("Pull Ups", 56.0),
            lift("Pendlay Row", 217.5), lift("Strict Curl", 133.0), lift("Close Grip Bench Press", 249.0),
        ))
        show()
        compose.onNode(hasText("Last 90 days") and hasText("At least 99.97 · Advanced")).assertIsDisplayed()
        find("How it works").performClick()
        find("The scale changed").assertIsDisplayed()
        find("0–5 scale", true).assertIsDisplayed()
        find("Done").performClick()
        scrollTo("6 of 6 scored")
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
        compose.runOnIdle { profile.value = strengthDashboard(listOf(session(1, 0, lift(press.name, 60.0, 6))), catalog, "F", null) }
        compose.onNodeWithText("Meets the Elite threshold").performScrollTo().assertIsDisplayed()
    }
}
