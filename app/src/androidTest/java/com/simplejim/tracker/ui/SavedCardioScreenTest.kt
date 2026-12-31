package com.simplejim.tracker.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.SimpleJimTab
import com.simplejim.tracker.SimpleJimViewModel
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.data.CardioDao
import com.simplejim.tracker.data.ReviewFixture
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.data.WorkoutDatabase
import com.simplejim.tracker.data.WorkoutRepository
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.ui.theme.Appearance
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Converted activities and drafts live only in the private, invented fixture. */
@RunWith(AndroidJUnit4::class)
class SavedCardioScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var cardio: CardioViewModel
    private lateinit var reviews: ReviewViewModel
    private val options = hasContentDescription("Cardio options for", substring = true)
    private val dialog = hasAnyAncestor(isDialog())

    private fun ReviewFixture.convert(): WorkoutDatabase {
        open().openHelper.writableDatabase
        return open()
    }

    private fun ReviewFixture.show(db: WorkoutDatabase, history: Boolean = false, dao: CardioDao = db.cardioDao()) {
        val app = compose.activity.application
        val model = SimpleJimViewModel(app, WorkoutRepository(db))
        cardio = CardioViewModel(app) { dao }
        reviews = ReviewViewModel(ReviewStore(db, source)) {
            model.reloadRecoveredHistory()
            cardio.reloadRecoveredHistory()
        }
        compose.runOnIdle {
            model.selectTab(if (history) SimpleJimTab.History else SimpleJimTab.Cardio)
            cardio.edit { it.copy(duration = "12:", distance = "2.") }
        }
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (history) 1.4f else 1f)) {
                SimpleJimTheme(darkTheme = history) {
                    SimpleJimApp(model, cardio, reviews, Appearance.System, {}, {})
                }
            }
        }
        compose.waitUntil(10_000) {
            model.uiState.draftReady && model.uiState.historyReady && reviews.canWrite && cardio.state.historyReady
        }
    }

    private fun await(text: String) {
        compose.waitUntil(8_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun choose(delete: Boolean = false, calendar: Boolean = false) {
        if (!calendar) compose.onNode(hasScrollToIndexAction()).performScrollToKey("entry")
        compose.waitUntil(8_000) { compose.onAllNodes(options).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(options).performScrollTo().performClick()
        compose.onNodeWithText(if (delete) "Delete cardio" else "Edit cardio").performClick()
        await(if (delete) "Delete this entry?" else "Save changes")
    }

    private fun field(label: String) = compose.onNode(dialog and hasSetTextAction() and hasText(label)).performScrollTo()
    private fun save() = compose.onNodeWithText("Save changes").performScrollTo().assertIsEnabled().performClick()

    private fun undo() {
        compose.waitUntil(8_000) { compose.onAllNodes(hasText("Undo") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Undo").assertIsDisplayed().performClick()
        compose.waitUntil(8_000) { !cardio.changeBusy && cardio.undo == null && reviews.canWrite }
    }

    @Test fun treadmillBackAndDiscardLeaveTheLiveFormIntactAndUndoRestoresAnExactIncline() = ReviewFixture().use { f ->
        f.sql("INSERT INTO cardio_entries VALUES('entry',1700000000000,'TREADMILL',3605,1234,'MILE',-1125,NULL,NULL)")
        val db = f.convert()
        f.show(db)
        val original = cardio.state.entries.single()
        val drafts = cardio.state.fieldValues
        choose()
        compose.onNodeWithText("Save changes").assertIsNotEnabled()
        field("Duration").assert(hasText("1:00:05"))
        field("Distance (mi)").assert(hasText("1.234"))
        field("Incline (%) (optional)").assert(hasText("-1.125"))
        compose.onNode(dialog and hasText("km")).performScrollTo().performClick()
        field("Distance (km)").assert(hasText("1.234"))
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        await("Keep editing")
        compose.onNodeWithText("Keep editing").performClick()
        field("Distance (km)").assert(hasText("1.234"))
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        compose.onNodeWithText("Discard changes").performClick()
        assertEquals(original, runBlocking { db.cardioDao().entries().single() })
        assertEquals(drafts, cardio.state.fieldValues)
        choose()
        field("Incline (%) (optional)").performTextReplacement("")
        save()
        await("Cardio updated.")
        assertEquals(null, runBlocking { db.cardioDao().entries().single().inclineThousandths })
        undo()
        assertEquals(-1125L, runBlocking { db.cardioDao().entries().single().inclineThousandths })
        assertEquals(drafts, cardio.state.fieldValues)
    }

    @Test fun outdoorRunValidationChartAndReviewFollowAnEditAndUndo() = ReviewFixture().use { f ->
        f.run("entry")
        f.preference("run_reviews") { putStringSet("entry", setOf("all_out", "confirmed")) }
        val db = f.convert()
        f.show(db)
        val reviewed = RunReview(allOut = true, confirmed = true)
        assertEquals(reviewed, reviews.snapshot?.runs?.get("entry"))
        choose()
        field("Duration").performTextReplacement("")
        save()
        compose.onNodeWithText("Enter a value.").performScrollTo().assertIsDisplayed()
        assertEquals(1500L, runBlocking { db.cardioDao().entries().single().durationSeconds })
        field("Duration").performTextReplacement("24:00")
        save()
        await("5 km · 4:48/km average")
        compose.waitUntil(8_000) { reviews.canWrite }
        assertTrue(requireNotNull(reviews.snapshot).runs.isEmpty())
        compose.onNodeWithContentDescription("View Outdoor run chart").performClick()
        compose.onNodeWithText("Avg pace").performScrollTo().performClick()
        compose.onNodeWithText("4:48/km").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Back to cardio history").performScrollTo().performClick()
        undo()
        await("5 km · 5:00/km average")
        assertEquals(reviewed, reviews.snapshot?.runs?.get("entry"))
    }

    @Test fun movingANoonRunHidesTheTimeUntilUndoIncludingOptionsAndDelete() = ReviewFixture().use { f ->
        val noon = LocalDate.of(2024, 3, 1).atTime(12, 0).atZone(ZoneId.systemDefault())
        f.sql(
            "INSERT INTO cardio_entries VALUES('entry',?,'OUTDOOR_RUN',1500,5000,'KILOMETER',NULL,NULL,NULL)",
            noon.toInstant().toEpochMilli(),
        )
        f.show(f.convert())
        choose()
        val earlier = noon.minusDays(1)
        compose.runOnIdle { cardio.changeDate(earlier.toLocalDate()) }
        save()
        val day = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date.from(earlier.toInstant()))
        await(day)
        compose.waitUntil(8_000) { reviews.canWrite && !cardio.changeBusy }
        compose.onNodeWithContentDescription("Cardio options for Outdoor run · $day").assertExists()
        choose(delete = true)
        compose.onNode(dialog and hasText("Outdoor run · $day · 25:00", substring = true)).assertExists()
        compose.onNodeWithText("Cancel").performClick()
        undo()
        await(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date.from(noon.toInstant())))
    }

    @Test fun calendarFollowsMovedStairsAndKeepsUndoAfterDeletingTheLastCardAtLargeType() = ReviewFixture().use { f ->
        f.sql("INSERT INTO cardio_entries VALUES('entry',1700000000000,'STAIRS',900,NULL,NULL,NULL,70500,0)")
        val db = f.convert()
        val real = db.cardioDao()
        val allowRead = CompletableDeferred<Unit>()
        val waiting = CompletableDeferred<Unit>()
        val dao = object : CardioDao by real {
            override suspend fun entries(): List<CardioEntry> {
                val result = real.entries()
                if (result.isEmpty()) {
                    waiting.complete(Unit)
                    allowRead.await()
                }
                return result
            }
        }
        f.show(db, history = true, dao = dao)
        val full = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
        val day = full.format(requireNotNull(cardio.state.entries.single().localDate))
        compose.onNodeWithText("Calendar").performClick()
        val cell = hasContentDescription(day, substring = true)
        compose.waitUntil(8_000) { compose.onAllNodes(cell).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(cell).performScrollTo().performClick()
        choose(calendar = true)
        field("Floors").assert(hasText("70.5"))
        field("Displayed level (optional)").assert(hasText("0"))
        compose.onNode(dialog and hasText("Today")).performScrollTo().performClick()
        save()
        await(full.format(LocalDate.now()))
        undo()
        await(day)
        choose(delete = true, calendar = true)
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, runBlocking { db.cardioDao().entries().size })
        choose(delete = true, calendar = true)
        compose.onNodeWithText("Delete").performClick()
        // Hold the post-delete read across a frame. Even a slow reload should
        // leave the selected day mounted, with stale actions unavailable.
        try {
            compose.waitUntil(8_000) { waiting.isCompleted }
            compose.onNodeWithText(day).assertExists()
            compose.onNode(options).assertDoesNotExist()
        } finally {
            allowRead.complete(Unit)
        }
        await("No workouts logged on this day.")
        assertTrue(runBlocking { db.cardioDao().entries().isEmpty() })
        undo()
        await("Stair machine · 15:00")
        assertEquals(day, full.format(requireNotNull(cardio.state.entries.single().localDate)))
    }

    @Test fun outdoorWalkRetryAfterCommitOnlyReloadsHistory() = ReviewFixture().use { f ->
        f.sql("INSERT INTO cardio_entries VALUES('entry',1700000000000,'OUTDOOR_WALK',2400,2000,'MILE',NULL,NULL,NULL)")
        val db = f.convert()
        val real = db.cardioDao()
        val dao = object : CardioDao by real {
            @Volatile var failReads = false
            override suspend fun entries(): List<CardioEntry> {
                check(!failReads)
                return real.entries()
            }
        }
        f.show(db, dao = dao)
        choose()
        field("Distance (mi)").performTextReplacement("2.5")
        dao.failReads = true
        save()
        await("Reload history")
        assertEquals(2500L, runBlocking { real.entries().single().distanceThousandths })
        dao.failReads = false
        compose.onNodeWithText("Reload history").performClick()
        await("2.5 mi · 16:00/mi average")
        val sql = db.openHelper.writableDatabase
        assertEquals(1L, sql.compileStatement("SELECT count(*) FROM change_log").use { it.simpleQueryForLong() })
        undo()
        await("2 mi · 20:00/mi average")
    }

    @Test fun recoveryShowsHealthyHistoryButOnlyOffersChangesAfterRepairAndReload() = ReviewFixture().use { f ->
        f.run("entry")
        f.run("damaged")
        val db = f.convert()
        val sql = db.openHelper.writableDatabase
        val day = runBlocking { db.cardioDao().entry("damaged")!!.localDate.toString() }
        sql.execSQL("UPDATE cardio_entry SET local_date='broken' WHERE entry_key='damaged'")
        f.show(db)
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("entry")
        compose.onNodeWithText("Outdoor run · 25:00").assertIsDisplayed()
        compose.onNode(options).assertDoesNotExist()
        sql.execSQL("UPDATE cardio_entry SET local_date=? WHERE entry_key='damaged'", arrayOf(day))
        compose.onNodeWithText("Retry check").performClick()
        compose.waitUntil(10_000) { reviews.recoveryReady && cardio.state.entries.size == 2 }
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("damaged")
        compose.onNode(options and hasAnyAncestor(hasTestTag("cardio-damaged"))).assertIsDisplayed()
        assertEquals("2.", cardio.state.draft.distance)
    }
}
