package com.simplejim.tracker.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LifterProfileDialogTest {
    @get:Rule val compose = createComposeRule()
    private val existing = LifterProfile("M", 32, BigDecimal("175.125"), "lb")
    private var saved: LifterProfile? = null
    private var removed = 0
    private var cancelled = 0

    @Test
    fun validAgeAndWeightRequiredBeforeSavingTheSelectedSexAndUnit() {
        show()
        compose.onNodeWithText("Female").assertIsSelected()
        compose.onNodeWithText("Remove profile").assertDoesNotExist()
        compose.onNodeWithText("Save profile").assertIsNotEnabled()
        click("Male")
        click("kg")
        enter("Age (years)", "34.5")
        enter("Bodyweight (kg)", "-55")
        compose.onNodeWithText("Use a whole number", substring = true).assertExists()
        compose.onNodeWithText("Enter a positive weight", substring = true).assertExists()
        compose.onNodeWithText("Save profile").assertIsNotEnabled()
        enter("Age (years)", "34")
        field("Age (years)").performImeAction()
        enter("Bodyweight (kg)", "0")
        compose.onNodeWithText("Save profile").assertIsNotEnabled()
        enter("Bodyweight (kg)", "78,5")
        field("Bodyweight (kg)").performImeAction()
        compose.runOnIdle { assertNull(saved) }
        click("Save profile")
        compose.runOnIdle { assertEquals(LifterProfile("M", 34, BigDecimal("78.5"), "kg"), saved) }
    }

    @Test
    fun conversionUsesLastEntryAcrossRestorationAndEditsRatherThanRoundedDisplays() {
        val restore = show(existing)
        compose.onNodeWithText("Male").assertIsSelected()
        fieldIs("Age (years)", "32")
        click("kg")
        fieldIs("Bodyweight (kg)", "79.435")
        restore.emulateSavedInstanceStateRestore()
        click("lb")
        fieldIs("Bodyweight (lb)", "175.125")
        click("kg")
        enter("Bodyweight (kg)", "72.125")
        click("lb")
        fieldIs("Bodyweight (lb)", "159.008")
        click("kg")
        fieldIs("Bodyweight (kg)", "72.125")
        click("Save profile")
        compose.runOnIdle { assertEquals(existing.copy(weight = BigDecimal("72.125"), weightUnit = "kg"), saved) }
    }

    @Test
    fun unavailableComparisonsAreExplainedAndCancellingDiscardsTheDraft() {
        show(existing.copy(age = 92, weight = BigDecimal("100")), large = true)
        compose.onNodeWithText("use 55 kg", substring = true).performScrollTo().assertIsDisplayed()
        click("Female")
        compose.onNodeWithText("age 77 factor", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("use 55 kg", substring = true).assertDoesNotExist()
        enter("Age (years)", "17")
        compose.onNodeWithText("Under 18", substring = true).performScrollTo().assertIsDisplayed()
        enter("Age (years)", "32")
        enter("Bodyweight (lb)", "400")
        field("Bodyweight (lb)").performImeAction()
        compose.onNodeWithText("use 135 kg", substring = true).performScrollTo().assertIsDisplayed()
        click("Cancel")
        compose.onNodeWithText("Lifter profile").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, cancelled)
            assertNull(saved)
            assertEquals(0, removed)
        }
    }

    @Test
    fun removingRequiresConfirmationAndKeepingRetainsTheDraft() {
        show(existing)
        enter("Age (years)", "44")
        click("Remove profile")
        compose.onNodeWithText("Keep profile").performClick()
        fieldIs("Age (years)", "44")
        compose.runOnIdle { assertEquals(0, removed) }
        click("Remove profile")
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Lifter profile").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, removed)
            assertNull(saved)
            assertEquals(0, cancelled)
        }
    }

    private fun show(current: LifterProfile? = null, large: Boolean = false): StateRestorationTester {
        val visible = mutableStateOf(true)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (large) Density(density.density, 1.5f) else density) {
                SimpleJimTheme(darkTheme = large) {
                    if (visible.value) {
                        LifterProfileDialog(
                            current = current,
                            referenceSex = "F",
                            onSave = { saved = it; visible.value = false },
                            onRemove = { removed++; visible.value = false },
                            onDismiss = { cancelled++; visible.value = false },
                        )
                    }
                }
            }
        }
        return restoration
    }

    private fun click(label: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    private fun enter(label: String, text: String) {
        field(label).performScrollTo().performTextReplacement(text)
    }

    private fun fieldIs(label: String, expected: String) {
        assertEquals(expected, field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }
}
