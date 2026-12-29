package com.simplejim.tracker

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.data.WorkoutDatabase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Only run on a disposable test app or emulator. */
@RunWith(AndroidJUnit4::class)
class CardioLoggingSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Before
    fun requireIsolatedTarget() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        assertTrue("Use a dedicated fixture", target.startsWith("com.simplejim.tracker."))
    }

    @Test
    fun logsTwoActivitiesAndReopensTheirHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = WorkoutDatabase.getInstance(context).cardioDao()
        val before = runBlocking { dao.entries().associateBy { it.id } }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.onNodeWithText("Cardio", substring = false).performClick()
            type("Duration", "26:15")
            type("Distance (mi)", "2.5")
            type("Incline (%) (optional)", "-1.5")
            save(scenario, 1) { runBlocking { dao.entries().count { it.id !in before } } }

            scrollTo("Stair machine")
            compose.onNodeWithText("Stair machine", substring = false).performClick()
            type("Duration", "15:30")
            type("Floors", "70.5")
            type("Displayed level (optional)", "7")
            save(scenario, 2) { runBlocking { dao.entries().count { it.id !in before } } }
        }

        val after = runBlocking { dao.entries() }
        val inserted = after.filter { it.id !in before }
        assertEquals(2, inserted.size)
        assertEquals(2, inserted.map { it.id }.distinct().size)
        assertTrue(inserted.all { it.id.isNotBlank() })
        assertEquals(before, after.associateBy { it.id }.filterKeys { it in before })
        val treadmill = inserted.single { it.kind == "TREADMILL" }
        val stairs = inserted.single { it.kind == "STAIRS" }
        assertEquals(
            CardioEntryEntity(
                treadmill.id, treadmill.recordedAt, "TREADMILL", 1575L,
                distanceThousandths = 2500L, distanceUnit = "MILE", inclineThousandths = -1500L,
            ).stamped(),
            treadmill,
        )
        assertEquals(
            CardioEntryEntity(
                stairs.id, stairs.recordedAt, "STAIRS", 930L,
                floorThousandths = 70500L, levelThousandths = 7000L,
            ).stamped(),
            stairs,
        )

        fun assertStairs() =
            assertHistoryRow(stairs.id, "Stair machine · 15:30", "70.5 floors · 4.5 floors/min average · Level 7")
        fun assertTreadmill() =
            assertHistoryRow(treadmill.id, "Treadmill · 26:15", "2.5 mi · 10:30/mi average · -1.5% incline")

        // The calendar must load saved cardio without a prior visit to the Cardio tab.
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("History").performClick()
            val calendar = hasText("Calendar") and isEnabled()
            compose.waitUntil(5_000) { compose.onAllNodes(calendar).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(calendar).performClick()

            val date = requireNotNull(stairs.localDate).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
            val cell = hasContentDescription("$date, ", substring = true) and
                hasContentDescription("Cardio", substring = true)
            compose.waitUntil(5_000) { compose.onAllNodes(cell).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(cell).performScrollTo().performClick()
            assertStairs()
            if (treadmill.localDate == stairs.localDate) assertTreadmill()
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Cardio", substring = false).performClick()
            assertStairs()
            assertTreadmill()
            val row = hasAnyAncestor(hasTestTag("cardio-${stairs.id}"))
            compose.onNode(hasScrollToIndexAction()).performScrollToKey(stairs.id)
            compose.onNode(row and hasContentDescription("View Stair machine chart")).performClick()
            compose.onNodeWithText("View in calendar").performScrollTo().performClick()
            val focus = row and hasText("Selected workout")
            compose.waitUntil(5_000) { compose.onAllNodes(focus).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(focus).assertIsDisplayed()
            compose.onNodeWithText("Close").performClick()
            compose.onNodeWithText("History").assertIsSelected()
            compose.onNodeWithText("Workout calendar").assertIsDisplayed()
        }
    }

    @Test
    fun outdoorRunAndWalkRetainTheirEnteredUnitsAndPaces() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = WorkoutDatabase.getInstance(context).cardioDao()
        val before = runBlocking { dao.entries().associateBy { it.id } }
        fun countNew() = runBlocking { dao.entries().count { it.id !in before } }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.onNodeWithText("Cardio").performClick()
            scrollTo("Outdoor run")
            compose.onNodeWithText("Outdoor run").performClick()
            scrollTo("km")
            compose.onNodeWithText("km").performClick()
            type("Duration", "28:12")

            // Check the field error as well as the database after each rejected submission.
            for ((distance, error) in listOf("" to "Enter a value.", "0" to "Enter a value greater than zero.")) {
                type("Distance (km)", distance)
                save(scenario, 0, ::countNew)
                scrollTo(error)
                compose.onNodeWithText(error).assertIsDisplayed()
                assertEquals(before, runBlocking { dao.entries().associateBy { it.id } })
            }

            type("Distance (km)", "4,20")
            save(scenario, 1, ::countNew)

            scrollTo("Outdoor walk")
            compose.onNodeWithText("Outdoor walk").performClick()
            scrollTo("mi")
            compose.onNodeWithText("mi").performClick()
            type("Duration", "1:02:30")
            type("Distance (mi)", "3.75")
            save(scenario, 2, ::countNew)
        }

        val after = runBlocking { dao.entries().associateBy { it.id } }
        assertEquals(before, after.filterKeys { it in before })
        val inserted = after - before.keys
        assertEquals(2, inserted.size)
        assertTrue(inserted.keys.all { it.isNotBlank() })
        val run = inserted.values.single { it.kind == "OUTDOOR_RUN" }
        val walk = inserted.values.single { it.kind == "OUTDOOR_WALK" }
        assertEquals(
            CardioEntryEntity(
                run.id, run.recordedAt, "OUTDOOR_RUN", 1692L,
                distanceThousandths = 4200L, distanceUnit = "KILOMETER",
            ).stamped(),
            run,
        )
        assertEquals(
            CardioEntryEntity(
                walk.id, walk.recordedAt, "OUTDOOR_WALK", 3750L,
                distanceThousandths = 3750L, distanceUnit = "MILE",
            ).stamped(),
            walk,
        )

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Cardio").performClick()
            assertHistoryRow(walk.id, "Outdoor walk · 1:02:30", "3.75 mi · 16:40/mi average")
            assertHistoryRow(run.id, "Outdoor run · 28:12", "4.2 km · 6:43/km average")
        }
    }

    private fun CardioEntryEntity.stamped(): CardioEntryEntity {
        val local = Instant.ofEpochMilli(recordedAt).atZone(ZoneId.systemDefault())
        return copy(localDate = local.toLocalDate(), zoneId = local.zone.id)
    }

    private fun assertHistoryRow(id: String, title: String, details: String) {
        // Earlier runs can have identical text. Scroll by the new Room ID used as the LazyColumn key.
        compose.waitUntil(timeoutMillis = 5_000) {
            runCatching { compose.onNode(hasScrollToIndexAction()).performScrollToKey(id) }.isSuccess
        }
        val inRow = hasAnyAncestor(hasTestTag("cardio-$id"))
        compose.onNode(inRow and hasText(title)).assertIsDisplayed()
        compose.onNode(inRow and hasText(details)).assertIsDisplayed()
    }

    private fun type(label: String, value: String) {
        scrollTo(label)
        compose.onNode(hasSetTextAction() and hasText(label, substring = false)).performTextReplacement(value)
    }

    private fun save(scenario: ActivityScenario<MainActivity>, count: Int, countEntries: () -> Int) {
        scenario.onActivity { activity ->
            ViewCompat.getWindowInsetsController(activity.window.decorView)?.hide(WindowInsetsCompat.Type.ime())
        }
        scrollTo("Save cardio")
        compose.onNodeWithText("Save cardio", substring = false).performClick()
        compose.waitUntil(timeoutMillis = 5_000) { countEntries() == count }
    }

    private fun scrollTo(label: String) {
        compose.onNode(verticalList).performScrollToNode(hasText(label, substring = false))
    }

    private companion object {
        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    }
}
