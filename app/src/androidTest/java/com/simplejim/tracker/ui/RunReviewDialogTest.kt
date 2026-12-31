package com.simplejim.tracker.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.RunningHistory
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import java.math.BigDecimal
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RunReviewDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun reviewingAnOlderRunKeepsItInViewWithItsNewRevision() {
        val entries = (1..20).map {
            CardioEntryEntity("run-$it", 1700000000000L + it, "OUTDOOR_RUN", 1500L + it, 5000, "KILOMETER")
        }
        var cards by mutableStateOf(entries)
        var reviews by mutableStateOf(emptyMap<String, RunReview>())
        var shown: HomeTimeline? = null
        compose.setContent {
            SimpleJimTheme {
                val home = rememberHomeTimeline(emptyList(), null, emptyMap(), emptySet(), cards, reviews)
                shown = home
                home?.running?.let { RunReviewDialog(it.runs, { _, _ -> }, {}) }
            }
        }
        compose.waitUntil(8_000) { shown?.running != null }
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("run-1")
        val last = compose.onNodeWithText("Outdoor run · 5 km in 25:01")
        last.assertIsDisplayed()
        compose.runOnIdle {
            cards = entries.map { if (it.id == "run-1") it.copy(revision = 1) else it }
            reviews = mapOf("run-1" to RunReview(excluded = true))
        }
        compose.waitUntil(8_000) { shown?.cardio == cards && shown?.runReviews == reviews }
        last.assertIsDisplayed()
        compose.onNodeWithText("Excluded from scoring").assertIsDisplayed()
    }

    @Test
    fun reviewUsesTheRecordedZoneAndOmitsAnUnknownTime() {
        val zone = ZoneId.of("Pacific/Kiritimati")
        val noon = Instant.parse("2024-02-28T22:00:00Z")
        val run = CardioEntryEntity(
            "run", noon.toEpochMilli(), "OUTDOOR_RUN", 1500, 5000, "KILOMETER",
            localDate = noon.atZone(zone).toLocalDate(), zoneId = zone.id, hasTime = false,
        )
        val history = RunningHistory(listOf(run), null, noon, ZoneOffset.UTC)
        compose.setContent { SimpleJimTheme { RunReviewDialog(history.runs, { _, _ -> }, {}) } }
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = TimeZone.getTimeZone(zone) }
        compose.onNodeWithText(date.format(Date.from(noon))).assertIsDisplayed()
    }

    @Test
    fun allOutDoesNotReleaseAHeldRunAndExclusionOverridesConfirmationUntilReset() {
        val now = Instant.parse("2026-03-10T12:00:00Z")
        val profile = LifterProfile("M", 58, BigDecimal("217.5"), "lb")
        val entry = CardioEntryEntity("run", now.toEpochMilli(), "TREADMILL", 1680, 5000, "MILE")
        fun history(reviews: Map<String, RunReview>) =
            RunningHistory(listOf(entry), profile, now, ZoneOffset.UTC, reviews)

        var log by mutableStateOf(history(emptyMap()))
        var dismissed = false
        compose.setContent {
            SimpleJimTheme {
                RunReviewDialog(
                    runs = log.runs,
                    onReview = { run, review -> log = history(mapOf(run.entry.id to review)) },
                    onDismiss = { dismissed = true },
                )
            }
        }
        fun assertState(review: RunReview, held: Boolean, counted: Boolean) {
            compose.runOnIdle {
                val run = log.runs.single()
                assertEquals(review, run.review)
                assertEquals(held, run.needsConfirmation)
                assertEquals(if (counted) entry else null, log.bestAsOf().allTime?.entry)
            }
        }

        compose.onNodeWithText("Treadmill", substring = true).assertExists()
        compose.onNodeWithText("Age grade 92.7%", substring = true).assertExists()
        compose.onNodeWithText("Age grade above 80%", substring = true).assertExists()
        assertState(RunReview(), held = true, counted = false)
        compose.onNodeWithText("All-out effort").performClick()
        val effort = RunReview(allOut = true)
        assertState(effort, held = true, counted = false)
        compose.onNodeWithText("Confirm").performClick()
        val confirmed = effort.copy(confirmed = true)
        assertState(confirmed, held = false, counted = true)
        compose.onNodeWithText("5K target for 100 · 27:34").assertExists()
        compose.onNodeWithText("Exclude").performClick()
        assertState(confirmed.copy(excluded = true), held = false, counted = false)
        compose.onNodeWithText("Reset").performClick()
        assertState(RunReview(), held = true, counted = false)
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertTrue(dismissed) }
    }
}
