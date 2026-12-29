package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.RunningHistory
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.foundationalTimeline
import com.simplejim.tracker.standards.LifterProfile
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScoreMigrationTest {
    @Test fun identicalProfileClockAndInputsKeepStrengthAndRunSourcesAndScores() = runBlocking<Unit> {
        val at = 1_700_000_000_000L
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(at + 1_000)
        val profile = LifterProfile("F", 35, BigDecimal("65"), "kg")
        val bench = """[{"name":"Bench Press","sets":[{"weight":102.0625,"reps":5}]}]"""
        val before = listOf(WorkoutSessionEntity(at, at, "", bench).toDomainModel())
        val choices = mapOf(SetKey(at, 0, 0) to Confirmation(true, true))
        val strength = foundationalTimeline(before, profile, choices, now, zone, setOf(at))
        assertTrue(strength.current.lifts.containsKey(Lift.BENCH))
        val entry = CardioEntry("example", at, "OUTDOOR_RUN", 1500, 5000, "KILOMETER")
        val flags = mapOf(entry.id to RunReview(confirmed = true, allOut = true))
        val runs = RunningHistory(listOf(entry), profile, now, zone, flags).bestAsOf()
        val expected = requireNotNull(runs.allTime)
        ReviewFixture().use { f ->
            f.session(at, bench)
            f.run(entry.id)
            f.preference("set_reviews") { putString("$at/0/0/$at/${102.0625.toBits()}/5/Bench Press", "tested") }
            f.preference("run_reviews") { putStringSet(entry.id, setOf("all_out", "confirmed")) }
            repeat(2) {
                val database = f.open()
                val history = WorkoutRepository(database).loadWorkouts()
                val reviews = ReviewStore(database).read()
                assertFalse(reviews.historyWarning || reviews.setWarning || reviews.runWarning)
                val legacy = history.filter { it.legacyBench }.mapTo(mutableSetOf()) { it.id }
                assertEquals(strength, foundationalTimeline(history, profile, reviews.confirmations(history), now, zone, legacy))
                val scored = RunningHistory(database.cardioDao().entries(), profile, now, zone, reviews.runs).bestAsOf()
                for (actual in listOf(requireNotNull(scored.allTime), requireNotNull(scored.recent))) {
                    assertEquals(expected.entry.id, actual.entry.id)
                    assertEquals(expected.day, actual.day)
                    assertEquals(expected.review, actual.review)
                    assertEquals(expected.t5Seconds, actual.t5Seconds, 0.0)
                    assertEquals(requireNotNull(expected.rating).score, requireNotNull(actual.rating).score, 0.0)
                }
            }
        }
    }
}
