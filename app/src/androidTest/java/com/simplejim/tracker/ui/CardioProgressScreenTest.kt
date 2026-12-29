package com.simplejim.tracker.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.data.CardioDao
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardioProgressScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun chartFollowsTappedActivityAndBothBackActionsPreserveDraftAndScroll() {
        val dao = object : CardioDao {
            override suspend fun entries() = (10L downTo 1L).map {
                val kind = if (it == 3L) "OUTDOOR_RUN" else "OUTDOOR_WALK"
                CardioEntryEntity("entry-$it", it, kind, 900, 3000, "KILOMETER")
            }
            override suspend fun entry(id: String): CardioEntryEntity? = error("Unexpected lookup")
            override suspend fun insert(entry: CardioEntryEntity): Long = error("Unexpected save")
        }
        val model = CardioViewModel(compose.activity.application) { dao }
        model.edit { it.copy(duration = "12:34") }
        compose.setContent { SimpleJimTheme { CardioScreen(Modifier, model) } }
        compose.waitUntil(5000) { model.state.historyReady }
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("entry-3")
        val chart = compose.onNodeWithContentDescription("View Outdoor run chart")
        chart.performClick()
        compose.onNodeWithText("Outdoor run").assertIsDisplayed()
        compose.onNodeWithText("Avg pace").performClick()
        compose.onNodeWithText("5:00/km").assertIsDisplayed()
        compose.onNodeWithText("Back to cardio history").performClick()
        chart.assertIsDisplayed().performClick()
        compose.onNodeWithText("Back to cardio history").assertIsDisplayed()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        chart.assertIsDisplayed()
        assertEquals(CardioKind.TREADMILL, model.state.kind)
        assertEquals("12:34", model.state.draft.duration)
    }
}
