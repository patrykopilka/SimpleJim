package com.simplejim.tracker.scoring

import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AthleteRatingTest {
    private val profile = LifterProfile("M", 58, "217.5".toBigDecimal(), "lb")
    private val strength = GroupScore(90.0, provisional = false, estimated = true)

    @Test
    fun examplesUseUnroundedScoresAndStrengthLevels() {
        val run = requireNotNull(runningLevel(requireNotNull(profile.adultAthlete()), 1800.0))
        val balanced = requireNotNull(athleteRating(strength, run.score, lowConfidence = false))
        assertEquals(89.04881046, balanced.score, 1e-8)
        assertEquals(StrengthLevel.ADVANCED, balanced.level)
        assertFalse(balanced.provisional)

        val uneven = requireNotNull(athleteRating(strength.copy(score = 120.0), 60.0, lowConfidence = false))
        assertEquals(84.9, uneven.score, 0.1)
        assertEquals(StrengthLevel.INTERMEDIATE, uneven.level)
    }

    @Test
    fun eitherInputCanMakeTheRatingProvisionalAndBothMustBePresent() {
        assertTrue(requireNotNull(athleteRating(strength.copy(provisional = true), 80.0, false)).provisional)
        assertTrue(requireNotNull(athleteRating(strength, 80.0, true)).provisional)
        assertNull(athleteRating(null, 80.0, false))
        assertNull(athleteRating(strength, null, false))
        assertNull(athleteRating(null, null, false))
        assertNull(athleteRating(strength.copy(score = 0.0), 80.0, false))
        assertNull(athleteRating(strength, Double.NaN, false))
    }

    @Test
    fun timelinePairsEachStrengthOverallWithTheRunFromItsOwnWindow() {
        val now = Instant.parse("2026-12-22T12:00:00Z")
        val zone = ZoneOffset.UTC
        fun at(daysAgo: Long) = now.minus(daysAgo, ChronoUnit.DAYS).toEpochMilli()
        fun single(name: String, lb: Double) = WorkoutExercise(name, listOf(WorkoutSet(lb, 1)))
        fun workout(daysAgo: Long, scale: Double) = WorkoutSession(
            daysAgo, at(daysAgo), "", listOf(
                single("Squat", 386.0 * scale), single("Paused Bench Press", 265.0 * scale),
                single("Strict Barbell Row", 217.5 * scale), single("Strict Curl", 300.0),
            ),
        )
        fun run(daysAgo: Long, seconds: Long) =
            CardioEntryEntity("run-$daysAgo", at(daysAgo), "OUTDOOR_RUN", seconds, 5000, "KILOMETER")

        val workouts = listOf(workout(500, 0.75), workout(180, 1.0), workout(10, 0.5))
        val lifting = foundationalTimeline(workouts, profile, emptyMap(), now, zone)
        val olderRuns = listOf(run(500, 2400), run(180, 1800))
        val running = RunningHistory(olderRuns + run(10, 2100), profile, now, zone)
        val timeline = AthleteTimeline(lifting, running)
        fun checkPair(result: AthleteResult, id: String, expectedStrength: Double, expectedRating: Double) {
            assertEquals(id, result.run?.entry?.id)
            assertEquals(expectedStrength, requireNotNull(result.overallStrength).score, 0.1)
            val rating = requireNotNull(result.rating)
            assertEquals(expectedRating, rating.score, 0.1)
            assertTrue(rating.provisional)
        }
        checkPair(timeline.allTime, "run-180", 100.0, 93.85)
        checkPair(timeline.recent, "run-10", 50.0, 59.12)
        checkPair(timeline.past.getValue(StrengthRange.ONE_YEAR), "run-500", 75.0, 65.51)
        assertFalse(timeline.past.containsKey(StrengthRange.ALL_TIME))

        val noRecentRun = AthleteTimeline(lifting, RunningHistory(olderRuns, profile, now, zone))
        assertEquals(timeline.allTime.rating, noRecentRun.allTime.rating)
        assertEquals(lifting.recent.ratings.overall, noRecentRun.recent.overallStrength)
        assertNull(noRecentRun.recent.rating)
    }
}
