package com.simplejim.tracker.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutDateFieldTest {
    @get:Rule val compose = createComposeRule()
    private val original = LocalDate.of(2020, 2, 12)
    private val chosen = mutableStateOf<LocalDate?>(original)

    private fun show(compact: Boolean, today: LocalDate = LocalDate.now()) {
        compose.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = if (compact) 320 else 400
                screenHeightDp = 780
                fontScale = 1f
                setLocale(Locale.US)
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                SimpleJimTheme(darkTheme = compact) {
                    WorkoutDateField(
                        chosen.value, { chosen.value = it }, true,
                        Modifier.width(configuration.screenWidthDp.dp), today = today,
                    )
                }
            }
        }
    }

    @Test
    fun calendarCanCancelOrCommitALeapDayAndResetToToday() {
        show(compact = false)
        compose.onNodeWithText("Backdated", substring = true).performClick()
        compose.onNodeWithText("Saturday, February 29, 2020").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(original, chosen.value) }
        compose.onNodeWithText("Backdated", substring = true).performClick()
        compose.onNodeWithText("Saturday, February 29, 2020").performClick()
        compose.onNodeWithText("Set date").performClick()
        compose.runOnIdle { assertEquals(LocalDate.of(2020, 2, 29), chosen.value) }
        compose.onNodeWithText("Today").performClick()
        compose.runOnIdle { assertNull(chosen.value) }
    }

    @Test
    fun typingTheDisplayedTodayClearsAnEarlierDraftDate() {
        show(compact = true, today = LocalDate.of(2024, 3, 1))
        compose.onNodeWithText("Backdated", substring = true).performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("03012024")
        compose.onNodeWithText("Set date").performClick()
        compose.runOnIdle { assertNull(chosen.value) }
    }

    @Test
    fun readingDateAcceptsDayNinetyAndRejectsDayNinetyOne() {
        val today = LocalDate.of(2026, 3, 31)
        val first = today.minusDays(90)
        compose.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = 320
                setLocale(Locale.US)
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                SimpleJimTheme {
                    PastDateDialog(
                        title = "Reading date", initial = original, today = today, earliest = first,
                        onDismiss = {}, onSelect = { chosen.value = it },
                    )
                }
            }
        }
        compose.onNodeWithText("Calendar").performClick()
        compose.onNodeWithText("Tuesday, December 30, 2025").assertIsNotEnabled()
        compose.onNodeWithText("Wednesday, December 31, 2025").assertIsEnabled()
        compose.onNodeWithText("Type date").performClick()
        val input = compose.onNode(hasSetTextAction())
        input.performTextReplacement("12302025")
        compose.onNodeWithText("Set date").assertIsNotEnabled()
        input.performTextReplacement("12312025")
        compose.onNodeWithText("Set date").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(first, chosen.value) }
    }

    @Test
    fun compactKeyboardRejectsFutureAndInvalidDates() {
        show(compact = true)
        compose.onNodeWithText("Backdated", substring = true).performClick()
        val input = compose.onNode(hasSetTextAction())
        input.performTextReplacement("1231${LocalDate.now().year + 1}")
        compose.onNodeWithText("Set date").assertIsNotEnabled()
        input.performTextReplacement("02302020")
        compose.onNodeWithText("Set date").assertIsNotEnabled()
        input.performTextReplacement("12312019")
        compose.onNodeWithText("Set date").performClick()
        compose.runOnIdle { assertEquals(LocalDate.of(2019, 12, 31), chosen.value) }
    }

    @Test
    fun viewWorkoutJumpsToAnOlderSessionWithTheExactSaveId() {
        val noon = original.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val history = (30L downTo 1L).map { id ->
            WorkoutSession(noon + 9000000000L + id, noon + (id / 2) * 86400000L, "Log $id", emptyList())
        }
        compose.setContent {
            SimpleJimTheme { HistoryScreen(Modifier, history, history.last().id, {}) }
        }
        val date = original.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        compose.onNodeWithText("Saved for $date.").assertIsDisplayed()
        compose.onNodeWithText("View workout").performClick()
        compose.onNodeWithText("Log 1").assertIsDisplayed()
    }
}
