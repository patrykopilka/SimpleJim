package com.simplejim.tracker.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.data.ReviewFixture
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.scoring.RunReview
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RunReviewsTest {
    @Test
    fun effortConfirmationAndExclusionSurviveReopeningIndependentlyByEntryId() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.run("first")
            f.run("second")
            val reviews = ReviewStore(f.open())
            val effort = RunReview(allOut = true)
            val confirmed = RunReview(confirmed = true)
            reviews.updateRun("first", effort)
            reviews.updateRun("second", confirmed)
            val reopened = ReviewStore(f.open())
            assertEquals(mapOf("first" to effort, "second" to confirmed), reopened.read().runs)

            val excluded = effort.copy(confirmed = true, excluded = true)
            reopened.updateRun("first", excluded)
            val changed = ReviewStore(f.open())
            assertEquals(excluded, changed.read().runs["first"])
            changed.updateRun("first", RunReview())
            val reset = changed.read().runs
            assertFalse(reset.containsKey("first"))
            assertEquals(mapOf("second" to confirmed), reset)
            assertEquals(reset, ReviewStore(f.open()).read().runs)
        }
    }

    @Test
    fun malformedChoicesAndBlankIdsAreIgnoredWithoutLosingValidReviews() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            listOf("saved", "unknown", "empty", "wrong-type").forEach(f::run)
            f.preference("run_reviews") {
                putStringSet("saved", setOf("excluded"))
                putStringSet("", setOf("confirmed"))
                putStringSet("unknown", setOf("confirmed", "unknown"))
                putStringSet("empty", emptySet())
                putInt("wrong-type", 1)
            }
            val reviews = ReviewStore(f.open())
            val excluded = RunReview(excluded = true)
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { reviews.updateRun(" ", excluded) }
            }
            val snapshot = reviews.read()
            assertTrue(snapshot.runWarning)
            assertEquals(mapOf("saved" to excluded), snapshot.runs)
        }
    }
}
