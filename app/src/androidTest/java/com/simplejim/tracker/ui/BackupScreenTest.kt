package com.simplejim.tracker.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.data.BackupRepository
import com.simplejim.tracker.data.TestFolder
import com.simplejim.tracker.data.WorkoutDatabase
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun fixture(block: TestFolder.(BackupRepository, WorkoutDatabase, BackupViewModel) -> Unit) {
        TestFolder().use { folder ->
            val app = compose.activity.application
            val db = Room.inMemoryDatabaseBuilder(app, WorkoutDatabase::class.java)
                .addCallback(WorkoutDatabase.INITIALIZE).build()
            val store = BackupRepository(folder.device(), db, folder)
            val model = BackupViewModel(app, store)
            try {
                folder.block(store, db, model)
            } finally {
                compose.runOnIdle { model.viewModelScope.cancel() }
                db.close()
            }
        }
    }

    @Test fun moreExplainsPasswordLossAndBlocksRestoreUntilRecoveryAndPendingEditsFinish() = fixture { _, _, model ->
        val ready = mutableStateOf(false)
        val idle = mutableStateOf(false)
        val cardio = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                SimpleJimTheme(darkTheme = true) {
                    MoreButton(model::show)
                    if (model.visible) BackupScreen(model, ready.value, idle.value, cardio.value)
                }
            }
        }
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Backup and restore").performClick()
        compose.onNodeWithText("Choose folder").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { ready.value = true }
        compose.onNodeWithText("Choose folder").assertIsNotEnabled()
        compose.runOnIdle { idle.value = true }
        compose.onNodeWithText("Set password").performScrollTo().assertIsEnabled().performClick()
        compose.onNode(hasText("A forgotten password", substring = true)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { model.chooseFolder(tree) }
        compose.waitUntil(10_000) { !model.busy }
        compose.onNodeWithText("Choose a .simplejim file").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { cardio.value = false }
        compose.onNodeWithText("Choose a .simplejim file").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Backup and restore").assertDoesNotExist()
    }

    @Test fun homeRetryClearsTheWarningAndCancellingThePreviewLeavesTheNewRun() = fixture { store, db, model ->
        runBlocking { store.chooseFolder(tree) }
        val original = files.keys.single()
        revoked = true
        compose.setContent {
            SimpleJimTheme(darkTheme = false) {
                BackupNotice(model, ready = true)
                if (model.visible) BackupScreen(model, ready = true, idle = true, unsavedCardio = false)
            }
        }
        runBlocking { db.cardioDao().insert(CardioEntry("run", 1700000000000, "OUTDOOR_RUN", 1500, 5000, "KILOMETER")) }
        compose.waitUntil(10_000) { model.status.problem != null }
        compose.onNode(hasText("Backup failed", substring = true)).assertIsDisplayed()
        revoked = false
        compose.onNodeWithText("Retry").performClick()
        compose.waitUntil(10_000) { !model.busy && model.status.problem == null }
        compose.runOnIdle { model.open(original) }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Replace my data").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasText("Cardio entries · 0", substring = true)).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Cardio entries · 1", substring = true)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Replace my data").assertDoesNotExist()
        compose.onNodeWithText("Close").performClick()
        compose.onNode(hasText("Backup failed", substring = true)).assertDoesNotExist()
        assertEquals(1, runBlocking { db.cardioDao().entries().size })
        assertEquals(2, files.size)
    }
}
