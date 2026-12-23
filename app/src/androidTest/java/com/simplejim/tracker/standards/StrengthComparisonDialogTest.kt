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
import java.math.BigDecimal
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

    @Test
    fun switchingBodyweightUnitsRequiresASeparateSelectionButKeepsRepInput() {
        show(
            StandardRow("M", "reps", "bodyweight", 110.0, listOf(null, null, 4.0, 7.0, 10.0)),
            StandardRow("M", "reps", "bodyweight", 110.0, List(5) { null }, bodyweightUnit = "kg"),
        )
        click("Select bodyweight (lb)")
        compose.onNodeWithText("110 lb").performClick()
        enter("Reps", "4")
        visible("Meets the Intermediate threshold")
        click("Bodyweight in kg")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        click("Select bodyweight (kg)")
        compose.onNodeWithText("110 kg").performClick()
        visible("All thresholds are below one rep. No distinct level is available.")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
    }

    @Test
    fun enteringAnAgeUsesItsOwnThresholdsEvenWhenCloseToOverall() {
        show(
            StandardRow("M", "kg", "overall", null, listOf(16.0, 23.0, 40.0, 43.0, 50.0)),
            StandardRow("M", "kg", "age", 30.0, listOf(15.0, 23.0, 40.0, 43.0, 50.0)),
        )
        enter("1RM (kg)", "15")
        visible("Below the Beginner threshold")
        click("Age")
        click("Select age (years)")
        compose.onNodeWithText("30 years").performClick()
        visible("Meets the Beginner threshold")
        click("Overall")
        visible("Below the Beginner threshold")
    }

    @Test
    fun signedWeightAndRepsNeverShareAnInputOrAThreshold() {
        show(
            StandardRow("M", "reps", "overall", null, listOf(null, 5.0, 10.0, 15.0, 20.0)),
            StandardRow("M", "load-kg", "overall", null, listOf(-10.0, -2.0, 0.0, 5.0, 12.0)),
        )
        enter("Reps", "5")
        visible("Meets the Novice threshold")
        click("1RM kg")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        enter("1RM load adjustment (kg)", "-10")
        visible("Meets the Beginner threshold")
        enter("1RM load adjustment (kg)", "0")
        visible("Meets the Intermediate threshold")
        enter("1RM load adjustment (kg)", "+5")
        visible("Meets the Advanced threshold")
        visible("+5 kg")
        click("reps")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
    }

    @Test
    fun ratioUsesThePublishedCohortAndClearsBothInputsOnUnitChange() {
        show(
            StandardRow("M", "kg", "overall", null, listOf(10.0, 20.0, 30.0, 40.0, 50.0)),
            StandardRow("M", "ratio", "overall", null, listOf(0.0, 0.25, 0.5, 0.75, 1.0)),
            StandardRow("F", "ratio", "overall", null, listOf(0.0, 0.1, 0.25, 0.5, 0.75)),
            load = LoadConvention.DUMBBELL,
        )
        enter("1RM per dumbbell (kg)", "50")
        click("Ratio")
        visible("1.00× bodyweight")
        val load = "1RM per dumbbell (kg or lb)"
        val weight = "Bodyweight (same unit)"
        enter(load, "20")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        enter(weight, "0")
        visible("Enter a number above zero.")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        enter(weight, "80")
        visible("Load 0.25× bodyweight")
        visible("Meets the Novice threshold")
        click("Female")
        visible("Meets the Intermediate threshold")
        click("Male")
        click("kg")
        compose.onNodeWithText(weight).assertDoesNotExist()
        click("Ratio")
        for (label in listOf(load, weight)) {
            val field = compose.onNode(hasSetTextAction() and hasText(label))
            assertEquals("", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        }
    }

    @Test
    fun savedEstimateUsesSelectedReferenceAndFullPrecisionUntilEdited() {
        show(
            StandardRow("M", "lb", "overall", null, listOf(50.0, 120.0, 130.0, 140.0, 150.0)),
            StandardRow("F", "lb", "overall", null, listOf(40.0, 70.0, 100.0, 116.667, 130.0)),
            // This boundary falls between the shortened text and the original estimate.
            StandardRow("F", "lb", "age", 30.0, listOf(35.0, 60.0, 95.0, 116.6665, 125.0)),
            saved = LiftRating(
                "Sample lift", "Overhead Press", 100L, 100.0, 5, "lb", BigDecimal("116.6666666666666667"), 3,
            ),
            referenceSex = "F",
        )
        val source = "Estimated 1RM · Overhead Press · 100 lb × 5"
        visible(source)
        fieldIs("1RM (lb)", "116.666")
        visible("Meets the Intermediate threshold")
        enter("1RM (lb)", "116.667")
        visible("Manual comparison")
        compose.onNodeWithText(source).assertDoesNotExist()
        visible("Meets the Advanced threshold")
        enter("1RM (lb)", "")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        click("Use saved set")
        visible(source)
        visible("Meets the Intermediate threshold")
        click("Age")
        click("Select age (years)")
        compose.onNodeWithText("30 years").performClick()
        visible("Meets the Advanced threshold")
    }

    @Test
    fun savedSingleConvertsExactlyAndRatioKeepsBodyweightInPounds() {
        show(
            StandardRow("M", "lb", "overall", null, listOf(50.0, 75.0, 100.0, 120.0, 150.0)),
            StandardRow("M", "kg", "overall", null, listOf(20.0, 35.0, 45.36, 55.0, 65.0)),
            StandardRow("M", "ratio", "overall", null, listOf(0.1, 0.25, 0.5, 0.75, 1.0)),
            saved = LiftRating("Sample lift", "Sample lift", 100L, 100.0, 1, "lb", BigDecimal("100"), 3),
        )
        visible("Logged single · Sample lift · 100 lb × 1")
        visible("Meets the Intermediate threshold")
        click("kg")
        fieldIs("1RM (kg)", "45.359237")
        visible("Meets the Novice threshold")
        click("Ratio")
        fieldIs("1RM (lb)", "100")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        enter("Bodyweight (lb)", "200")
        visible("Meets the Intermediate threshold")
    }

    @Test
    fun savedAddedLoadOpensOnItsOwnUnitAndNeverBecomesARepCount() {
        show(
            StandardRow("M", "reps", "overall", null, listOf(1.0, 5.0, 10.0, 15.0, 20.0)),
            StandardRow("M", "load-lb", "overall", null, listOf(-20.0, 0.0, 20.0, 40.0, 60.0)),
            StandardRow("M", "load-kg", "overall", null, listOf(-10.0, 0.0, 10.0, 20.0, 30.0)),
            saved = LiftRating("Sample lift", "Sample lift", 100L, 20.0, 1, "load-lb", BigDecimal("20"), 3),
        )
        fieldIs("1RM load adjustment (lb)", "20")
        visible("Meets the Intermediate threshold")
        click("1RM kg")
        fieldIs("1RM load adjustment (kg)", "9.0718474")
        visible("Meets the Novice threshold")
        click("reps")
        fieldIs("Reps", "")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
        click("Use saved set")
        fieldIs("1RM load adjustment (lb)", "20")
    }

    @Test
    fun savedRepsDoNotPrefillAnAddedLoad() {
        show(
            StandardRow("M", "reps", "overall", null, listOf(1.0, 5.0, 10.0, 15.0, 20.0)),
            StandardRow("M", "load-lb", "overall", null, listOf(-20.0, 0.0, 20.0, 40.0, 60.0)),
            saved = LiftRating("Sample lift", "Sample lift", 100L, 0.0, 10, "reps", BigDecimal.TEN, 3),
        )
        visible("Logged reps · Sample lift · 0 lb × 10")
        fieldIs("Reps", "10")
        visible("Meets the Intermediate threshold")
        click("1RM lb")
        fieldIs("1RM load adjustment (lb)", "")
        compose.onNodeWithText("Meets the", substring = true).assertDoesNotExist()
    }

    private fun show(
        vararg rows: StandardRow,
        load: LoadConvention = LoadConvention.TOTAL,
        saved: LiftRating? = null,
        referenceSex: String = "M",
    ) {
        compose.setContent {
            SimpleJimTheme {
                StrengthComparisonDialog("Sample lift", rows.toList(), load, saved, referenceSex) {}
            }
        }
    }

    private fun fieldIs(label: String, expected: String) {
        val field = compose.onNode(hasSetTextAction() and hasText(label))
        assertEquals(expected, field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    private fun enter(label: String, value: String) {
        val field = compose.onNode(hasSetTextAction() and hasText(label))
        field.performScrollTo().performTextReplacement(value)
        field.performImeAction()
    }

    private fun click(label: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun visible(label: String) {
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
    }
}
