package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.Vo2Reading
import com.simplejim.tracker.Vo2Source
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.RunningHistory
import com.simplejim.tracker.scoring.adultAthlete
import com.simplejim.tracker.scoring.foundationalTimeline
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Vo2CardTest {
    @get:Rule val compose = createComposeRule()
    private val now = Instant.parse("2026-12-22T12:00:00Z")
    private val today = now.atZone(ZoneOffset.UTC).toLocalDate()
    private val profile = LifterProfile("M", 58, "217.5".toBigDecimal(), "lb")
    private val reading = mutableStateOf<Vo2Reading?>(null)
    private val liftAge = mutableStateOf(90L)
    private val reviews = mutableStateOf(emptyMap<String, RunReview>())
    private fun at(days: Long) = now.minusSeconds(days * 86400).toEpochMilli()

    private fun show(vararg runs: CardioEntryEntity) {
        fun lift(name: String, lb: Double) = WorkoutExercise(name, listOf(WorkoutSet(lb, 1)))
        val lifts = listOf(lift("Squat", 386.0), lift("Paused Bench Press", 265.0), lift("Pendlay Row", 217.5))
        val athlete = requireNotNull(profile.adultAthlete())
        compose.setContent {
            val history = listOf(WorkoutSession(1, at(liftAge.value), "", lifts))
            val strength = foundationalTimeline(history, profile, emptyMap(), now, ZoneOffset.UTC)
            val running = RunningHistory(runs.toList(), profile, now, ZoneOffset.UTC, reviews.value)
            SimpleJimTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Vo2Card(Modifier, athlete, HomeTimeline(strength, running, reviews.value), reading.value) {
                        reading.value = it
                    }
                }
            }
        }
    }

    private fun find(text: String) = compose.onNodeWithText(text, substring = true)
    private fun click(text: String) = compose.onNodeWithText(text).performClick()
    private fun enter(value: String) = compose.onNode(hasSetTextAction()).performTextReplacement(value)

    @Test
    fun onlyExplicitSaveChangesTheReadingAndSource() {
        show()
        click("Add reading")
        compose.onNodeWithText("Watch").assertIsSelected()
        val save = compose.onNodeWithText("Save reading")
        save.assertIsNotEnabled()
        for (invalid in listOf("24.9", "60,1")) {
            enter(invalid)
            save.assertIsNotEnabled()
        }
        enter("42,0")
        save.assertIsEnabled().performClick()
        val original = Vo2Reading(Vo2Source.WATCH, 42.0, today)
        compose.runOnIdle { assertEquals(original, reading.value) }
        find("Watch · ").assertExists()
        find("5K equivalent 26:30").assertExists()
        click("Edit reading")
        click("Lab")
        enter("25")
        save.assertIsEnabled()
        click("Cancel")
        compose.runOnIdle { assertEquals(original, reading.value) }
        click("Edit reading")
        compose.onNodeWithText("Watch").assertIsSelected()
        click("Lab")
        enter("60")
        save.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(Vo2Reading(Vo2Source.LAB, 60.0, today), reading.value) }
        find("Lab · ").assertExists()
        click("Edit reading")
        click("Remove reading")
        click("Remove")
        compose.runOnIdle { assertEquals(null, reading.value) }
        find("Projected running").assertDoesNotExist()
    }

    @Test
    fun expiredAndFutureReadingsRemainEditableButDoNotProject() {
        val saved = Vo2Reading(Vo2Source.LAB, 42.0, today.minusDays(90))
        reading.value = saved
        show()
        find("Projected running level · 104").assertExists()
        for (date in listOf(today.minusDays(91), today.plusDays(1))) {
            compose.runOnIdle { reading.value = saved.copy(day = date) }
            find("Projected running").assertDoesNotExist()
            find("Projected athlete").assertDoesNotExist()
            click("Edit reading")
            compose.onNodeWithText("Save reading").assertIsNotEnabled()
            click("Cancel")
        }
    }

    @Test
    fun anExpiredLiftCannotSupplyProjectedAthleteStrength() {
        reading.value = Vo2Reading(Vo2Source.WATCH, 42.0, today)
        show()
        find("Projected running").assertExists()
        find("Projected athlete").assertExists()
        compose.runOnIdle { liftAge.value = 91 }
        find("Projected running").assertExists()
        find("Projected athlete").assertDoesNotExist()
        find("Log").assertExists()
    }

    @Test
    fun latestAllOutFieldTestChangesWithReviewsAndNeverUsesExpiredRuns() {
        fun run(id: String, days: Long, distance: Long) =
            CardioEntryEntity(id, at(days), "OUTDOOR_RUN", 720, distance, "KILOMETER")
        val tested = RunReview(allOut = true)
        val baseline = mapOf("old" to tested, "recent" to tested)
        reviews.value = baseline
        show(run("latest", 2, 2100), run("recent", 90, 2400), run("old", 91, 2500))
        find("12-minute estimate").assertExists()
        find("Outdoor run · 2.4 km in 12:00").assertExists()
        compose.runOnIdle { reviews.value = baseline + ("latest" to tested) }
        find("Outdoor run · 2.1 km in 12:00").assertExists()
        compose.runOnIdle { reviews.value = baseline + ("latest" to tested.copy(excluded = true)) }
        find("Outdoor run · 2.4 km in 12:00").assertExists()
        compose.runOnIdle { reviews.value = mapOf("old" to tested) }
        find("12-minute estimate").assertDoesNotExist()
    }
}
