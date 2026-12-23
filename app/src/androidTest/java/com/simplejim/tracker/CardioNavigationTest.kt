package com.simplejim.tracker

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardioNavigationTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun strengthBackAndCardioKeepSeparateEditorsAcrossTabChanges() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            selectTab("Track")
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodes(hasText("Quick add")).fetchSemanticsNodes().isNotEmpty()
            }
            // Track autosaves, so observe its existing input without editing it.
            val before = firstSet()
            selectTab("History")
            val strength = hasText("Strength history") and hasClickAction()
            val back = hasText("Back to workout history") and hasClickAction()
            compose.onNode(strength).performClick()
            compose.onNode(back).assertIsDisplayed()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNode(strength).assertIsDisplayed().performClick()
            compose.onNode(back).performClick()
            compose.onNode(strength).assertIsDisplayed()

            selectTab("Cardio")
            for (label in listOf("Treadmill", "Stair machine", "Outdoor run", "Outdoor walk")) {
                compose.onNode(hasText(label) and hasClickAction()).assertIsDisplayed()
            }
            // Cardio drafts are in memory only. Never tap either save button.
            compose.onNode(hasText("Outdoor run") and hasClickAction()).performClick()
            val duration = hasSetTextAction() and hasText("Duration")
            compose.onNode(duration).performTextReplacement("23:45")
            selectTab("Track")
            assertEquals(before, firstSet())
            selectTab("Cardio")
            compose.onNode(duration).assert(hasText("23:45"))
            selectTab("Track")
        }
    }

    private fun selectTab(label: String) {
        compose.onNode(hasText(label) and isSelectable()).performClick().assertIsSelected()
    }

    private fun firstSet(): List<String> = listOf("weight in pounds", "reps").map { field ->
        val input = hasContentDescription("Exercise 1, set 1, $field") and hasSetTextAction()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(input)
        compose.onNode(input).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
    }
}
