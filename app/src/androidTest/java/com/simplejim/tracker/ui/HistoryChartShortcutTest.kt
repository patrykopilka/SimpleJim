package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.data.WorkoutSessionEntity
import com.simplejim.tracker.data.toDomainModel
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryChartShortcutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun eachReadableExerciseOpensItsOwnChartAndThePickerIsStillAvailable() {
        val workout = WorkoutSessionEntity(
            1, 100, "",
            """[
                {"name":"My Row","sets":[{"weight":50,"reps":8}]},
                {"name":"Bad set","sets":[{"reps":4}]},
                {"name":"Pull Ups","sets":[{"weight":0,"reps":6}]}
            ]""",
        ).toDomainModel()
        val selections = mutableListOf<String?>()
        compose.setContent {
            SimpleJimTheme {
                HistoryScreen(Modifier.width(320.dp), listOf(workout), null, { selections.add(it) })
            }
        }
        compose.onNodeWithContentDescription("View My Row chart").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("View Pull Ups chart").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("View Bad set chart").assertDoesNotExist()
        compose.onNodeWithText("Strength history").performClick()
        compose.runOnIdle { assertEquals(listOf("My Row", "Pull Ups", null), selections) }
    }
}
