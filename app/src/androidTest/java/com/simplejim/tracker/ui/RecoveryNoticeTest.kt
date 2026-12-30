package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.data.RecoveryStatus
import com.simplejim.tracker.data.ReviewFixture
import com.simplejim.tracker.data.ReviewIssue
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecoveryNoticeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun homeAndReviewScreensKeepOnlyOutstandingNoticesAcrossReopens() = ReviewFixture().use { f ->
        for (name in listOf("run_reviews", "set_reviews", "bench_rollout")) {
            f.prefs.resolve("$name.xml").writeText("<map>")
        }
        val first = f.open()
        val status = runBlocking { ReviewStore(first).read() }
        assertEquals(RecoveryStatus.Reopen, status.recovery)
        val owner = mutableStateOf(ReviewViewModel(ReviewStore(f.open(), f.source)) {})
        val screen = mutableStateOf("home")
        compose.setContent {
            SimpleJimTheme {
                val reviews = owner.value
                when (screen.value) {
                    "sets" -> SetReviewDialog(emptyList(), reviews, emptySet()) {}
                    "runs" -> RunReviewDialog(emptyList(), { _, _ -> }, {}, reviews = reviews)
                    else -> Column { ReviewNotice(reviews, showHistory = true) }
                }
            }
        }
        fun await(vararg issues: ReviewIssue) {
            compose.waitUntil(10_000) {
                val reviews = owner.value
                reviews.canWrite && reviews.recoveryReady && reviews.snapshot?.issues == issues.toSet()
            }
        }
        fun openIssues() = compose.onNodeWithText("Review recovery issues").assertIsDisplayed().performClick()
        fun dismiss(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        fun reopen() {
            val fresh = ReviewViewModel(ReviewStore(f.open(), f.source)) {}
            compose.runOnIdle {
                screen.value = "home"
                owner.value = fresh
            }
        }
        await(ReviewIssue.Sets, ReviewIssue.Runs, ReviewIssue.Bench)
        openIssues()
        dismiss("Dismiss set warning")
        await(ReviewIssue.Runs, ReviewIssue.Bench)
        compose.onNodeWithText("Close").performClick()
        reopen()
        await(ReviewIssue.Runs, ReviewIssue.Bench)
        compose.onNodeWithText("Review recovery issues").assertIsDisplayed()
        compose.runOnIdle { screen.value = "sets" }
        openIssues()
        compose.onNodeWithText("Dismiss run warning").assertDoesNotExist()
        dismiss("Dismiss bench warning")
        await(ReviewIssue.Runs)
        compose.onNodeWithText("Review recovery issues").assertDoesNotExist()
        reopen()
        await(ReviewIssue.Runs)
        compose.onNodeWithText("Review recovery issues").assertIsDisplayed()
        compose.runOnIdle { screen.value = "runs" }
        openIssues()
        dismiss("Dismiss run warning")
        await()
        compose.onNodeWithText("Review recovery issues").assertDoesNotExist()
        reopen()
        await()
        compose.onNodeWithText("Review recovery issues").assertDoesNotExist()
    }

    @Test fun cleanupMismatchKeepsActionsLockedUntilForwardRepairAndRetry() = ReviewFixture().use { f ->
        f.session(1, "[]")
        f.open().openHelper.writableDatabase
        val next = f.open()
        val sql = next.openHelper.writableDatabase
        sql.execSQL("UPDATE workout SET notes='different' WHERE from_v3=1")
        var reloaded = false
        val reviews = ReviewViewModel(ReviewStore(next, f.source)) { reloaded = true }
        compose.setContent { SimpleJimTheme { Column { ReviewNotice(reviews, showHistory = true) } } }
        compose.waitUntil(10_000) { reviews.canWrite }
        assertFalse(reviews.recoveryReady)
        assertFalse(reloaded)
        compose.onNodeWithText("Retry check").assertIsDisplayed()
        sql.execSQL("UPDATE workout SET notes='' WHERE from_v3=1")
        compose.onNodeWithText("Retry check").performClick()
        compose.waitUntil(10_000) { reviews.recoveryReady }
        assertTrue(reloaded)
        compose.onNodeWithText("Retry check").assertDoesNotExist()
    }
}
