package com.simplejim.tracker.ui.theme

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppearanceButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun kiloIsTheDefaultAndFollowsTheSelectedMode() {
        val selection = mutableStateOf(Appearance.System)
        val deviceDark = mutableStateOf(false)
        var background = Color.Unspecified
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                SimpleJimTheme(darkTheme = selection.value.isDark(deviceDark.value)) {
                    val color = MaterialTheme.colorScheme.background
                    SideEffect { background = color }
                    AppearanceButton(selection.value, onDesignChange = {}) { selection.value = it }
                }
            }
        }
        fun open(selected: String) {
            compose.onNodeWithContentDescription("Appearance").assertIsDisplayed().performClick()
            compose.onNodeWithText(selected).performScrollTo().assertIsSelected()
        }
        fun choose(option: String) {
            compose.onNodeWithText(option).performScrollTo().performClick()
            compose.onNodeWithText("Appearance").assertDoesNotExist()
        }
        open("Follow system")
        compose.onNodeWithText("Kilo").performScrollTo().assertIsSelected()
        choose("Dark")
        compose.runOnIdle { assertEquals(Design.Kilo.colors(dark = true).background, background) }
        open("Dark")
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        compose.onNodeWithText("Appearance").assertDoesNotExist()
        compose.runOnIdle { assertEquals(Appearance.Dark, selection.value) }
        open("Dark")
        choose("Light")
        compose.runOnIdle { deviceDark.value = true }
        compose.runOnIdle { assertEquals(Design.Kilo.colors(dark = false).background, background) }
        open("Light")
        choose("Follow system")
        compose.runOnIdle { assertEquals(Design.Kilo.colors(dark = true).background, background) }
    }

    @Test
    fun unknownDesignFallsBackToKiloAndEverySelectionPersistsIndependentlyOfMode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "appearance-test-" + UUID.randomUUID()
        val preferences = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        try {
            preferences.edit().putString("design", "unknown").putString("theme", "dark").apply()
            val settings = AppearanceSettings(preferences)
            assertEquals(Design.Kilo, settings.design)
            compose.setContent {
                SimpleJimTheme(darkTheme = settings.current.isDark(false), design = settings.design) {
                    AppearanceButton(settings.current, settings::selectDesign, settings::select)
                }
            }
            for (design in Design.entries) {
                compose.onNodeWithContentDescription("Appearance").performClick()
                compose.onNodeWithText("Dark").assertIsSelected()
                compose.onNodeWithText(settings.design.label).performScrollTo().assertIsSelected()
                compose.onNodeWithText(design.label).performScrollTo().performClick()
                compose.onNodeWithText("Appearance").assertDoesNotExist()
                val reloaded = AppearanceSettings(preferences)
                assertEquals(design, reloaded.design)
                assertEquals(Appearance.Dark, reloaded.current)
            }
        } finally {
            context.deleteSharedPreferences(file)
        }
    }

    @Test
    fun newAndModeOnlyInstallsUseKiloAndExplicitOriginalSurvivesModeChanges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "appearance-test-" + UUID.randomUUID()
        val preferences = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        try {
            val fresh = AppearanceSettings(preferences)
            assertEquals(Appearance.System, fresh.current)
            assertEquals(Design.Kilo, fresh.design)
            // Before design selection existed, only the mode was stored.
            preferences.edit().putString("theme", "light").apply()
            val upgraded = AppearanceSettings(preferences)
            assertEquals(Appearance.Light, upgraded.current)
            assertEquals(Design.Kilo, upgraded.design)
            upgraded.selectDesign(Design.Classic)
            for (mode in listOf(Appearance.Dark, Appearance.Light, Appearance.System)) {
                AppearanceSettings(preferences).select(mode)
                val reloaded = AppearanceSettings(preferences)
                assertEquals(mode, reloaded.current)
                assertEquals(Design.Classic, reloaded.design)
            }
            preferences.edit().putString("theme", "unknown").apply()
            assertEquals(Appearance.System, AppearanceSettings(preferences).current)
            assertEquals(Design.Classic, AppearanceSettings(preferences).design)
        } finally {
            context.deleteSharedPreferences(file)
        }
    }
}
