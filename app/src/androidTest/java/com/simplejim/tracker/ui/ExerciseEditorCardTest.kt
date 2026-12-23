package com.simplejim.tracker.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.text.input.ImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.ui.theme.Design
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExerciseEditorCardTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun nextFromRepsMovesToTheNextIdenticalSetAndOnlyTheLastHasDone() {
        checkKeyboardOrder(Design.Classic)
    }

    @Test
    fun compactEditorKeepsTheSameNextAndDoneActions() {
        checkKeyboardOrder(Design.Wizard)
    }

    private fun checkKeyboardOrder(design: Design) {
        compose.setContent {
            SimpleJimTheme(design = design) {
                ExerciseEditorCard(
                    index = 1,
                    exercise = DraftExercise(2, "Squat", List(2) { DraftSet("95", "8", id = "sample-$it") }),
                    canRemoveExercise = true,
                    onNameChange = {},
                    onWeightChange = { _, _ -> },
                    onRepsChange = { _, _ -> },
                    onAddSet = {},
                    onCopyLastSet = {},
                    onRemoveLastSet = {},
                    onRemoveExercise = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Exercise 2, set 1, reps")
            .assert(hasSetTextAction() and hasText("8") and hasImeAction(ImeAction.Next))
            .performClick()
            .performImeAction()
        compose.onNodeWithContentDescription("Exercise 2, set 2, weight in pounds")
            .assertIsFocused()
            .assert(hasText("95"))
            .performImeAction()
        compose.onNodeWithContentDescription("Exercise 2, set 2, reps")
            .assertIsFocused()
            .assert(hasImeAction(ImeAction.Done))
    }
}
