package com.simplejim.tracker.standards

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StrengthComparisonDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun switchingSexUsesItsPublishedRowAndChangingUnitsClearsTheMeasurement() {
        show(
            StandardRow("M", "lb", "overall", null, listOf(10.0, 20.0, 30.0, 40.0, 50.0)),
            StandardRow("F", "lb", "overall", null, listOf(5.0, 10.0, 15.0, 20.0, 25.0)),
            StandardRow("F", "kg", "overall", null, listOf(2.5, 7.5, 12.5, 17.5, 22.5)),
        )
        compose.onNodeWithText("kg").assertDoesNotExist()
        enter("1RM (lb)", "20")
        visible("Meets the Novice threshold")
        click("Female")
        visible("Meets the Advanced threshold")
        click("kg")
        val field = compose.onNode(hasSetTextAction() and hasText("1RM (kg)"))
        assertEquals("", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        enter("1RM (kg)", "12,5")
        visible("Meets the Intermediate threshold")
    }

    @Test
    fun onlyAnExplicitPublishedWeightOrAgeCanSetTheBand() {
        show(
            StandardRow("F", "reps", "overall", null, listOf(1.0, 5.0, 7.0, 9.0, 11.0)),
            StandardRow("F", "reps", "bodyweight", 120.0, listOf(1.0, 6.0, 8.0, 10.0, 12.0)),
            StandardRow("F", "reps", "bodyweight", 140.0, listOf(1.0, 3.0, 5.0, 7.0, 9.0)),
            StandardRow("F", "reps", "age", null, listOf(1.0, 2.0, 3.0, 4.0, 5.0)),
            StandardRow("F", "reps", "age", 25.0, listOf(1.0, 2.0, 3.0, 5.0, 7.0)),
        )
        enter("Reps", "5")
        visible("Meets the Novice threshold")
        click("Bodyweight")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Beginner").assertDoesNotExist()
        click("Select bodyweight (lb)")
        compose.onNodeWithText("120 lb").assertIsDisplayed()
        compose.onNodeWithText("130 lb").assertDoesNotExist()
        compose.onNodeWithText("140 lb").performClick()
        visible("Meets the Intermediate threshold")
        click("Age")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Beginner").assertDoesNotExist()
        click("Select age (years)")
        compose.onNodeWithText("25 years").performClick()
        visible("Meets the Advanced threshold")
    }

    @Test
    fun emptyRowsOfferNoMeasurementOrRating() {
        show()
        visible("No standards are available for this exercise.")
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Beginner").assertDoesNotExist()
    }

    private fun show(vararg rows: StandardRow) {
        compose.setContent {
            SimpleJimTheme {
                StrengthComparisonDialog("Sample lift", source = rows.toList(), onDismiss = {})
            }
        }
    }

    private fun enter(label: String, value: String) {
        compose.onNode(hasSetTextAction() and hasText(label))
            .performScrollTo().performTextReplacement(value).performImeAction()
    }

    private fun click(label: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun visible(label: String) {
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
    }
}
