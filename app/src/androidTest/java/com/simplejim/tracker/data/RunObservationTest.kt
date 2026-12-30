package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.scoring.RunReview
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RunObservationTest {
    @Test fun staleMeasurementsChoicesAndResetsCannotOverwriteAReview() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.run("run")
            f.open().openHelper.writableDatabase
            val db = f.open()
            assertTrue(db.cleanupRecovery(f.source))
            val dao = db.cardioDao()
            val store = ReviewStore(db)
            val original = RunObservation(dao.entries().single(), RunReview())
            val confirmed = RunReview(confirmed = true)
            val excluded = RunReview(excluded = true)
            fun stale(observed: RunObservation) {
                assertThrows(WorkoutRevisionConflict::class.java) {
                    runBlocking { store.updateRun("run", excluded, observed) }
                }
            }
            stale(original.copy(entry = original.entry.copy(durationSeconds = 1700)))
            stale(original.copy(choice = confirmed))
            store.updateRun("run", confirmed, original)
            stale(original)
            val reviewed = dao.entries().single()
            assertEquals(1L, reviewed.revision)
            store.updateRun("run", RunReview(), RunObservation(reviewed, confirmed))
            stale(original)
            assertEquals(2L, dao.entries().single().revision)
            assertTrue(store.read().runs.isEmpty())

            val observed = RunObservation(dao.entries().single(), RunReview())
            val edit = dao.openEdit("run")
            val undo = dao.saveEdit(edit, edit.entry.copy(durationSeconds = 1440))
            stale(observed)
            assertEquals(1440L, dao.entries().single().durationSeconds)
            dao.undo(undo)
            stale(observed)
            assertTrue(store.read().runs.isEmpty())
        }
    }
}
