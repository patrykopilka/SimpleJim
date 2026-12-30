package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.foundationalTimeline
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.ui.reviewableSets
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutChangesTest {
    private val lifts = """[
        {"name":"Squat","sets":[{"weight":102.0625,"reps":5},{"weight":95,"reps":4},{"weight":135,"reps":2}]},
        {"name":" Military Press ","sets":[{"weight":70,"reps":3}]}
    ]"""

    private suspend fun ReviewFixture.cleaned(): WorkoutDatabase {
        open().openHelper.writableDatabase
        return open().also { check(it.cleanupRecovery(source)) }
    }

    private fun WorkoutDatabase.count(rows: String) =
        openHelper.readableDatabase.compileStatement("SELECT count(*) FROM $rows").use { it.simpleQueryForLong() }

    @Test
    fun correctedAndRemovedSetsKeepTheirOwnIdentityAndUndoRestoresReviewsAndExactLoads() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, lifts)
            val db = f.cleaned()
            val repository = WorkoutRepository(db)
            val draft = WorkoutDraft("Today", listOf(DraftExercise(7, "Squat", listOf(DraftSet("102.", "")))))
            repository.writeDraft(repository.readDraft().token, draft)
            val slot = repository.readDraft()
            val initial = repository.loadWorkouts()
            val reviews = ReviewStore(db)
            val sets = initial.single().exercises.first().sets
            val choices = listOf(Confirmation(true, true), Confirmation(false), Confirmation(true))
            sets.forEachIndexed { i, set -> reviews.updateSet(1, requireNotNull(set.setId), choices[i]) }
            val originalChoices = reviews.read().confirmations(initial)
            val edit = repository.openEdit(1)
            val (squat, press) = edit.draft.exercises
            val (first, second) = squat.sets
            val added = DraftSet("135", "2")
            val changed = edit.draft.copy(
                notes = "Corrected",
                exercises = listOf(
                    press, squat.copy(sets = listOf(second, first.copy(weight = "110.0125"), added)),
                    DraftExercise(3, "Deadlift", listOf(DraftSet("145", "1"))),
                ),
            )
            // Closing this copy here must have no side effects.
            assertEquals(initial, repository.loadWorkouts())
            assertEquals(slot, repository.readDraft())
            assertEquals(0L, db.count("change_log"))
            val undo = repository.saveEdit(edit, changed)
            val history = repository.loadWorkouts()
            val result = history.single()
            assertEquals(initial.single().id, result.id)
            assertEquals(initial.single().performedAt, result.performedAt)
            assertEquals(initial.single().savedAt, result.savedAt)
            assertEquals(initial.single().zoneId, result.zoneId)
            assertEquals("Corrected", result.notes)
            assertEquals(listOf(" Military Press ", "Squat", "Deadlift"), result.exercises.map { it.name })
            val current = result.exercises[1].sets
            assertEquals(listOf(95.0, 110.0125, 135.0), current.map { it.weight })
            assertEquals(listOf(second.id, first.id), current.take(2).map { it.setId })
            assertFalse(current.last().setId in sets.map { it.setId } + added.id)
            assertEquals(mapOf(SetKey(1, 1, 0) to choices[1]), reviews.read().confirmations(history))
            assertEquals(1L, db.count("set_entry WHERE deleted_at IS NOT NULL AND technique_ok=1"))
            assertEquals(1L, db.count("change_log WHERE deleted_at IS NULL"))
            val reopened = f.open()
            val again = WorkoutRepository(reopened)
            again.undoWorkout(undo)
            assertEquals(slot, again.readDraft())
            assertEquals(initial, again.loadWorkouts())
            assertEquals(originalChoices, ReviewStore(reopened).read().confirmations(initial))
            assertEquals(2L, reopened.count("set_entry WHERE deleted_at IS NOT NULL"))
            assertEquals(1L, reopened.count("workout_exercise WHERE deleted_at IS NOT NULL"))
            assertEquals(0L, reopened.count("change_log WHERE deleted_at IS NULL"))
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { again.undoWorkout(undo) } }
        }
    }

    @Test
    fun movingThenDeletingTheLastWorkoutRestoresOnlyItsLiveRows() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(8, lifts)
            val db = f.cleaned()
            val repository = WorkoutRepository(db)
            val edit = repository.openEdit(8)
            val day = LocalDate.of(2024, 2, 29)
            val moved = edit.draft.copy(performedDate = day, exercises = edit.draft.exercises.dropLast(1))
            val previous = repository.saveEdit(edit, moved)
            val result = repository.loadWorkouts().single()
            assertEquals(day, result.localDate)
            assertEquals(edit.zoneId, result.zoneId)
            assertTrue(result.savedAt > result.performedAt)
            assertEquals(setOf("squat"), repository.loadStrengthHistory().keys)
            val deletion = repository.deleteWorkout(repository.openEdit(8))
            assertTrue(repository.loadWorkouts().isEmpty())
            assertTrue(repository.loadStrengthHistory().isEmpty())
            assertEquals(1L, db.count("workout WHERE session_key=8 AND deleted_at IS NOT NULL"))
            assertEquals(4L, db.count("set_entry"))
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { repository.undoWorkout(previous) } }
            val again = WorkoutRepository(f.open())
            again.undoWorkout(deletion)
            assertEquals(listOf(result), again.loadWorkouts())
            assertEquals(setOf("squat"), again.loadStrengthHistory().keys)
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { again.undoWorkout(previous) } }
        }
    }

    @Test
    fun aReviewCannotConfirmACorrectedSetOrOverwriteANewerChoice() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, lifts)
            val db = f.cleaned()
            val store = ReviewStore(db)
            val repository = WorkoutRepository(db)
            suspend fun observation(): ReviewObservation {
                val row = reviewableSets(repository.loadWorkouts(), System.currentTimeMillis(), emptySet()).first()
                return ReviewObservation(row.name, row.set, row.movement, row.performedAt, Confirmation())
            }
            val original = observation()
            val edit = repository.openEdit(1)
            val (squat, press) = edit.draft.exercises
            val corrected = squat.copy(sets = listOf(squat.sets.first().copy(reps = "7")))
            val undo = repository.saveEdit(edit, edit.draft.copy(exercises = listOf(corrected, press)))
            val id = requireNotNull(original.set.setId)
            assertThrows(WorkoutRevisionConflict::class.java) {
                runBlocking { store.updateSet(1, id, Confirmation(true), original) }
            }
            val fresh = observation()
            assertEquals(id, fresh.set.setId)
            assertEquals(7, fresh.set.reps)
            store.updateSet(1, id, Confirmation(false), fresh)
            assertThrows(WorkoutRevisionConflict::class.java) {
                runBlocking { store.updateSet(1, id, Confirmation(true), fresh) }
            }
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { repository.undoWorkout(undo) } }
            assertEquals(Confirmation(false), store.read().confirmations(repository.loadWorkouts()).values.single())
        }
    }

    @Test
    fun reviewChangesAndResetsRejectStaleSaveDeleteAndUndo() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, lifts)
            val db = f.cleaned()
            val store = ReviewStore(db)
            val repository = WorkoutRepository(db)
            val stale = repository.openEdit(1)
            val set = stale.draft.exercises.first().sets.first()
            store.updateSet(1, set.id, Confirmation(true, true))
            assertThrows(WorkoutRevisionConflict::class.java) {
                runBlocking { repository.saveEdit(stale, stale.draft.copy(notes = "Too late")) }
            }
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { repository.deleteWorkout(stale) } }
            assertEquals(0L, db.count("change_log"))
            val edit = repository.openEdit(1)
            val undo = repository.saveEdit(edit, edit.draft.copy(notes = "New"))
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { repository.deleteWorkout(edit) } }
            store.updateSet(1, set.id, Confirmation())
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { repository.undoWorkout(undo) } }
            val history = repository.loadWorkouts()
            assertEquals("New", history.single().notes)
            assertTrue(store.read().confirmations(history).isEmpty())
        }
    }

    @Test
    fun addedBenchSetAndExerciseNeverGainLegacyEligibilityAndRenamingResetsReview() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, """[{"name":"Bench Press","sets":[{"weight":100,"reps":5}]}]""")
            val db = f.cleaned()
            val repository = WorkoutRepository(db)
            val store = ReviewStore(db)
            val original = repository.openEdit(1)
            val bench = original.draft.exercises.single()
            val firstId = bench.sets.single().id
            store.updateSet(1, firstId, Confirmation(true, true))
            val edit = repository.openEdit(1)
            val added = listOf(
                bench.copy(sets = bench.sets + DraftSet("150", "1")),
                DraftExercise(2, "Bench Press", listOf(DraftSet("200", "1"))),
            )
            repository.saveEdit(edit, edit.draft.copy(exercises = added))
            val next = repository.openEdit(1)
            val newSets = next.draft.exercises.flatMap { it.sets }.filterNot { it.id == firstId }
            assertEquals(2, newSets.size)
            newSets.forEach {
                assertThrows(IllegalStateException::class.java) {
                    runBlocking { store.updateSet(1, it.id, Confirmation(true)) }
                }
            }
            val mixed = repository.loadWorkouts()
            val legacy = setOf(1L)
            val profile = LifterProfile("F", 35, BigDecimal("65"), "kg")
            val timeline = foundationalTimeline(
                mixed, profile, store.read().confirmations(mixed), Instant.now(), ZoneId.systemDefault(), legacy,
            )
            assertEquals(100.0, timeline.current.lifts.getValue(Lift.BENCH).source.loggedLb, 0.0)
            assertEquals(listOf(firstId), reviewableSets(mixed, System.currentTimeMillis(), legacy).map { it.set.setId })
            val renamed = next.draft.copy(exercises = listOf(bench.withNameInput("Squat")))
            val undo = repository.saveEdit(next, renamed)
            val history = repository.loadWorkouts()
            assertFalse(history.single().legacyBench)
            assertTrue(store.read().confirmations(history).isEmpty())
            repository.undoWorkout(undo)
            val restored = repository.loadWorkouts()
            assertTrue(restored.single().legacyBench)
            assertEquals(mapOf(SetKey(1, 0, 0) to Confirmation(true, true)), store.read().confirmations(restored))
        }
    }

    @Test
    fun interruptedEditAndUndoRollBackBothLogAndWorkoutAndPermitRetry() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, lifts)
            val db = f.cleaned()
            val repository = WorkoutRepository(db)
            val before = repository.loadWorkouts()
            val edit = repository.openEdit(1)
            val changed = edit.draft.copy(exercises = listOf(edit.draft.exercises.first().withNameInput("Deadlift")))
            val sql = db.openHelper.writableDatabase
            sql.execSQL("""CREATE TRIGGER fail_edit BEFORE UPDATE OF revision ON workout
                BEGIN SELECT RAISE(ABORT,'interrupt'); END""")
            assertThrows(Exception::class.java) { runBlocking { repository.saveEdit(edit, changed) } }
            assertThrows(Exception::class.java) { runBlocking { repository.deleteWorkout(edit) } }
            assertEquals(before, repository.loadWorkouts())
            assertEquals(0L, db.count("change_log"))
            assertEquals(0L, db.count("exercise WHERE name='Deadlift'"))
            sql.execSQL("DROP TRIGGER fail_edit")
            val undo = repository.saveEdit(edit, changed)
            val after = repository.loadWorkouts()
            sql.execSQL("""CREATE TRIGGER fail_undo BEFORE UPDATE OF deleted_at ON change_log
                BEGIN SELECT RAISE(ABORT,'interrupt'); END""")
            assertThrows(Exception::class.java) { runBlocking { repository.undoWorkout(undo) } }
            assertEquals(after, repository.loadWorkouts())
            assertEquals(1L, db.count("change_log WHERE deleted_at IS NULL"))
            sql.execSQL("DROP TRIGGER fail_undo")
            repository.undoWorkout(undo)
            assertEquals(before, repository.loadWorkouts())
        }
    }

    @Test
    fun logCanExceedACursorWindowAndPreservesOriginalTextAndRecoveryLinks() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val notes = "漢字".repeat(416_667) + "\u0000suffix"
            val partial = """[{},{"name":"Squat","sets":[{"weight":102.0625,"reps":5}]}]"""
            f.sql("INSERT INTO workout_sessions VALUES(1,1700000000000,?,?)", notes, partial)
            f.session(2, "[bad")
            val db = f.cleaned()
            val repository = WorkoutRepository(db)
            val before = repository.loadWorkouts()
            for (id in 1L..2L) {
                val edit = repository.openEdit(id)
                assertTrue(edit.incomplete)
                val undo = repository.saveEdit(edit, edit.draft.copy(notes = "New"))
                val current = repository.loadWorkouts().single { it.id == id }
                assertEquals("New", current.notes)
                assertTrue(current.hasUnreadableDetails)
                repository.undoWorkout(undo)
                assertTrue(before == repository.loadWorkouts())
            }
            assertEquals(2L, db.count("legacy_unreadable WHERE source='workout_sessions' AND workout_id IS NOT NULL"))
            assertEquals(1L, db.count("change_log WHERE length(CAST(before_json AS BLOB))>2500000"))
            assertTrue(ReviewStore(db).read().historyWarning)
        }
    }

    @Test
    fun cleanupIsMandatoryAndInvalidInputAndDamagedUndoNeverChangeHistory() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, lifts)
            val original = WorkoutRepository(f.open())
            val before = original.loadWorkouts()
            assertThrows(IllegalStateException::class.java) { runBlocking { original.openEdit(1) } }
            val db = f.cleaned()
            val repository = WorkoutRepository(db)
            val edit = repository.openEdit(1)
            val lift = edit.draft.exercises.first()
            val invalid = listOf(
                listOf(lift.copy(sets = listOf(DraftSet("95", "")))),
                listOf(lift, lift),
                listOf(lift.copy(sets = lift.sets + lift.sets.first())),
                listOf(lift.copy(sets = edit.draft.exercises.last().sets)),
                emptyList(),
            )
            for (bad in invalid) {
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking { repository.saveEdit(edit, edit.draft.copy(exercises = bad)) }
                }
            }
            assertEquals(0L, db.count("change_log"))
            assertEquals(before, repository.loadWorkouts())
            val undo = repository.saveEdit(edit, edit.draft.copy(notes = "Keep"))
            db.openHelper.writableDatabase.execSQL("UPDATE change_log SET before_json='{}'")
            assertThrows(IllegalStateException::class.java) { runBlocking { repository.undoWorkout(undo) } }
            assertEquals("Keep", repository.loadWorkouts().single().notes)
        }
    }
}
