package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StrengthRangeSelectorTest {
    @get:Rule val compose = createComposeRule()

    private val selected = mutableStateOf<StrengthRange?>(null)

    @Test
    fun eachShortcutSelectsItsRangeAndNowClearsTheComparison() {
        compose.setContent {
            SimpleJimTheme(darkTheme = false) {
                StrengthRangeSelector(selected.value) { selected.value = it }
            }
        }
        var previous = "Current only"
        compose.onNodeWithContentDescription(previous).assertIsSelected()
        fun choose(description: String, text: String, range: StrengthRange?) {
            val option = compose.onNodeWithContentDescription(description)
            option.performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertTextEquals(text)
            option.performClick().assertIsSelected()
            compose.onNodeWithContentDescription(previous).assertIsNotSelected()
            compose.runOnIdle { assertEquals(range, selected.value) }
            previous = description
        }
        choose("1 month ago", "1M", StrengthRange.ONE_MONTH)
        choose("3 months ago", "3M", StrengthRange.THREE_MONTHS)
        choose("6 months ago", "6M", StrengthRange.SIX_MONTHS)
        choose("1 year ago", "1Y", StrengthRange.ONE_YEAR)
        choose("5 years ago", "5Y", StrengthRange.FIVE_YEARS)
        choose("All time", "All", StrengthRange.ALL_TIME)
        choose("Current only", "Now", null)
    }

    @Test
    fun compactDarkSelectorRevealsRestoredAndChangedSelectionsAtLargeFontScale() {
        selected.value = StrengthRange.ALL_TIME
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.8f)) {
                SimpleJimTheme(darkTheme = true) {
                    Box(Modifier.width(240.dp)) {
                        StrengthRangeSelector(selected.value) { selected.value = it }
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("All time").assertIsDisplayed().assertIsSelected()
        compose.runOnIdle { selected.value = null }
        compose.onNodeWithContentDescription("Current only").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithContentDescription("5 years ago").performScrollTo().assertIsDisplayed()
            .performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(StrengthRange.FIVE_YEARS, selected.value) }
    }
}
