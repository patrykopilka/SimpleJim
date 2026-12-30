package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.SetKey
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetPositionTest {
    @Test
    fun reorderedSetsKeepTheirReviewsAndAReusedPositionStartsUnreviewed() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            fixture.session(1, """[{"name":"Squat","sets":[{"weight":100,"reps":5},{"weight":150,"reps":5}]}]""")
            val db = fixture.open()
            val repository = WorkoutRepository(db)
            val store = ReviewStore(db)
            val (light, heavy) = repository.loadWorkouts().single().exercises.single().sets
            val heavyId = requireNotNull(heavy.setId)
            val met = Confirmation(true)
            val tested = Confirmation(true, true)
            store.updateSet(1, requireNotNull(light.setId), met)
            store.updateSet(1, heavyId, tested)

            // Model future edits directly in the fixture. Swap positions without a spare slot.
            val sql = db.openHelper.writableDatabase
            sql.execSQL("UPDATE set_entry SET position=1-position")
            val swapped = repository.loadWorkouts()
            assertEquals(listOf(heavy, light), swapped.single().exercises.single().sets)
            assertEquals(
                mapOf(SetKey(1, 0, 0) to tested, SetKey(1, 0, 1) to met),
                store.read().confirmations(swapped),
            )

            // Retain the old row for undo. Its replacement has the same input as the other live set.
            val replacementId = UUID.randomUUID().toString()
            sql.execSQL("UPDATE set_entry SET deleted_at=updated_at+1 WHERE id=?", arrayOf(heavyId))
            sql.execSQL(
                """INSERT INTO set_entry (id,workout_exercise_id,position,load_thousandths,load_unit,
                       reps,warm_up,done,created_at,updated_at)
                   SELECT ?,workout_exercise_id,position,100000,'lb',5,0,1,deleted_at,deleted_at
                   FROM set_entry WHERE id=?""",
                arrayOf(replacementId, heavyId),
            )
            val reopened = fixture.open()
            val history = WorkoutRepository(reopened)
            val active = history.loadWorkouts()
            assertEquals(listOf(light.copy(setId = replacementId), light), active.single().exercises.single().sets)
            assertEquals(100.0, history.loadStrengthHistory().getValue("squat").heaviestActual.load.value, 0.0)
            val reviews = ReviewStore(reopened)
            val remaining = mapOf(SetKey(1, 0, 1) to met)
            val snapshot = reviews.read()
            assertEquals(remaining, snapshot.confirmations(active))
            assertEquals(remaining, snapshot.confirmations(swapped))
            assertThrows(IllegalStateException::class.java) {
                runBlocking { reviews.updateSet(1, heavyId, Confirmation(false)) }
            }
            reopened.openHelper.readableDatabase.query(
                "SELECT position, technique_ok, to_failure FROM set_entry WHERE id=? AND deleted_at IS NOT NULL",
                arrayOf(heavyId),
            ).use { row ->
                check(row.moveToFirst())
                assertEquals(0, row.getInt(0))
                assertEquals(1, row.getInt(1))
                assertEquals(1, row.getInt(2))
            }
        }
    }
}
