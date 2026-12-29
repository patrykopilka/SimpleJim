package com.simplejim.tracker.scoring

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import java.time.Instant
import java.time.ZoneId
import kotlin.math.cbrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthBestsTest {
    private val athlete = Athlete(Sex.MALE, 58, 217.5 * 0.45359237)
    private val zone = ZoneId.of("America/New_York")
    private val now = Instant.parse("2025-03-11T02:30:00Z")
    private val today = now.atZone(zone).toLocalDate()

    private fun exercise(name: String, pounds: Double, reps: Int = 1) =
        WorkoutExercise(name, listOf(WorkoutSet(pounds, reps)))

    private fun session(id: Long, daysAgo: Long, vararg exercises: WorkoutExercise) = WorkoutSession(
        id, today.minusDays(daysAgo).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
        notes = "", exercises = exercises.toList(),
    )

    private fun bests(vararg sessions: WorkoutSession) =
        FoundationalHistory(sessions.toList(), athlete, now, zone).bestAsOf()

    private fun assertBoth(lift: Lift, expected: SetKey, vararg sessions: WorkoutSession) {
        val result = bests(*sessions)
        assertEquals(expected, result.allTime.lifts.getValue(lift).source.key)
        assertEquals(expected, result.recent.lifts.getValue(lift).source.key)
    }

    @Test
    fun shortSetPreferenceIncludesFivePercentAcrossExerciseRowsInOneWorkout() {
        val long = exercise("Squat", 120.0, 7) // Estimated max 146 lb, so 95% is 138.7 lb.
        fun workout(single: Double) = session(1, 0, long, exercise("Back Squat", single))

        assertBoth(Lift.SQUAT, SetKey(1, 1, 0), workout(138.7))
        assertBoth(Lift.SQUAT, SetKey(1, 0, 0), workout(138.69))
    }

    @Test
    fun weakerShortSetCannotOverrideAnotherWorkoutEvenOnTheSameDay() {
        val single = session(2, 0, exercise("Squat", 142.0))
        for (daysAgo in listOf(0L, 1L)) {
            val better = session(1, daysAgo, exercise("Squat", 120.0, 7))
            assertBoth(Lift.SQUAT, SetKey(1, 0, 0), single, better)
        }
    }

    @Test
    fun variationsCompeteAfterConversionWithinEachWorkoutThenAcrossWorkouts() {
        val low = exercise("Low Handle Trap Bar Deadlift", 324.0)
        val high = exercise("High Handle Trap Bar Deadlift", 270.0, 10)
        // 324 vs 360 lb before conversion, 300 vs 313 lb after conversion.
        assertBoth(Lift.DEADLIFT, SetKey(1, 0, 0), session(1, 0, low, high))
        assertBoth(Lift.DEADLIFT, SetKey(2, 0, 0), session(1, 0, low), session(2, 0, high))
    }

    @Test
    fun directLiftTakesPriorityOnlyWithinItsOwnWindow() {
        val old = session(1, 181, exercise("Paused Bench Press", 180.0))
        val variation = session(2, 0, exercise("Dumbbell Bench Press", 100.0))
        val result = bests(old, variation)
        assertEquals(SetKey(1, 0, 0), result.allTime.lifts.getValue(Lift.BENCH).source.key)
        assertEquals(SetKey(2, 0, 0), result.recent.lifts.getValue(Lift.BENCH).source.key)

        val direct = session(3, 90, exercise("Paused Bench Press", 190.0))
        assertBoth(Lift.BENCH, SetKey(3, 0, 0), old, variation, direct)
    }

    @Test
    fun recentOverallRequiresEveryRegionWithinTheInclusiveCutoff() {
        val squat = session(1, 365, exercise("Squat", 386.0))
        val row = session(2, 91, exercise("Strict Barbell Row", 217.5))
        val bench = session(3, 90, exercise("Paused Bench Press", 265.0))
        val lighter = session(4, 0, exercise("Squat", 193.0))
        val result = bests(squat, row, bench, lighter)
        val overall = requireNotNull(result.allTime.ratings.overall)
        assertEquals(100.0, overall.score, 0.2)
        assertTrue(overall.provisional)
        assertEquals(setOf(Lift.SQUAT, Lift.BENCH), result.recent.lifts.keys)
        assertNull(result.recent.ratings.overall)

        val updated = bests(squat, row, bench, lighter, session(5, 0, exercise("Strict Barbell Row", 108.75)))
        assertEquals(overall, updated.allTime.ratings.overall)
        // Recent squat and row are both half of their all-time bests.
        assertEquals(overall.score * cbrt(0.25), requireNotNull(updated.recent.ratings.overall).score, 1e-9)
    }

    @Test
    fun firstDayAndPastWindowsUseTheWorkoutDateAndExcludeLaterSets() {
        val early = session(1, 300, exercise("Squat", 120.0, 7))
        val sameDay = session(2, 300, exercise("Squat", 142.0))
        val later = session(3, 200, exercise("Squat", 160.0))
        val future = session(4, 0, exercise("Squat", 300.0)).copy(performedAt = now.toEpochMilli() + 1)
        val log = FoundationalHistory(listOf(future, later, sameDay, early), athlete, now, zone)
        val first = log.firstRatings().getValue(StrengthGroup.QUADS)
        assertEquals(today.minusDays(300), first.day)
        assertEquals(SetKey(1, 0, 0), first.sources.single().source.key)
        assertTrue(log.bestAsOf(first.day.minusDays(1)).allTime.lifts.isEmpty())
        val previous = log.bestAsOf(first.day.plusDays(90))
        assertEquals(first.sources.single(), previous.recent.lifts[Lift.SQUAT])
        assertEquals(previous.allTime, previous.recent)
        assertTrue(log.bestAsOf(first.day.plusDays(91)).recent.lifts.isEmpty())
        val record = log.bestAsOf().allTime.lifts.getValue(Lift.SQUAT)
        assertEquals(SetKey(3, 0, 0), record.source.key)
        assertTrue(record.usesCurrentProfileForPastSet)
    }

    @Test
    fun reviewsBreakTiesAndExclusionsRecomputeBothScoresWithTheCurrentProfile() {
        val older = session(1, 5, exercise("Squat", 160.0))
        val newer = session(2, 0, exercise("Squat", 160.0))
        val key = SetKey(1, 0, 0)
        val reviewed = mapOf(key to Confirmation(true, true))
        val log = FoundationalHistory(listOf(older, newer), athlete, now, zone, reviewed)
        val best = log.bestAsOf()
        assertEquals(key, best.allTime.lifts.getValue(Lift.SQUAT).source.key)
        assertEquals(best.allTime, best.recent)
        val updated = athlete.copy(age = 45)
        val excluded = FoundationalHistory(
            listOf(newer, older), updated, now, zone, mapOf(key to Confirmation(false)),
        ).bestAsOf()
        val winner = excluded.allTime.lifts.getValue(Lift.SQUAT)
        assertEquals(SetKey(2, 0, 0), winner.source.key)
        assertEquals(expectedMaxKg(Lift.SQUAT, updated), winner.expectedKg)
        assertEquals(excluded.allTime, excluded.recent)
    }

    @Test
    fun recentStandInUsesValidTestPairsEvenWhenTheTestsAreOutsideTheRecentWindow() {
        val direct = session(1, 366, exercise("Paused Bench Press", 200.0))
        val test = session(2, 366, exercise("Incline Bench Press", 160.0))
        val variation = session(3, 2, exercise("Incline Bench Press", 170.0))
        val reviews = listOf(1L, 2L).associate { SetKey(it, 0, 0) to Confirmation(true, true) }
        val log = FoundationalHistory(listOf(direct, test, variation), athlete, now, zone, reviews)
        val before = log.bestAsOf(today.minusDays(1))
        assertEquals(Conversion(0.81, 1), before.recent.lifts.getValue(Lift.BENCH).conversion)
        val after = log.bestAsOf()
        assertTrue(after.recent.lifts.isEmpty())
        assertEquals(SetKey(1, 0, 0), after.allTime.lifts.getValue(Lift.BENCH).source.key)
        assertEquals(before.allTime.lifts, after.allTime.lifts)
    }

    @Test
    fun day160InclineCanScoreRecentlyWhileTheAllTimeBenchRemainsDirect() {
        val day = today.minusDays(251)
        val pair = session(1, 251, exercise("Paused Bench Press", 200.0), exercise("Incline Bench Press", 162.0))
        val incline = session(2, 91, exercise("Incline Bench Press", 180.0))
        val reviews = listOf(0, 1).associate { SetKey(1, it, 0) to Confirmation(true, true) }
        val log = FoundationalHistory(listOf(pair, incline), athlete, now, zone, reviews)
        val direct = log.asOf(day).lifts.getValue(Lift.BENCH)
        assertEquals(SetKey(1, 0, 0), direct.source.key)
        assertTrue(log.bestAsOf(day.plusDays(159)).recent.lifts.isEmpty())
        for (age in listOf(160L, 180L, 181L, 250L)) {
            val results = log.bestAsOf(day.plusDays(age))
            assertEquals(direct, results.allTime.lifts[Lift.BENCH])
            val recent = results.recent.lifts.getValue(Lift.BENCH)
            assertEquals(SetKey(2, 0, 0), recent.source.key)
            assertEquals(Conversion(0.81, 1), recent.conversion)
            assertEquals(180.0 / 0.81, recent.maxKg / 0.45359237, 1e-9)
        }
        // A valid calibration cannot extend the variation's own 90-day window.
        assertTrue(log.bestAsOf().recent.lifts.isEmpty())
        assertEquals(direct, log.asOf().lifts[Lift.BENCH])
    }
}
