package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.RunningHistory
import com.simplejim.tracker.scoring.foundationalTimeline
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AthleteCardTest {
    @get:Rule val compose = createComposeRule()
    private val now = Instant.parse("2026-12-22T12:00:00Z")
    private val today = now.atZone(ZoneOffset.UTC).toLocalDate()
    private fun at(days: Long) = now.minusSeconds(days * 86400).toEpochMilli()
    private val profile = LifterProfile("M", 58, "217.5".toBigDecimal(), "lb")
    private val person = mutableStateOf<LifterProfile?>(profile)
    private val best = CardioEntryEntity("best", at(180), "OUTDOOR_RUN", 1800, 5000, "KILOMETER")
    private val recent = CardioEntryEntity("recent", at(10), "TREADMILL", 3840, 10000, "KILOMETER")
    private val entries = mutableStateOf<List<CardioEntryEntity>?>(listOf(best, recent))
    private var reviewed = false
    private var retry = false
    private var log = false

    private fun show(
        comparison: StrengthRange? = null,
        withStrength: Boolean = true,
        runReviews: Map<String, RunReview> = emptyMap(),
    ) {
        fun lift(name: String, lb: Double) = WorkoutExercise(name, listOf(WorkoutSet(lb, 1)))
        val session = WorkoutSession(1, at(10), "", listOf(
            lift("Squat", 386.0), lift("Paused Bench Press", 265.0), lift("Pendlay Row", 217.5),
        ))
        val history = if (withStrength) listOf(session) else emptyList()
        val range = mutableStateOf(comparison)
        compose.setContent {
            val lifter = person.value
            val strength = foundationalTimeline(history, lifter, emptyMap(), now, ZoneOffset.UTC)
            val running = entries.value?.let { RunningHistory(it, lifter, now, ZoneOffset.UTC, runReviews) }
            SimpleJimTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AthleteCard(
                        Modifier, HomeTimeline(strength, running, runReviews), range.value, { range.value = it },
                        adult = lifter != null && lifter.age >= 18, loadFailed = running == null,
                        onRetry = { retry = true }, onReview = { reviewed = true }, onLogRun = { log = true },
                    )
                }
            }
        }
    }

    private fun find(text: String) = compose.onNodeWithText(text, substring = true)

    @Test
    fun twoWindowsShowTheirOwnBestsAndThePastDoesNotIncludeLaterRuns() {
        val first = best.copy(id = "first", recordedAt = at(400), durationSeconds = 2400)
        entries.value = listOf(recent, first, best)
        show(StrengthRange.ONE_YEAR)
        find("All-time best · Provisional").assertIsDisplayed()
        find("At least 93.9 · Advanced").assertExists()
        compose.onNode(hasText("Running") and hasText("At least 88.1") and hasText("Advanced")).assertExists()
        find("Outdoor run · 5 km in 30:00 · ${today.minusDays(180).display()}").assertExists()
        find("Age grade 52.0%").assertExists()
        find("Last 90 days · Provisional").assertExists()
        find("At least 92.7 · Advanced").assertExists()
        compose.onNode(hasText("Running") and hasText("At least 86")).assertExists()
        find("Treadmill · 10 km in 1:04:00 · ${today.minusDays(10).display()}").assertExists()
        find("5K equivalent 30:29").assertExists()
        find("Through ${today.minusYears(1).display()}").performScrollTo().assertIsDisplayed()
        find("No earlier score").assertExists()
        find("Outdoor run · 5 km in 40:00").assertExists()
        compose.onNodeWithContentDescription("All time").assertDoesNotExist()
        compose.onNodeWithContentDescription("1 year ago").assertIsSelected()
        compose.onNodeWithContentDescription("Current only").performScrollTo().performClick().assertIsSelected()
        find("Through ").assertDoesNotExist()
        compose.onNodeWithContentDescription("1 month ago").performScrollTo().performClick().assertIsSelected()
        find("Through ${today.minusMonths(1).display()}").assertExists()
        find("Check the time").assertExists()
        find("Review run").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(reviewed) }
    }

    @Test
    fun unknownLiftingEffortDoesNotTurnAnAllOutRunIntoALowerBound() {
        show(runReviews = mapOf("best" to RunReview(allOut = true), "recent" to RunReview(allOut = true)))
        compose.onNodeWithText("93.9 · Advanced").assertExists()
        compose.onNodeWithText("92.7 · Advanced").assertExists()
        compose.onNode(hasText("Strength") and hasText("Effort unknown") and hasText("Advanced")).assertExists()
        find("At least").assertDoesNotExist()
    }

    @Test
    fun missingScoreAndFailedReadHaveDifferentNextSteps() {
        entries.value = null
        show(withStrength = false)
        find("Retry history").performClick()
        compose.runOnIdle {
            assertTrue(retry)
            entries.value = listOf(best)
        }
        find("No recent score").assertIsDisplayed()
        find("legs, push and pull").assertIsDisplayed()
        find("At least 88.1").assertIsDisplayed()
        find("0 · Beginner").assertDoesNotExist()
        compose.runOnIdle { entries.value = emptyList() }
        find("1 mile to 43 km").assertIsDisplayed()
        find("Review run").assertDoesNotExist()
        find("Log a run").performClick()
        compose.runOnIdle { assertTrue(log) }
    }

    @Test
    fun aRoundedAgeGradeCannotHideTheReasonForAHold() {
        entries.value = listOf(best.copy(durationSeconds = 1170))
        show()
        find("Confirm runs").assertIsDisplayed()
        find("5K equivalent").assertDoesNotExist()
        val held = RunningHistory(entries.value!!, profile, now, ZoneOffset.UTC).runs.single()
        assertTrue(held.metrics().contains(">80.0%"))
    }

    @Test
    fun juniorsAndMissingProfilesGetTimesWithoutGradesOrLevels() {
        person.value = null
        show()
        for (lifter in listOf(null, profile.copy(age = 17))) {
            compose.runOnIdle { person.value = lifter }
            find("Running times").assertIsDisplayed()
            find("5K equivalent 30:29").assertIsDisplayed()
            find("Age grade").assertDoesNotExist()
            find("Athlete rating").assertDoesNotExist()
            find("At least").assertDoesNotExist()
        }
    }
}
