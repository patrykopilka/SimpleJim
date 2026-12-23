package com.simplejim.tracker.ui

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.scoring.RunReview
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RunReviewsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = "run-review-test-${UUID.randomUUID()}"
    private val preferences = context.getSharedPreferences(store, Context.MODE_PRIVATE)

    @After
    fun removeTestPreferences() {
        context.deleteSharedPreferences(store)
    }

    @Test
    fun effortConfirmationAndExclusionSurviveReopeningIndependentlyByEntryId() {
        val reviews = RunReviews(preferences)
        val effort = RunReview(allOut = true)
        val confirmed = RunReview(confirmed = true)
        reviews.update("first", effort)
        reviews.update("second", confirmed)
        val reopened = RunReviews(preferences)
        assertEquals(mapOf("first" to effort, "second" to confirmed), reopened.reviews)

        val excluded = effort.copy(confirmed = true, excluded = true)
        reopened.update("first", excluded)
        assertEquals(excluded, RunReviews(preferences).reviews["first"])
        reopened.update("first", RunReview())
        assertFalse(preferences.contains("first"))
        assertEquals(mapOf("second" to confirmed), reopened.reviews)
        assertEquals(reopened.reviews, RunReviews(preferences).reviews)
    }

    @Test
    fun malformedChoicesAndBlankIdsAreIgnoredWithoutLosingValidReviews() {
        val reviews = RunReviews(preferences)
        val excluded = RunReview(excluded = true)
        reviews.update("saved", excluded)
        reviews.update(" ", excluded)
        assertFalse(preferences.contains(" "))
        preferences.edit()
            .putStringSet("", setOf("confirmed"))
            .putStringSet("unknown", setOf("confirmed", "unknown"))
            .putStringSet("empty", emptySet())
            .putInt("wrong-type", 1)
            .apply()
        assertEquals(mapOf("saved" to excluded), RunReviews(preferences).reviews)
    }
}
