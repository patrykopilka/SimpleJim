package com.simplejim.tracker.ui.theme

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.SimpleJimTab
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppTabsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun fiveTabsFitCompactScreensAndStayReachableWithLargeText() {
        val selected = mutableStateOf(SimpleJimTab.Home)
        val scale = mutableStateOf(1f)
        val theme = mutableStateOf(Design.Kilo)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale.value)) {
                SimpleJimTheme(design = theme.value) {
                    AppTabs(selected.value, { selected.value = it }, Modifier.width(320.dp))
                }
            }
        }
        val labels = listOf("Home", "Athlete", "Track", "History", "Cardio")
        assertEquals(labels, SimpleJimTab.entries.map { it.name })
        for (design in Design.entries) {
            compose.runOnIdle { theme.value = design }
            for (label in labels) {
                compose.onNodeWithText(label).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            }
        }
        compose.runOnIdle { scale.value = 1.8f }
        compose.onNodeWithText("Athlete").performClick().assertIsSelected()
        compose.runOnIdle { selected.value = SimpleJimTab.Cardio }
        compose.onNodeWithText("Cardio").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("Home").performScrollTo().performClick().assertIsSelected()
    }
}
