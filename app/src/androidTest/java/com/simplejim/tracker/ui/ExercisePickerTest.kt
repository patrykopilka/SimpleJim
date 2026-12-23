package com.simplejim.tracker.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.ExerciseTemplate
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExercisePickerTest {
    @get:Rule val compose = createComposeRule()

    private val added = mutableListOf<String>()
    private val compared = mutableListOf<String>()

    @Test
    fun wordsMatchAcrossFieldsAndOnlySelectingTheNameAddsAndDismisses() {
        showPicker()
        compose.onNodeWithText("3 of 3 exercises").assertIsDisplayed()
        search(" PRESS   baRbell ")
        compose.onNodeWithText("1 of 3 exercises").assertIsDisplayed()
        compose.onNodeWithText("Sample Row").assertDoesNotExist()
        compose.onNodeWithContentDescription("Compare Sample Press").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Sample Press"), compared)
            assertTrue(added.isEmpty())
        }
        compose.onNodeWithText("Sample Press").performClick()
        compose.onNodeWithText("Add exercise").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("Sample Press"), added) }
    }

    @Test
    fun clearRestoresChoicesAndCloseLeavesTheWorkoutAlone() {
        showPicker()
        search("unlisted")
        compose.onNodeWithText("No matches.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText("3 of 3 exercises").assertIsDisplayed()
        search("row")
        compose.onNodeWithText("Sample Row").assertIsDisplayed()
        compose.onNodeWithText("Compare").assertDoesNotExist()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Add exercise").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(added.isEmpty())
            assertTrue(compared.isEmpty())
        }
    }

    @Test
    fun editingBlockedDuringSaveAndOversizedPasteDoesNotReplaceTheSearch() {
        showPicker(canAdd = false)
        search("Row")
        search("x".repeat(257))
        compose.onNodeWithText("Sample Row").assertIsNotEnabled()
        compose.onNodeWithText("1 of 3 exercises").assertIsDisplayed()
        compose.runOnIdle { assertTrue(added.isEmpty()) }
    }

    @Test
    fun comparisonFilterCanBeClearedWithoutLosingTheSearchOrAddingAnExercise() {
        showPicker()
        compose.onNodeWithText("With standards").performClick()
        compose.onNodeWithText("1 of 3 exercises").assertIsDisplayed()
        compose.onNodeWithContentDescription("Compare Sample Press").assertIsDisplayed()
        search("row")
        compose.onNodeWithText("No matches with standards.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("With standards").performClick()
        compose.onNodeWithText("Sample Row").assertIsDisplayed()
        compose.onNodeWithText("1 of 3 exercises").assertIsDisplayed()
        compose.runOnIdle { assertTrue(added.isEmpty()) }
    }

    @Test
    fun everyExerciseCanBeComparedWithoutAFilterInACompleteCatalog() {
        showPicker(complete = true)
        compose.onNodeWithText("With standards").assertDoesNotExist()
        compose.onNodeWithText("3 of 3 exercises").assertIsDisplayed()
        search("row")
        compose.onNodeWithContentDescription("Compare Sample Row").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Sample Row"), compared)
            assertTrue(added.isEmpty())
        }
    }

    @Test
    fun browseIncludesLoggedExercisesAndSearchTemporarilyIncludesHiddenOnes() {
        val catalog = ExerciseCatalog(
            templates = listOf(
                ExerciseTemplate("Sample Press"),
                ExerciseTemplate("Logged Row"),
                ExerciseTemplate("Hidden Curl", hasStandards = true),
            ),
            browseNames = setOf("Sample Press"),
        )
        compose.setContent {
            SimpleJimTheme {
                BrowseExercisesButton(catalog, true, { added.add(it) }, null, listOf("Logged Row"))
            }
        }
        compose.onNodeWithText("Browse").performClick()
        compose.onNodeWithText("2 of 3 exercises").assertIsDisplayed()
        compose.onNodeWithText("Logged Row").assertIsDisplayed()
        compose.onNodeWithText("Hidden Curl").assertDoesNotExist()
        search("curl")
        compose.onNodeWithContentDescription("Compare Hidden Curl").assertIsDisplayed()
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText("Hidden Curl").assertDoesNotExist()
        compose.onNodeWithText("Show all").performClick()
        compose.onNodeWithText("3 of 3 exercises").assertIsDisplayed()
        compose.onNodeWithText("With standards").performClick()
        compose.onNodeWithText("1 of 3 exercises").assertIsDisplayed()
        compose.onNodeWithText("Hidden Curl").performClick()
        compose.runOnIdle { assertEquals(listOf("Hidden Curl"), added) }
    }

    @Test
    fun browseCanReuseCustomHistoryWithoutAnyPrivateCatalog() {
        compose.setContent {
            SimpleJimTheme {
                BrowseExercisesButton(ExerciseCatalog(), true, { added.add(it) }, null, listOf("Custom Carry"))
            }
        }
        compose.onNodeWithText("Browse").performClick()
        compose.onNodeWithText("Show all").assertDoesNotExist()
        compose.onNodeWithText("Custom Carry").performClick()
        compose.runOnIdle { assertEquals(listOf("Custom Carry"), added) }
    }

    @Test
    fun searchUsesBothNamesAndCompareKeepsTheOriginalWhileAddUsesTheTarget() {
        showPicker(templates = listOf(
            ExerciseTemplate("Shoulder Press", hasStandards = true),
            ExerciseTemplate("Military Press", hasStandards = true, visibleByDefault = false),
        ))
        compose.onNodeWithText("Overhead Press").assertIsDisplayed()
        compose.onNodeWithText("Military Press").assertDoesNotExist()
        search("shoulder")
        compose.onNodeWithText("Overhead Press").assertIsDisplayed()
        compose.onNodeWithContentDescription("Compare Shoulder Press").performClick()
        search("overhead")
        compose.onNodeWithText("2 of 2 exercises").assertIsDisplayed()
        compose.onNodeWithText("Logs as Overhead Press").assertIsDisplayed()
        search("military")
        compose.onNodeWithContentDescription("Compare Military Press").performClick()
        compose.onNodeWithText("Military Press").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Shoulder Press", "Military Press"), compared)
            assertEquals(listOf("Overhead Press"), added)
        }
    }

    private fun showPicker(
        canAdd: Boolean = true,
        complete: Boolean = false,
        templates: List<ExerciseTemplate> = listOf(
            ExerciseTemplate("Sample Press", "Barbell", hasStandards = true),
            ExerciseTemplate("Sample Row", hasStandards = complete),
            ExerciseTemplate("Sample Shoulder Press", "Machine", hasStandards = complete),
        ),
    ) {
        val visible = mutableStateOf(true)
        compose.setContent {
            SimpleJimTheme {
                if (visible.value) {
                    ExercisePicker(
                        templates = templates,
                        canAdd = canAdd,
                        onAdd = { added.add(it) },
                        onCompare = { compared.add(it) },
                        onDismiss = { visible.value = false },
                    )
                }
            }
        }
    }

    private fun search(query: String) {
        val field = compose.onNode(hasSetTextAction() and hasText("Search exercises"))
        field.performTextReplacement(query)
        field.performImeAction()
    }
}
