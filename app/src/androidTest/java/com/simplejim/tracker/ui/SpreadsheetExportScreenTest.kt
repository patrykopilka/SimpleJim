package com.simplejim.tracker.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.data.SpreadsheetResult
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpreadsheetExportScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val ready = mutableStateOf(true)
    private val idle = mutableStateOf(true)
    private val picker = Picker()
    private val tree = Uri.parse("content://test/tree/exports")
    private val writes = mutableListOf<Uri>()
    private lateinit var model: SpreadsheetExportViewModel

    private fun open(large: Boolean = false, export: suspend () -> SpreadsheetResult): StateRestorationTester {
        model = SpreadsheetExportViewModel(compose.activity.application) {
            writes.add(it)
            export()
        }
        val restore = StateRestorationTester(compose)
        restore.setContent {
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides picker,
                LocalDensity provides Density(LocalDensity.current.density, if (large) 1.5f else 1f),
            ) {
                SimpleJimTheme(darkTheme = large) {
                    MoreButton({ error("Opened backup instead of export") }, model::show)
                    if (model.visible) SpreadsheetExportScreen(model, ready.value, idle.value)
                }
            }
        }
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Export spreadsheets").performClick()
        return restore
    }

    @After fun cancelScope() {
        if (::model.isInitialized) compose.runOnIdle { model.viewModelScope.cancel() }
    }

    private fun choose() = compose.onNodeWithText("Choose folder and export").performScrollTo()
    private fun checkMessage(text: String) =
        compose.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()

    @Test fun explainsPrivacyAndWaitsForRecoveryAndPendingSavesEvenOnPickerReturn() {
        ready.value = false
        idle.value = false
        open(large = true) { error("Unexpected export") }
        checkMessage("Finish recovery on Home")
        choose().assertIsNotEnabled()
        compose.runOnIdle { ready.value = true }
        choose().assertIsNotEnabled()
        compose.runOnIdle { idle.value = true }
        checkMessage("Profile weight has no measurement date")
        checkMessage("CSV files are plain text, even if your backups are encrypted")
        assertEquals(0, picker.launches)
        choose().assertIsEnabled().performClick()
        compose.runOnIdle { idle.value = false }
        compose.runOnIdle { picker.finish(tree) }
        choose().assertIsNotEnabled()
        compose.runOnIdle { idle.value = true }
        choose().performClick()
        compose.runOnIdle { picker.finish(null) }
        checkMessage("Export cancelled")
        assertTrue(writes.isEmpty())
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Export spreadsheets").assertDoesNotExist()
    }

    @Test fun pickerFailureAndWriteFailureAllowRetryWithAFreshFolder() {
        open {
            if (writes.size == 1) throw SecurityException("Folder access lost")
            SpreadsheetResult("second", 0, 0, 1, 0, 0, false)
        }
        picker.unavailable = true
        choose().performClick()
        checkMessage("Couldn’t open the folder picker")
        picker.unavailable = false
        choose().performClick()
        compose.runOnIdle { picker.finish(tree) }
        checkMessage("may contain incomplete files")
        compose.onNodeWithText("Saved three CSV files", substring = true).assertDoesNotExist()
        choose().performClick()
        val second = Uri.parse("content://test/tree/another")
        compose.runOnIdle { picker.finish(second) }
        checkMessage("Saved three CSV files in second")
        checkMessage("bodyweight.csv · 1")
        compose.onNodeWithText("Incomplete", substring = true).assertDoesNotExist()
        assertEquals(listOf(tree, second), writes)
    }

    @Test fun restorationKeepsOnePickerAndOneWriteAndReportsRowsAndIncompleteRecords() {
        val result = CompletableDeferred<SpreadsheetResult>()
        val restore = open { result.await() }
        choose().performClick()
        restore.emulateSavedInstanceStateRestore()
        choose().assertIsNotEnabled()
        compose.runOnIdle { picker.finish(tree) }
        checkMessage("Saving and checking")
        compose.onNodeWithText("Close").assertIsNotEnabled()
        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle { result.complete(SpreadsheetResult("test-folder", 13, 2, 0, 3, 1, true)) }
        checkMessage("Saved three CSV files in test-folder")
        checkMessage("sets.csv · 13\ncardio.csv · 2\nbodyweight.csv · 0")
        checkMessage("Incomplete strength workouts · 3\nIncomplete cardio entries · 1")
        checkMessage("bodyweight file contains only column headings")
        assertEquals(1, picker.launches)
        assertEquals(listOf(tree), writes)
    }

    private class Picker : ActivityResultRegistry(), ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry get() = this
        var unavailable = false
        var launches = 0
        private var code = 0

        override fun <I, O> onLaunch(
            requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
        ) {
            assertEquals(ActivityResultContracts.OpenDocumentTree::class.java, contract.javaClass)
            assertNull(input)
            if (unavailable) throw SecurityException()
            launches++
            code = requestCode
        }

        fun finish(tree: Uri?) {
            val result = if (tree == null) Activity.RESULT_CANCELED else Activity.RESULT_OK
            assertTrue(dispatchResult(code, result, Intent().setData(tree)))
        }
    }
}
