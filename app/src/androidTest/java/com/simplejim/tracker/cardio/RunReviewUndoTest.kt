package com.simplejim.tracker.cardio

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.data.CardioDao
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.data.WorkoutDatabase
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.RunningHistory
import com.simplejim.tracker.ui.ReviewViewModel
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RunReviewUndoTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val db = Room.inMemoryDatabaseBuilder(app, WorkoutDatabase::class.java)
        .addCallback(WorkoutDatabase.INITIALIZE)
        .build()
    private val dao = db.cardioDao()
    private val store = ReviewStore(db)
    private var failHistory = false
    private val cardio = CardioViewModel(app) {
        object : CardioDao by dao {
            override suspend fun entries(): List<CardioEntry> {
                check(!failHistory)
                return dao.entries()
            }
        }
    }
    private lateinit var reviews: ReviewViewModel
    private val choice = RunReview(confirmed = true)

    private suspend fun ViewModel.runAndWait(action: () -> Unit = {}) = withContext(Dispatchers.Main) {
        action()
        withTimeout(5_000) { viewModelScope.coroutineContext.job.children.toList().joinAll() }
    }

    @Before fun editRun() = runBlocking<Unit> {
        dao.insert(CardioEntry("run", 1700000000000L, "OUTDOOR_RUN", 1500, 5000, "KILOMETER"))
        reviews = ReviewViewModel(store, cardio::reloadRecoveredHistory)
        reviews.runAndWait()
        assertTrue(reviews.canWrite)
        cardio.runAndWait { cardio.refresh() }
        cardio.runAndWait { cardio.beginChange(cardio.state.entries.single(), delete = false) }
        cardio.runAndWait {
            cardio.editSaved { it.copy(duration = "24:00") }
            cardio.saveChanges(reviews::refresh)
        }
        reviews.runAndWait()
        assertEquals(1440L, cardio.state.entries.single().durationSeconds)
        assertNotNull(cardio.undo)
    }

    @After fun close() = db.close()

    private suspend fun confirm() = reviews.runAndWait {
        val run = RunningHistory(cardio.state.entries, null, Instant.now(), ZoneOffset.UTC).runs.single()
        reviews.updateRun(run, choice, cardio::reloadAfterReview)
    }

    @Test fun abortedConfirmationKeepsUndoAfterRetry() = runBlocking<Unit> {
        val sql = db.openHelper.writableDatabase
        sql.execSQL(
            """CREATE TRIGGER abort_confirmation AFTER UPDATE OF confirmed ON cardio_entry
               BEGIN SELECT RAISE(ABORT, 'simulate a failed confirmation'); END""",
        )
        confirm()
        sql.execSQL("DROP TRIGGER abort_confirmation")
        assertTrue(reviews.failed)
        reviews.runAndWait { reviews.refresh() }
        assertTrue(reviews.canWrite)
        assertTrue(store.read().runs.isEmpty())
        assertNotNull(cardio.undo)
        cardio.runAndWait { cardio.undoChange(reviews::refresh) }
        reviews.runAndWait()
        assertEquals(1500L, dao.entries().single().durationSeconds)
        assertNull(cardio.undo)
    }

    @Test fun aConflictingReviewDropsStaleUndoAndReloadsTheRun() = runBlocking<Unit> {
        val newer = RunReview(excluded = true)
        store.updateRun("run", newer)
        confirm()
        assertTrue(reviews.failed)
        assertEquals(dao.entries(), cardio.state.entries)
        assertNull(cardio.undo)
        assertEquals(newer, store.read().runs["run"])
    }

    @Test fun committedReviewDropsUndoEvenWhenTheHistoryReadFails() = runBlocking<Unit> {
        failHistory = true
        confirm()
        assertEquals(choice, reviews.snapshot?.runs?.get("run"))
        assertTrue(cardio.state.historyUnavailable)
        assertNull(cardio.undo)
    }
}
