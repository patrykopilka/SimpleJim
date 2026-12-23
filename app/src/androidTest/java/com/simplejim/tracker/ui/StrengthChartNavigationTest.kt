package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.strength.EnteredLoad
import com.simplejim.tracker.strength.LoadUnit
import com.simplejim.tracker.strength.SavedStrengthSet
import com.simplejim.tracker.strength.calculateStrengthHistory
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StrengthChartNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun olderAndNewerShowDatesAtBothEndsOfTheTrend() {
        val days = (1..13).map { day ->
            LocalDate.of(2024, 1, day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        val history = calculateStrengthHistory(days.mapIndexed { index, timestamp ->
            SavedStrengthSet(index + 1L, timestamp, "Squat", EnteredLoad(90.0, LoadUnit.Pounds), 6)
        }).getValue("squat")
        compose.setContent {
            SimpleJimTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { StrengthChartBrowser(history) }
            }
        }

        val format = DateFormat.getDateInstance(DateFormat.MEDIUM)
        fun date(day: Int) = format.format(Date(days[day - 1]))
        compose.onNodeWithText("Sessions 2 to 13 of 13").assertIsDisplayed()
        compose.onNodeWithText("${date(2)} – ${date(13)}").assertIsDisplayed()
        compose.onNodeWithText("Newer").assertIsNotEnabled()
        compose.onNodeWithText("Older").assertIsEnabled().performClick()
        compose.onNodeWithText("Sessions 1 to 2 of 13").assertIsDisplayed()
        compose.onNodeWithText("${date(1)} – ${date(2)}").assertIsDisplayed()
        compose.onNodeWithText("Older").assertIsNotEnabled()
        compose.onNodeWithText("Newer").assertIsEnabled().performClick()
        compose.onNodeWithText("Sessions 2 to 13 of 13").assertIsDisplayed()
    }
}
