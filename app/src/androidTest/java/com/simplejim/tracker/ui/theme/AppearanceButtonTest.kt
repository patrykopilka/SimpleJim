package com.simplejim.tracker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.simplejim.tracker.data.AppSettingsStore
import com.simplejim.tracker.data.isolatedStorage
import java.util.UUID
import kotlinx.coroutines.runBlocking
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

    private fun fixture(block: suspend (AppSettingsStore) -> Unit) = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "appearance-test-" + UUID.randomUUID()
        val db = isolatedStorage(context, name)
        try {
            db.settings.reload()
            block(db.settings)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun unknownDesignFallsBackToKiloAndEverySelectionPersistsIndependentlyOfMode() = fixture { settings ->
        settings.saveDesign("unknown")
        settings.saveTheme("dark")
        settings.reload()
        assertEquals(Design.Kilo, settings.values.value.design)
        compose.setContent {
            val selected by settings.values.collectAsState()
            SimpleJimTheme(darkTheme = selected.appearance.isDark(false), design = selected.design) {
                AppearanceButton(selected.appearance, { settings.saveDesign(it.key) }, { settings.saveTheme(it.key) })
            }
        }
        for (design in Design.entries) {
            compose.onNodeWithContentDescription("Appearance").performClick()
            compose.onNodeWithText("Dark").assertIsSelected()
            compose.onNodeWithText(settings.values.value.design.label).performScrollTo().assertIsSelected()
            compose.onNodeWithText(design.label).performScrollTo().performClick()
            compose.onNodeWithText("Appearance").assertDoesNotExist()
            settings.reload()
            assertEquals(design, settings.values.value.design)
            assertEquals(Appearance.Dark, settings.values.value.appearance)
        }
    }

    @Test
    fun newAndModeOnlyInstallsUseKiloAndExplicitOriginalSurvivesModeChanges() = fixture { settings ->
        assertEquals(Appearance.System, settings.values.value.appearance)
        assertEquals(Design.Kilo, settings.values.value.design)
        // Before design selection existed, only the mode was stored.
        settings.saveTheme("light")
        settings.reload()
        assertEquals(Appearance.Light, settings.values.value.appearance)
        assertEquals(Design.Kilo, settings.values.value.design)
        settings.saveDesign(Design.Classic.key)
        for (mode in listOf(Appearance.Dark, Appearance.Light, Appearance.System)) {
            settings.saveTheme(mode.key)
            settings.reload()
            assertEquals(mode, settings.values.value.appearance)
            assertEquals(Design.Classic, settings.values.value.design)
        }
        settings.saveTheme("unknown")
        settings.reload()
        assertEquals(Appearance.System, settings.values.value.appearance)
        assertEquals(Design.Classic, settings.values.value.design)
    }
}
