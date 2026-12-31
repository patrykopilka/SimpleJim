package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.cardio.CardioState
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutCalendarScreenTest {
    @get:Rule val compose = createComposeRule()

    private val leapDay = LocalDate.of(2024, 2, 29)
    private fun session(day: LocalDate, id: Long, note: String, name: String): WorkoutSession {
        val at = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return WorkoutSession(at + id, at, note, listOf(WorkoutExercise(name, listOf(WorkoutSet(75.0, 8)))))
    }

    private fun waitForCalendar() {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Previous month").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun date(day: LocalDate, details: String) = compose.onNodeWithContentDescription(
        "${day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))}, $details",
    )

    @Test
    fun opensLastSaveMonthAndShowsOnlyThatDaysSessions() {
        val later = session(leapDay.plusDays(1), 1, "March", "Plank")
        val first = session(leapDay, 2, "Morning", "Squat")
        val second = session(leapDay, 3, "Evening", "Bench Press")
        val restore = StateRestorationTester(compose)
        restore.setContent {
            SimpleJimTheme {
                HistoryScreen(Modifier.width(320.dp), listOf(later, second, first), second.id, {})
            }
        }
        compose.onNodeWithText("Calendar").performClick()
        waitForCalendar()
        date(leapDay, "2 workouts, Chest, Legs").performScrollTo().performClick()
        compose.onNodeWithText("Evening").assertIsDisplayed()
        compose.onNodeWithText("Morning").assertIsDisplayed()
        compose.onNodeWithText("Plank").assertDoesNotExist()
        compose.onNodeWithText("Workout 1").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Next month").performClick()
        date(leapDay.plusDays(1), "1 workout, Core").performClick()
        restore.emulateSavedInstanceStateRestore()
        waitForCalendar()
        compose.onNodeWithText("Plank").assertIsDisplayed()
        compose.onNodeWithText("75.0 lb × 8").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Previous month").performClick()
        date(leapDay.minusDays(1), "No workouts").performScrollTo().performClick()
        compose.onNodeWithText("No workouts logged on this day.").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Back to workout history").performClick()
        compose.onNodeWithText("View workout").assertIsDisplayed()
    }

    @Test
    fun waitsForHistoryBeforeChoosingTheInitialMonth() {
        val loading = mutableStateOf(true)
        val workout = session(leapDay, 1, "Evening", "Plank")
        compose.setContent {
            SimpleJimTheme {
                HistoryScreen(
                    Modifier, if (loading.value) emptyList() else listOf(workout), null, {},
                    historyStatus = if (loading.value) "Loading workouts…" else null,
                )
            }
        }
        compose.onNodeWithText("Calendar").assertIsNotEnabled()
        compose.onNodeWithText("Nothing here yet").assertDoesNotExist()
        compose.runOnIdle { loading.value = false }
        compose.onNodeWithText("Calendar").performClick()
        waitForCalendar()
        date(leapDay, "1 workout, Core").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun cardioOnlyDayOpensAfterLoadAndRetainsEachActivityAndItsChart() {
        val cardio = mutableStateOf(CardioState())
        val noon = leapDay.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val run = CardioEntryEntity("run", noon, "OUTDOOR_RUN", 900, 3000, "KILOMETER")
        val walk = CardioEntryEntity("walk", noon - 3600000, "OUTDOOR_WALK", 1800, 1500, "MILE")
        compose.setContent {
            SimpleJimTheme { HistoryScreen(Modifier, emptyList(), null, {}, cardio = cardio.value) }
        }
        compose.onNodeWithText("Calendar").assertIsNotEnabled()
        compose.runOnIdle { cardio.value = CardioState(entries = listOf(run, walk), historyReady = true) }
        compose.onNodeWithText("Nothing here yet").assertDoesNotExist()
        compose.onNodeWithText("Calendar").performClick()
        waitForCalendar()
        compose.onNodeWithText("2 workouts on 1 day").assertIsDisplayed()
        date(leapDay, "2 workouts, Cardio").performScrollTo().performClick()
        compose.onNodeWithText("3 km · 5:00/km average").assertIsDisplayed()
        compose.onNodeWithText("1.5 mi · 20:00/mi average").assertIsDisplayed()
        compose.onNodeWithContentDescription("View Outdoor run chart").performClick()
        compose.onNodeWithText("Avg pace").performClick()
        compose.onNodeWithText("5:00/km").assertIsDisplayed()
        compose.onNodeWithText("Back to workout").performClick()
        compose.onNodeWithText("Outdoor walk · 30:00").assertIsDisplayed()
    }

    @Test
    fun calendarShowsOnlyAnActualNoonTime() {
        val noon = leapDay.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()
        val run = CardioEntryEntity("run", noon.toEpochMilli(), "OUTDOOR_RUN", 900, 3000, "KILOMETER")
        val entry = mutableStateOf(run.copy(hasTime = false))
        compose.setContent { SimpleJimTheme { CardioHistoryRecord(entry.value, inCalendar = true) {} } }
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date.from(noon))
        compose.onNodeWithText("Outdoor run · 15:00").assertIsDisplayed()
        compose.onNodeWithText(time).assertDoesNotExist()
        compose.runOnIdle { entry.value = run }
        compose.onNodeWithText(time).assertIsDisplayed()
    }

    @Test
    fun repeatedStrengthJumpWaitsForHistoryAndOverridesThePreviousScrollPosition() {
        val lifts = (12L downTo 1L).map { session(leapDay, it, "Lift $it", "Squat") }
        val target = ChartWorkout.Strength(lifts.last().id, lifts.last().performedAt)
        val pending = mutableStateOf<ChartWorkout?>(target)
        val ready = mutableStateOf(false)
        val chart = mutableStateOf(false)
        compose.setContent {
            SimpleJimTheme {
                val holder = rememberSaveableStateHolder()
                if (!chart.value) holder.SaveableStateProvider("workouts") {
                    HistoryScreen(
                        Modifier, if (ready.value) lifts else emptyList(), null, { chart.value = true },
                        historyStatus = if (ready.value) null else "Loading workouts…",
                        pendingWorkout = pending.value, onWorkoutOpened = { pending.value = null },
                    )
                }
            }
        }
        compose.onNodeWithText("Loading workouts…").assertIsDisplayed()
        compose.runOnIdle { ready.value = true }
        waitForCalendar()
        compose.onNodeWithText("Lift 1").assertIsDisplayed()
        compose.onNodeWithText("Selected workout").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToKey(lifts.first().id)
        compose.onAllNodesWithContentDescription("View Squat chart")[0].performClick()
        compose.onNodeWithText("Workout calendar").assertDoesNotExist()
        compose.runOnIdle {
            pending.value = target
            chart.value = false
        }
        waitForCalendar()
        compose.onNodeWithText("Lift 1").assertIsDisplayed()
        compose.onNodeWithText("Selected workout").assertIsDisplayed()
    }

    @Test
    fun chartDotOpensItsExactWorkoutInAnotherMonthAndRestoresOnRotation() {
        val lifts = (1L..8L).map { session(leapDay, it, "", "Squat") }
        val at = lifts.first().performedAt
        val target = CardioEntryEntity("b", at, "OUTDOOR_RUN", 900, 3000, "KILOMETER")
        val march = leapDay.plusDays(1)
        val newer = target.copy(id = "c", recordedAt = session(march, 9, "", "Squat").performedAt)
        val cardio = CardioState(
            entries = listOf(newer, target, target.copy(id = "a", durationSeconds = 850)), historyReady = true,
        )
        val restore = StateRestorationTester(compose)
        restore.setContent {
            SimpleJimTheme { HistoryScreen(Modifier, lifts, null, {}, cardio = cardio) }
        }
        compose.onNodeWithText("Calendar").performClick()
        waitForCalendar()
        date(march, "1 workout, Cardio").performClick()
        compose.onNodeWithContentDescription("View Outdoor run chart").performClick()
        // All three runs cover 3 km. The middle dot is the second of the two tied February runs.
        compose.onNodeWithContentDescription("Distance line chart", substring = true).performTouchInput { click(center) }
        val chosen = hasText("Selected workout") and hasAnyAncestor(hasTestTag("cardio-b"))
        compose.onNode(chosen).assertIsDisplayed()
        compose.onNodeWithText(leapDay.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))).assertIsDisplayed()
        restore.emulateSavedInstanceStateRestore()
        waitForCalendar()
        compose.onNode(chosen).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        date(leapDay, "10 workouts, Legs, Cardio").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun newerCardioDeterminesTheMonthAndMixedDaysShowBothKindsOfWorkout() {
        val older = session(leapDay, 1, "", "Squat")
        val first = leapDay.plusDays(1)
        val lift = session(first, 2, "Evening", "Plank")
        val entry = CardioEntryEntity("treadmill", lift.performedAt + 5, "TREADMILL", 600, 1000, "MILE", 1500)
        compose.setContent {
            SimpleJimTheme(darkTheme = true) {
                HistoryScreen(
                    Modifier.width(320.dp), listOf(lift, older), older.id, {},
                    cardio = CardioState(entries = listOf(entry), historyReady = true),
                )
            }
        }
        compose.onNodeWithText("Calendar").performClick()
        waitForCalendar()
        date(first, "2 workouts, Core, Cardio").performClick()
        compose.onNodeWithText("Plank").assertIsDisplayed()
        compose.onNodeWithText("1 mi · 10:00/mi average · 1.5% incline").assertIsDisplayed()
        compose.onNodeWithText("Squat").assertDoesNotExist()
    }

    @Test
    fun failedCardioLoadKeepsStrengthVisibleAndRetryAddsTheMissingDot() {
        val lift = session(leapDay, 1, "", "Squat")
        val stairs = CardioEntryEntity("stairs", lift.performedAt, "STAIRS", 300, floorThousandths = 12000)
        val cardio = mutableStateOf(CardioState(historyUnavailable = true))
        compose.setContent {
            SimpleJimTheme {
                HistoryScreen(
                    Modifier, listOf(lift), null, {}, cardio = cardio.value,
                    onRetryCardio = { cardio.value = CardioState(entries = listOf(stairs), historyReady = true) },
                )
            }
        }
        compose.onNodeWithText("Calendar").performClick()
        waitForCalendar()
        date(leapDay, "1 workout, Legs").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Retry cardio").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("2 workouts, Legs, Cardio", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Retry cardio").assertDoesNotExist()
    }

    @Test
    fun emptyHistoryCanBrowseAndReturnToToday() {
        compose.setContent { SimpleJimTheme(darkTheme = true) { HistoryScreen(Modifier, emptyList(), null, {}) } }
        compose.onNodeWithText("Calendar").performClick()
        waitForCalendar()
        compose.onNodeWithText("No workouts this month").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous month").performClick()
        compose.onNodeWithText("Today").performClick()
        compose.onNodeWithContentDescription("Next month").assertIsNotEnabled()
        date(LocalDate.now(), "No workouts").performScrollTo().assertIsDisplayed()
    }
}
