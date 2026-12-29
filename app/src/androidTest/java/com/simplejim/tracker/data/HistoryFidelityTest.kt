package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.DraftValidation
import com.simplejim.tracker.SimpleJimUiState
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.isBackdatedWorkout
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.repeatAsDraft
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.strength.EnteredLoad
import com.simplejim.tracker.strength.LoadUnit
import com.simplejim.tracker.strength.SavedStrengthSet
import com.simplejim.tracker.strength.calculateStrengthHistory
import com.simplejim.tracker.validateForSave
import com.simplejim.tracker.workoutPerformedAt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryFidelityTest {
    private val epoch = 1_700_000_000_000L

    @Test
    fun mixedLoadsMatchTheLegacyNumberReaderInHistoryAndEveryChartRecord() = runBlocking<Unit> {
        val weights = listOf("0.0", "-0.0", "0.009", "0.029", "1.005", "102.0625", "102.3333", "1e16")
        val sets = weights.mapIndexed { i, load -> """{"weight":$load,"reps":${i + 1}}""" }.joinToString()
        val raw = """[{"name":"Pull Ups","sets":[$sets]}]"""
        // Android org.json is the v3 reader. Keep its treatment of signed zero and exponent notation.
        val legacy = JSONArray(raw).getJSONObject(0).getJSONArray("sets")
        val expected = weights.indices.map { (legacy.getJSONObject(it).opt("weight") as Number).toDouble().toBits() }
        ReviewFixture().use { f ->
            f.session(1, raw)
            repeat(2) {
                val repository = WorkoutRepository(f.open())
                val loaded = repository.loadWorkouts().single()
                assertFalse(loaded.hasUnreadableDetails)
                val actual = loaded.exercises.single().sets
                assertEquals(expected, actual.map { it.weight.toBits() })
                val records = repository.loadStrengthHistory().getValue("pull ups").recordsByReps
                assertEquals(expected, weights.indices.map { records.getValue(it + 1).load.value.toBits() })
                assertTrue(records.values.all { it.load.unit == LoadUnit.Pounds })
            }
        }
    }

    @Test
    fun damagedExercisesKeepReadableChartPointsWithoutChangingOtherWorkouts() = runBlocking<Unit> {
        val zone = ZoneId.systemDefault()
        val observations = mutableListOf<SavedStrengthSet>()
        fun record(id: Long, name: String, weight: Double, reps: Int) {
            val day = Instant.ofEpochMilli(epoch + id).atZone(zone).toLocalDate()
            observations += SavedStrengthSet(
                id, epoch + id, name, EnteredLoad(weight, LoadUnit.Pounds), reps, id, day, zone.id,
            )
        }
        ReviewFixture().use { f ->
            val names = listOf("Cable Fly", "  cable   FLY ", "CABLE FLY", "Bench Press", "Paused Bench Press")
            for (id in 1L..50L) {
                val name = names.getOrNull(id.toInt() - 1) ?: if (id % 2 == 0L) " squat " else "SQUAT"
                val weight = 30.0 + id
                record(id, name, weight, 5)
                f.sql(
                    "INSERT INTO workout_sessions VALUES(?,?,?,?)", id, epoch + id, "Note $id",
                    """[{"name":"$name","sets":[{"weight":$weight,"reps":5}]}]""",
                )
            }
            val partial = """[{},{"name":"Squat","sets":[{"reps":9},{"weight":108,"reps":7}]}]"""
            val trailing = """[{"name":"Squat","sets":[{"weight":999,"reps":1}]}] trailing"""
            f.session(51, partial, epoch + 51)
            record(51, "Squat", 108.0, 7)
            f.session(52, trailing, epoch + 52)
            f.session(53, "[]", epoch + 53)
            val charts = calculateStrengthHistory(observations)
            repeat(2) {
                val database = f.open()
                val repository = WorkoutRepository(database)
                val history = repository.loadWorkouts()
                assertEquals((53L downTo 1L).toList(), history.map { it.id })
                assertEquals(listOf(52L, 51L), history.filter { it.hasUnreadableDetails }.map { it.id })
                assertEquals(listOf(4L), history.filter { it.legacyBench }.map { it.id })
                assertTrue(history.first().exercises.isEmpty())
                assertTrue(history[1].exercises.isEmpty())
                assertFalse(SimpleJimUiState(history = history.drop(2)).canRepeatLastWorkout)
                assertTrue(SimpleJimUiState(history = history.drop(3)).canRepeatLastWorkout)
                val saved = history.drop(2).reversed()
                assertEquals(observations.map { it.exerciseName }, saved.map { it.exercises.single().name })
                assertEquals(observations.map { it.performedAt }, saved.map { it.performedAt })
                assertEquals(observations.map { it.sessionId }, saved.map { it.savedAt })
                assertEquals((1..50).map { "Note $it" }, saved.take(50).map { it.notes })
                assertEquals(charts, repository.loadStrengthHistory())
                assertTrue(ReviewStore(database).read().historyWarning)

                val db = database.openHelper.readableDatabase
                db.query(
                    """SELECT e.original_position,s.original_position FROM workout w
                       JOIN workout_exercise e ON e.workout_id=w.id JOIN set_entry s ON s.workout_exercise_id=e.id
                       WHERE w.session_key=51""",
                ).use { row ->
                    assertTrue(row.moveToFirst())
                    assertEquals(1, row.getInt(0))
                    assertEquals(1, row.getInt(1))
                    assertFalse(row.moveToNext())
                }
                db.query("SELECT strength_key FROM exercise ORDER BY strength_key").use { rows ->
                    val definitions = buildList { while (rows.moveToNext()) add(rows.getString(0)) }
                    assertEquals(listOf("bench press", "cable fly", "paused bench press", "squat"), definitions)
                }
                db.query(
                    """SELECT original_key,payload FROM legacy_unreadable
                       WHERE source='workout_sessions' ORDER BY original_key""",
                ).use { rows ->
                    val originals = buildMap {
                        while (rows.moveToNext()) put(rows.getString(0), String(rows.getBlob(1), Charsets.UTF_8))
                    }
                    assertEquals(mapOf("51" to partial, "52" to trailing), originals)
                }
            }
        }
    }

    @Test
    fun repeatingLegacyBenchTodayOrInThePastCannotCopyReviewsOrAssumedTechnique() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val raw = """[
                {"name":"Bench Press","sets":[{"weight":135,"reps":5}]},
                {"name":"Military Press","sets":[{"weight":95,"reps":6}]}
            ]"""
            f.sql("INSERT INTO workout_sessions VALUES(12,?,'Original note',?)", epoch, raw)
            f.preference("set_reviews") { putString("12/0/0/$epoch/${135.0.toBits()}/5/Bench Press", "tested") }
            val database = f.open()
            val repository = WorkoutRepository(database)
            val source = repository.loadWorkouts().single()
            assertTrue(source.legacyBench)
            val zone = ZoneId.of("Europe/Warsaw")
            val tap = Instant.parse("2025-01-14T18:24:32Z")
            val today = tap.atZone(zone).toLocalDate()
            for (day in listOf(today, today.minusDays(2))) {
                val draft = WorkoutDraft(
                    "", source.exercises.mapIndexed { i, exercise -> exercise.repeatAsDraft(i + 1L) }, day,
                )
                val token = repository.writeDraft(repository.readDraft().token, draft).token
                val validated = draft.validateForSave() as DraftValidation.Ready
                val session = WorkoutSession(
                    tap.toEpochMilli(), requireNotNull(workoutPerformedAt(day, tap, zone)), "", validated.exercises,
                    localDate = day, zoneId = zone.id,
                )
                val copy = repository.commitWorkout(session, token, draft).workout
                assertFalse(copy.legacyBench)
                assertEquals(day, copy.localDate)
                assertEquals(day != today, isBackdatedWorkout(copy.savedAt, copy.performedAt))
                assertEquals("", copy.notes)
                assertEquals(listOf("Bench Press", "Overhead Press"), copy.exercises.map { it.name })
                assertEquals(
                    source.exercises.map { it.sets.single().copy(setId = null) },
                    copy.exercises.map { it.sets.single().copy(setId = null) },
                )
            }
            val next = f.open()
            val history = WorkoutRepository(next).loadWorkouts()
            assertEquals(source, history.single { it.id == source.id })
            assertEquals(listOf(source), history.filter { it.legacyBench })
            assertEquals(
                mapOf(SetKey(12, 0, 0) to Confirmation(true, true)),
                ReviewStore(next).read().confirmations(history),
            )
            next.openHelper.readableDatabase.query(
                "SELECT count(DISTINCT workout_exercise_id),count(DISTINCT id) FROM set_entry",
            ).use { row ->
                assertTrue(row.moveToFirst())
                assertEquals(6, row.getInt(0))
                assertEquals(6, row.getInt(1))
            }
        }
    }

    @Test
    fun oversizedMultibyteDraftWithEscapedNulRestoresEveryFieldAfterReopening() = runBlocking<Unit> {
        val notes = "漢字".repeat(416_667) + "\u0000suffix"
        val draft = WorkoutDraft(
            notes,
            listOf(
                DraftExercise(
                    73, "Cable Fly", listOf(DraftSet("00125.500", "09", "first"), DraftSet("", "", "blank")),
                    applyNameMerges = false,
                ),
            ),
            LocalDate.of(2024, 2, 29),
        )
        ReviewFixture().use { f ->
            val payload = WorkoutDraftJson.encode(draft)
            assertTrue(payload.toByteArray().size in 2_500_000..2_501_000)
            assertTrue(payload.contains("\\u0000"))
            f.sql("INSERT INTO workout_draft VALUES(1,17,?)", payload)
            f.sql(
                "INSERT INTO workout_sessions VALUES(1,?,?,?)", epoch, notes,
                """[{"name":"Squat","sets":[{"weight":100,"reps":4}]}]""",
            )
            var initial: DraftToken? = null
            repeat(2) {
                val database = f.open()
                val repository = WorkoutRepository(database)
                val slot = repository.readDraft()
                assertFalse(slot.blocked)
                assertEquals("editing", slot.token.state)
                assertEquals(17L, slot.revision)
                if (initial == null) initial = slot.token
                assertEquals(initial, slot.token)
                assertTrue(slot.draft == draft)
                assertTrue(repository.loadWorkouts().single().notes == notes)
                assertEquals(100.0, repository.loadStrengthHistory().getValue("squat").heaviestActual.load.value, 0.0)
                assertFalse(ReviewStore(database).read().historyWarning)
            }
        }
    }
}
