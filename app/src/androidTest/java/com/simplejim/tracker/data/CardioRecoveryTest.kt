package com.simplejim.tracker.data

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.ui.ReviewViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardioRecoveryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application

    @Test fun damagedConvertedActivityCannotHideHealthyEntriesOrPreventNewSaves() = runBlocking<Unit> {
        val problems = listOf(
            "local_date='broken'", "zone='not/a/zone'", "duration_seconds=x'ff'",
            "revision=x'ff'", "revision=-1", "has_time=2", "all_out=2", "counts=x'ff'", "zone=CAST(zone AS BLOB)",
            "distance_thousandths=x'ff'", "kind=CAST(zeroblob(4194305) AS TEXT)",
            "distance_unit=CAST(x'ff' AS TEXT)", "entry_key=x'ff'",
        )
        for (problem in problems) ReviewFixture().use { f ->
            f.run("old")
            f.run("good")
            f.open().openHelper.writableDatabase
            val db = f.open()
            val sql = db.openHelper.writableDatabase
            val dao = db.cardioDao()
            sql.execSQL("UPDATE cardio_entry SET confirmed=1")
            sql.execSQL("UPDATE cardio_entry SET $problem WHERE entry_key='old'")
            assertFalse(problem, db.cleanupRecovery(f.source))
            assertEquals(problem, RecoveryStatus.Retry, ReviewStore(db).read().recovery)
            assertEquals(problem, "good", dao.entries().single().id)
            val fresh = CardioEntry("new", 1750000000000, "STAIRS", 900, floorThousandths = 2000)
            assertTrue(dao.insert(fresh) > 0)
            assertEquals(listOf("new", "good"), dao.entries().map { it.id })
            assertEquals(2L, sql.compileStatement("SELECT count(*) FROM cardio_entries").use { it.simpleQueryForLong() })
            sql.execSQL("UPDATE cardio_entry SET local_date='broken' WHERE entry_key='new'")
            assertThrows(IllegalStateException::class.java) { runBlocking { dao.entries() } }
        }
    }

    private suspend fun await(ready: () -> Boolean) = withTimeout(10_000) {
        while (!ready()) delay(20)
    }

    @Test fun failedReloadAfterRepairKeepsEditingLockedAndDraftIntactUntilRetry() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.run("old")
            f.open().openHelper.writableDatabase
            val db = f.open()
            val sql = db.openHelper.writableDatabase
            val dao = db.cardioDao()
            val day = dao.entry("old")!!.localDate.toString()
            sql.execSQL("UPDATE cardio_entry SET local_date='broken'")
            val model = CardioViewModel(app) { dao }
            val reviews = ReviewViewModel(ReviewStore(db, f.source), model::reloadRecoveredHistory)
            instrumentation.runOnMainSync {
                model.refresh()
                model.edit { it.copy(distance = "1.") }
            }
            await { reviews.canWrite && model.state.historyReady }
            assertFalse(reviews.recoveryReady)
            assertTrue(model.state.entries.isEmpty())
            sql.execSQL("UPDATE cardio_entry SET local_date=?", arrayOf(day))
            assertTrue(db.cleanupRecovery(f.source))
            // After verification a failed read must fail visibly, even for the same row.
            sql.execSQL("UPDATE cardio_entry SET local_date='broken'")
            instrumentation.runOnMainSync { reviews.retryRecovery() }
            await { reviews.failed || reviews.recoveryReady }
            assertFalse(reviews.recoveryReady)
            assertTrue(model.state.historyUnavailable)
            sql.execSQL("UPDATE cardio_entry SET local_date=?", arrayOf(day))
            instrumentation.runOnMainSync { reviews.refresh() }
            await { reviews.recoveryReady }
            assertEquals("old", model.state.entries.single().id)
            assertEquals("1.", model.state.draft.distance)
        }
    }
}
