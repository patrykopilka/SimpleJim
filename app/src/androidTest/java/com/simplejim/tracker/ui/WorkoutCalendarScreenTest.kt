package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.data.WorkoutExercise
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.data.WorkoutSet
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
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
