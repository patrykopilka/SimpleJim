package com.simplejim.tracker.cardio

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.data.HistoryOnlyCardioDao
import com.simplejim.tracker.data.CardioDao
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.data.WorkoutDatabase
import com.simplejim.tracker.scoring.RunReview
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardioRetryTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    @Test fun immediateRetryAfterLostResult() = retry(lostResult = true, interleave = false)
    @Test fun retryAfterLostResultAndSavingStairs() = retry(lostResult = true, interleave = true)
    @Test fun immediateRetryAfterRejectedInsert() = retry(lostResult = false, interleave = false)
    @Test fun retryAfterRejectedInsertAndSavingStairs() = retry(lostResult = false, interleave = true)

    @Test
    fun historyDistinguishesInitialLoadEmptyResultsAndFailedRefresh() = runBlocking<Unit> {
        val dao = object : HistoryOnlyCardioDao() {
            var fail = false
            override suspend fun entries(): List<CardioEntryEntity> {
                if (fail) throw IOException("Simulated read failure")
                return emptyList()
            }
        }
        val vm = CardioViewModel(app) { dao }
        suspend fun reload() = withContext(Dispatchers.Main) {
            vm.refresh()
            withTimeout(5_000) { vm.viewModelScope.coroutineContext.job.children.toList().joinAll() }
        }
        assertFalse(vm.state.historyReady)
        assertFalse(vm.state.historyUnavailable)
        reload()
        assertTrue(vm.state.historyReady)
        assertTrue(vm.state.entries.isEmpty())
        dao.fail = true
        reload()
        assertFalse(vm.state.historyReady)
        assertTrue(vm.state.historyUnavailable)
        dao.fail = false
        reload()
        assertTrue(vm.state.historyReady)
        assertFalse(vm.state.historyUnavailable)
    }

    @Test fun lostResultThenReviewAcceptsOneSavedRunWithItsChoicesIntact() = withPendingRun { db, vm, run ->
        val choice = RunReview(confirmed = true, allOut = true)
        val store = ReviewStore(db)
        store.updateRun(run.id, choice)
        vm.saveAndWait {}
        assertEquals(CardioDraft(), vm.state.draft)
        assertEquals(run.copy(revision = 1), db.cardioDao().entries().single())
        assertEquals(choice, store.read().runs[run.id])
    }

    @Test fun lostResultThenEditOrDeletionCannotAcknowledgeTheOriginalSave() = withPendingRun { db, vm, run ->
        val dao = db.cardioDao()
        val draft = vm.state.draft
        dao.saveEdit(dao.openEdit(run.id), run.copy(durationSeconds = 1440))
        vm.saveAndWait {}
        assertEquals(draft, vm.state.draft)
        assertEquals(run.copy(durationSeconds = 1440, revision = 1), dao.entries().single())
        dao.delete(dao.openEdit(run.id))
        vm.saveAndWait {}
        assertEquals(draft, vm.state.draft)
        assertTrue(dao.entries().isEmpty())
    }

    private fun withPendingRun(
        test: suspend (WorkoutDatabase, CardioViewModel, CardioEntryEntity) -> Unit,
    ) = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(app, WorkoutDatabase::class.java)
            .addCallback(WorkoutDatabase.INITIALIZE)
            .build()
        try {
            val real = db.cardioDao()
            val dao = object : CardioDao by real {
                override suspend fun insert(entry: CardioEntryEntity): Long {
                    val result = real.insert(entry)
                    if (result != -1L) throw IOException("Lost result")
                    return result
                }
            }
            val vm = CardioViewModel(app) { dao }
            vm.saveAndWait {
                select(CardioKind.OUTDOOR_RUN)
                edit { it.copy(duration = "25:00", distance = "5", unit = DistanceUnit.KILOMETER) }
            }
            assertEquals("5", vm.state.draft.distance)
            test(db, vm, real.entries().single())
        } finally {
            db.close()
        }
    }

    private fun retry(lostResult: Boolean, interleave: Boolean) = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(app, WorkoutDatabase::class.java)
            .addCallback(WorkoutDatabase.INITIALIZE)
            .build()
        try {
            val real = db.cardioDao()
            val attempts = mutableListOf<CardioEntryEntity>()
            val dao = object : CardioDao by real {
                override suspend fun insert(entry: CardioEntryEntity): Long {
                    attempts.add(entry)
                    if (attempts.size == 1) {
                        // A write can fail before insertion or lose its result after the commit.
                        if (lostResult) real.insert(entry)
                        throw IOException("Simulated write failure")
                    }
                    return real.insert(entry)
                }
            }
            val vm = CardioViewModel(app) { dao }
            vm.saveAndWait { edit { it.copy(duration = "26:15", distance = "2.5") } }
            assertEquals("2.5", vm.state.draft.distance)
            assertEquals(if (lostResult) 1 else 0, real.entries().size)

            if (interleave) {
                vm.saveAndWait {
                    select(CardioKind.STAIRS)
                    edit { it.copy(duration = "12:00", floors = "20") }
                }
                assertEquals(attempts[1], real.entry(attempts[1].id))
            }
            vm.saveAndWait {
                select(CardioKind.TREADMILL)
                edit { it.copy(distance = "2,500") } // Same measurement, different formatting.
            }
            assertEquals(attempts.first(), attempts.last())
            assertEquals(CardioDraft(), vm.state.draft)
            assertEquals(if (interleave) 2 else 1, real.entries().size)
            assertEquals(attempts.first(), real.entries().single { it.kind == "TREADMILL" })

            // Intentionally logging an identical workout after success must still work.
            vm.saveAndWait { edit { it.copy(duration = "26:15", distance = "2.5") } }
            assertNotEquals(attempts.first().id, attempts.last().id)
            assertEquals(2, real.entries().count { it.kind == "TREADMILL" })
        } finally {
            db.close()
        }
    }

    @Test
    fun changedMeasurementsUseANewIdAfterAnUnconfirmedWrite() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(app, WorkoutDatabase::class.java)
            .addCallback(WorkoutDatabase.INITIALIZE)
            .build()
        try {
            val real = db.cardioDao()
            val dao = object : CardioDao by real {
                override suspend fun insert(entry: CardioEntryEntity): Long {
                    val result = real.insert(entry)
                    if (entry.distanceUnit == "MILE") throw IOException("Lost result")
                    return result
                }
            }
            val vm = CardioViewModel(app) { dao }
            vm.saveAndWait { edit { it.copy(duration = "20:00", distance = "3") } }
            vm.saveAndWait { edit { it.copy(unit = DistanceUnit.KILOMETER) } }
            val rows = real.entries()
            assertEquals(2, rows.size)
            assertEquals(setOf("MILE", "KILOMETER"), rows.map { it.distanceUnit }.toSet())
            assertEquals(CardioDraft(), vm.state.draft)
        } finally {
            db.close()
        }
    }

    private suspend fun CardioViewModel.saveAndWait(prepare: CardioViewModel.() -> Unit) =
        withContext(Dispatchers.Main) {
            prepare()
            save()
            // Wait for the history reload too, before closing the test database.
            withTimeout(5_000) { viewModelScope.coroutineContext.job.children.toList().joinAll() }
            assertFalse(state.saving)
        }
}
