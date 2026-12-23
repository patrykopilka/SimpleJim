package com.simplejim.tracker.scoring

import com.simplejim.tracker.data.WorkoutExercise
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.data.WorkoutSet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationalHistoryTest {
    private val kgPerLb = 0.45359237
    private val athlete = Athlete(Sex.MALE, 58, 217.5 * kgPerLb)
    private val zone = ZoneId.of("America/New_York")
    private val now = Instant.parse("2025-03-11T02:30:00Z")
    private val today = LocalDate.of(2025, 3, 10)
    private val tested = Confirmation(standardMet = true, testedToFailure = true)

    private fun exercise(name: String, pounds: Double, reps: Int = 1) =
        WorkoutExercise(name, listOf(WorkoutSet(pounds, reps)))

    private fun session(id: Long, daysAgo: Long, vararg exercises: WorkoutExercise) = WorkoutSession(
        id, today.minusDays(daysAgo).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
        notes = "", exercises = exercises.toList(),
    )

    private fun history(vararg sessions: WorkoutSession, confirmations: Map<SetKey, Confirmation> = emptyMap()) =
        FoundationalHistory(sessions.toList(), athlete, now, zone, confirmations)

    @Test
    fun twoEightyPoundDumbbellsForFiveRepsGiveIntermediateChestWithoutPrematureRounding() {
        val result = history(session(1, 0, exercise("Dumbbell Bench Press", 80.0, 5))).asOf()
        val bench = result.lifts.getValue(Lift.BENCH)
        assertEquals(218.25396825, bench.maxKg / kgPerLb, 1e-7)
        assertEquals(82.29, bench.score, 0.01)
        assertEquals(Conversion(0.84, 0), bench.conversion)
        assertEquals(StrengthLevel.INTERMEDIATE, bench.level)
        assertTrue(bench.effortUnknown)
        val chest = requireNotNull(result.ratings.groups[StrengthGroup.CHEST])
        assertTrue(chest.estimated && chest.provisional)
        assertEquals(bench.score, chest.score, 0.0)
        assertNull(result.ratings.overall)
    }

    @Test
    fun allEightDirectLiftsAreScoredAndArmsAreKeptSeparateFromOverall() {
        val main = session(
            1, 2, exercise("Back Squat", 386.0), exercise("Sumo Deadlift", 448.0),
            exercise("Paused Bench Press", 265.0), exercise("Strict Standing Overhead Press", 172.0),
            exercise("Strict Barbell Row", 217.5), exercise("Weighted Pull-Up", 56.0),
        )
        val arms = session(2, 0, exercise("Strict Barbell Curl", 133.0), exercise("Close-Grip Bench Press", 249.0))
        val result = history(arms, main).asOf()
        assertEquals(8, result.lifts.size)
        assertTrue(result.ratings.groups.values.all { it != null })
        assertTrue(result.lifts.values.none { it.substituted })
        assertTrue(result.lifts.values.all { it.score in 99.5..100.5 })
        assertTrue(result.lifts.getValue(Lift.ROW).estimatedBenchmark)
        assertEquals(273.5, result.lifts.getValue(Lift.PULL_UP).maxKg / kgPerLb, 1e-9)
        assertTrue(requireNotNull(result.ratings.groups[StrengthGroup.ARMS]).estimated)
        assertEquals(history(main).asOf().ratings.overall, result.ratings.overall)
        assertEquals(100.0, requireNotNull(result.ratings.overall).score, 0.2)
    }

    @Test
    fun onlyConfirmedGenericSetsCountAndUnreviewedEffortIsUnknown() {
        val workout = session(
            1, 0, WorkoutExercise("Barbell Bench Press", listOf(WorkoutSet(315.0, 1), WorkoutSet(190.0, 5))),
            exercise("Standing Overhead Press", 125.0, 6), exercise("Strict Curl", 80.0),
        )
        val original = history(workout).asOf()
        assertEquals(setOf(Lift.STRICT_CURL), original.lifts.keys)
        assertTrue(original.lifts.getValue(Lift.STRICT_CURL).effortUnknown)
        val result = history(workout, confirmations = mapOf(
            SetKey(1, 0, 1) to tested, SetKey(1, 1, 0) to tested, SetKey(1, 2, 0) to Confirmation(false),
        )).asOf()
        assertEquals(setOf(Lift.BENCH, Lift.OVERHEAD_PRESS), result.lifts.keys)
        val bench = result.lifts.getValue(Lift.BENCH)
        assertEquals(SetKey(1, 0, 1), bench.source.key)
        assertFalse(bench.effortUnknown)
        val press = result.lifts.getValue(Lift.OVERHEAD_PRESS)
        assertEquals(6, press.source.reps)
        assertFalse(press.effortUnknown)
    }

    @Test
    fun legacyBenchUsesSavedSessionIdentityRatherThanWorkoutDateAndPreservesSetReviews() {
        val existing = session(10, 5, WorkoutExercise("Bench Press", listOf(WorkoutSet(215.0, 1), WorkoutSet(195.0, 1))))
        val backdated = session(11, 20, exercise("Bench Press", 315.0))
        val sessions = listOf(existing, backdated)
        fun log(reviews: Map<SetKey, Confirmation>) =
            FoundationalHistory(sessions, athlete, now, zone, reviews, legacyBenchSessionIds = setOf(10L))

        val automatic = log(emptyMap())
        val bench = automatic.asOf().lifts.getValue(Lift.BENCH)
        assertEquals(SetKey(10, 0, 0), bench.source.key)
        assertEquals("Bench Press", bench.source.name)
        assertTrue(bench.effortUnknown)
        assertEquals(Confirmation(), bench.source.confirmation)
        assertNull(automatic.asOf(today.minusDays(6)).lifts[Lift.BENCH])
        assertEquals(today.minusDays(5), automatic.firstRatings().getValue(StrengthGroup.CHEST).day)

        val reviewed = log(mapOf(
            SetKey(10, 0, 0) to Confirmation(false), SetKey(10, 0, 1) to tested, SetKey(11, 0, 0) to tested,
        )).asOf().lifts.getValue(Lift.BENCH)
        assertEquals(SetKey(10, 0, 1), reviewed.source.key)
        assertFalse(reviewed.effortUnknown)
    }

    @Test
    fun historicalPressAndStrictRowKeepTheirSourceNamesDespiteCatalogAliases() {
        val workout = session(
            1, 0, exercise("Military Press", 135.0), exercise("Pendlay Row", 155.0),
            exercise("Barbell Row", 225.0), exercise("Bent Over Row", 265.0),
        )
        val result = history(workout, confirmations = mapOf(SetKey(1, 2, 0) to tested, SetKey(1, 3, 0) to tested)).asOf()
        assertEquals("Military Press", result.lifts.getValue(Lift.OVERHEAD_PRESS).source.name)
        assertEquals("Pendlay Row", result.lifts.getValue(Lift.ROW).source.name)
    }

    @Test
    fun knownHexBarHeightConvertsToDeadliftAndUnknownHeightNeverCompetes() {
        val unknown = session(1, 2, exercise("Hex Bar Deadlift", 500.0))
        val low = session(2, 1, exercise("Hex Bar Deadlift (Low Handles)", 324.0))
        val high = session(3, 0, exercise("Hex Bar Deadlift (High Handles)", 345.0))
        assertTrue(history(unknown).asOf().lifts.isEmpty())
        for (known in listOf(low, high)) {
            val result = history(unknown, known).asOf()
            assertEquals(300.0, result.lifts.getValue(Lift.DEADLIFT).maxKg / kgPerLb, 1e-9)
            assertTrue(requireNotNull(result.ratings.groups[StrengthGroup.GLUTES_HAMSTRINGS]).estimated)
            assertNull(result.ratings.groups[StrengthGroup.BACK])
        }
    }

    @Test
    fun squatWarmupDoesNotOverrideTheWorkingSet() {
        val sets = listOf(WorkoutSet(45.0, 5), WorkoutSet(275.0, 6))
        val squat = history(session(1, 0, WorkoutExercise("Squat", sets))).asOf().lifts.getValue(Lift.SQUAT)
        assertEquals(SetKey(1, 0, 1), squat.source.key)
        assertEquals(324.68, squat.maxKg / kgPerLb, 0.01)
    }

    @Test
    fun pausedBenchUsesTheEightRepSetAndKeepsItsEffortReview() {
        val sets = listOf(WorkoutSet(135.0, 5), WorkoutSet(185.0, 3), WorkoutSet(225.0, 8))
        val workout = session(1, 0, WorkoutExercise("Paused Bench Press", sets))
        val key = SetKey(1, 0, 2)
        val bench = history(workout, confirmations = mapOf(key to tested)).asOf().lifts.getValue(Lift.BENCH)
        assertEquals(key, bench.source.key)
        assertEquals(106.39, bench.score, 0.01)
        assertEquals(8, bench.source.reps)
        assertFalse(bench.effortUnknown)
    }

    @Test
    fun recentShortSetWithinFivePercentWinsAcrossWorkoutDays() {
        val short = session(1, 90, exercise("Back Squat", 190.0, 5))
        val long = session(2, 0, exercise("Back Squat", 190.0, 6))
        val stale = session(3, 91, exercise("Back Squat", 300.0))
        val ignored = session(4, 0, exercise("Back Squat", 400.0, 11))
        val withShort = history(ignored, stale, long, short).asOf()
        assertEquals(1L, withShort.lifts.getValue(Lift.SQUAT).source.key.sessionId)
        val without = history(stale, long, ignored).asOf()
        assertEquals(2L, without.lifts.getValue(Lift.SQUAT).source.key.sessionId)
    }

    @Test
    fun shortSetWinsAtExactlyFivePercentButNotBeyond() {
        val long = session(1, 0, exercise("Squat", 120.0, 7)) // Estimates 146 lb, with a 138.7 lb cutoff.
        fun winner(single: Double) = history(long, session(2, 0, exercise("Squat", single)))
            .asOf().lifts.getValue(Lift.SQUAT).source.key.sessionId

        assertEquals(2L, winner(138.7))
        assertEquals(1L, winner(138.69))
    }

    @Test
    fun staleBenchKeepsTheHigherTenRepEstimateFromTheLastFreshDay() {
        val sets = listOf(WorkoutSet(200.0, 1), WorkoutSet(170.0, 10))
        val log = history(session(1, 181, WorkoutExercise("Paused Bench Press", sets)))
        fun bench(age: Long) = log.asOf(today.minusDays(181 - age)).lifts[Lift.BENCH]

        val fresh = requireNotNull(bench(90))
        assertEquals(10, fresh.source.reps)
        assertEquals(226.67, fresh.maxKg / kgPerLb, 0.01)
        assertFalse(fresh.stale)
        for (age in listOf(91L, 180L)) {
            val stale = requireNotNull(bench(age))
            assertTrue(stale.stale)
            assertEquals(fresh.source, stale.source)
            assertEquals(fresh.score, stale.score, 0.0)
        }
        assertNull(bench(181))
    }

    @Test
    fun anOlderRecordCannotReturnWhenTheMostRecentSessionGoesStale() {
        val log = history(
            session(1, 161, exercise("Paused Bench Press", 225.0)),
            session(2, 91, exercise("Paused Bench Press", 200.0)),
        )
        fun bench(daysAgo: Long) = log.asOf(today.minusDays(daysAgo)).lifts.getValue(Lift.BENCH)

        assertEquals(225.0, bench(71).maxKg / kgPerLb, 1e-9)
        assertEquals(200.0, bench(1).maxKg / kgPerLb, 1e-9)
        assertEquals(bench(1).source, bench(0).source)
        assertTrue(bench(0).stale)
    }

    @Test
    fun latestStaleDayWinsEvenIfItsOnlyResultIsALongerSet() {
        val log = history(
            session(1, 120, exercise("Paused Bench Press", 225.0)),
            session(2, 91, exercise("Paused Bench Press", 150.0, 8)),
        )
        val lastFresh = log.asOf(today.minusDays(1)).lifts.getValue(Lift.BENCH)
        val stale = log.asOf().lifts.getValue(Lift.BENCH)
        assertFalse(lastFresh.stale)
        assertEquals(2L, lastFresh.source.key.sessionId)
        assertEquals(lastFresh.copy(stale = true), stale)
    }

    @Test
    fun staleSubstitutionUsesTheHighestEstimateFromTheLatestDay() {
        val log = history(
            session(1, 120, exercise("Dumbbell Bench Press", 110.0)),
            session(2, 91, exercise("Dumbbell Bench Press", 80.0)),
            session(3, 91, exercise("Dumbbell Bench Press", 75.0, 10)),
        )
        val bench = log.asOf().lifts.getValue(Lift.BENCH)
        assertTrue(bench.substituted && bench.stale)
        assertEquals(3L, bench.source.key.sessionId)
        assertEquals(200 / 0.84, bench.maxKg / kgPerLb, 1e-9)
    }

    @Test
    fun standInsCompareEstimatesAfterConversion() {
        val log = history(
            session(1, 0, exercise("Low Handle Trap Bar Deadlift", 324.0)),
            session(2, 0, exercise("High Handle Trap Bar Deadlift", 270.0, 10)),
        )
        // 324 vs 360 lb before conversion, 300 vs 313 lb after conversion.
        val deadlift = log.asOf().lifts.getValue(Lift.DEADLIFT)
        assertEquals(1L, deadlift.source.key.sessionId)
        assertEquals(300.0, deadlift.maxKg / kgPerLb, 1e-9)
    }

    @Test
    fun everyCutoffRecomputesFreshnessAndPrefersEvenAStaleDirectSetOverAConversion() {
        val performed = today.minusDays(181)
        val log = history(
            session(5, 14, exercise("Dumbbell Bench Press", 80.0, 5)),
            session(1, 181, exercise("Paused Bench Press", 135.0)),
        )
        fun bench(days: Long) = log.asOf(performed.plusDays(days)).lifts[Lift.BENCH]
        assertNull(bench(-1))
        assertFalse(requireNotNull(bench(90)).stale)
        assertTrue(requireNotNull(bench(91)).stale)
        assertFalse(requireNotNull(bench(180)).substituted)
        assertTrue(requireNotNull(bench(181)).substituted)
        val first = log.firstRatings().getValue(StrengthGroup.CHEST)
        assertEquals(performed, first.day)
        assertTrue(first.sources.single().usesCurrentProfileForPastSet)
        assertEquals(1L, first.sources.single().source.key.sessionId)
    }

    @Test
    fun onlyAFreshConversionBesideAStaleDirectScoreAppearsAndNeverAffectsRatings() {
        val direct = session(
            1, 160, exercise("Paused Bench Press", 200.0), exercise("Squat", 275.0), exercise("Pendlay Row", 145.0),
        )
        val prior = history(direct).asOf()
        val converted = session(2, 90, exercise("Dumbbell Bench Press", 90.0, 5))
        val result = history(converted, direct).asOf()
        assertTrue(result.lifts.getValue(Lift.BENCH).stale)
        assertEquals(prior.lifts, result.lifts)
        assertTrue(prior.ratings.overall != null)
        assertEquals(prior.ratings, result.ratings)
        val alternative = result.freshAlternatives.getValue(Lift.BENCH)
        assertTrue(alternative.substituted && !alternative.stale && alternative.effortUnknown)
        assertEquals(Conversion(0.84, 0), alternative.conversion)
        assertEquals(history(converted).asOf().lifts.getValue(Lift.BENCH), alternative)
        assertTrue(history(converted).asOf().freshAlternatives.isEmpty())
        assertTrue(history(direct, session(3, 91, exercise("Dumbbell Bench Press", 90.0))).asOf()
            .freshAlternatives.isEmpty())
        assertTrue(history(converted, session(3, 90, exercise("Paused Bench Press", 200.0))).asOf()
            .freshAlternatives.isEmpty())
    }

    @Test
    fun sameDayPairUnlocksAnAlternativeOnDay160AndThePrimaryOnDay181() {
        val day = today.minusDays(181)
        val tests = session(1, 181, exercise("Paused Bench Press", 200.0), exercise("Incline Bench Press", 160.0))
        val review = mapOf(SetKey(1, 0, 0) to tested, SetKey(1, 1, 0) to tested)
        // Saving this workout today must not place it before its actual performance date.
        val incline = session(now.toEpochMilli(), 21, exercise("Incline Bench Press", 170.0))
        val log = history(incline, tests, confirmations = review)
        assertTrue(log.asOf(day.plusDays(159)).freshAlternatives.isEmpty())
        val alternative = log.asOf(day.plusDays(160)).freshAlternatives.getValue(Lift.BENCH)
        assertEquals(day.plusDays(160), alternative.source.day)
        assertEquals(Conversion(0.81, 1), alternative.conversion)
        assertEquals(170 / 0.81, alternative.maxKg / kgPerLb, 1e-9)
        for (age in listOf(160L, 180L)) {
            val snapshot = log.asOf(day.plusDays(age))
            val primary = snapshot.lifts.getValue(Lift.BENCH)
            assertTrue(primary.stale && !primary.substituted)
            assertEquals(200.0, primary.maxKg / kgPerLb, 1e-9)
            assertEquals(alternative, snapshot.freshAlternatives[Lift.BENCH])
        }
        assertEquals(alternative, log.asOf().lifts.getValue(Lift.BENCH))
        assertTrue(log.asOf().freshAlternatives.isEmpty())
        // Retaining calibration must not retain either old performance.
        assertTrue(history(tests, confirmations = review).asOf().lifts.isEmpty())
        assertTrue(history(incline, tests).asOf(day.plusDays(160)).freshAlternatives.isEmpty())
    }

    @Test
    fun laterTestsCannotChangeTheRatioOfAnEarlierAlternative() {
        val tests = session(1, 180, exercise("Paused Bench Press", 200.0), exercise("Incline Bench Press", 160.0))
        val incline = session(2, 20, exercise("Incline Bench Press", 170.0))
        val later = session(3, 1, exercise("Paused Bench Press", 200.0), exercise("Incline Bench Press", 180.0))
        val reviews = listOf(1L, 3L).flatMap { id -> listOf(SetKey(id, 0, 0), SetKey(id, 1, 0)) }
            .associateWith { tested }
        val log = history(later, incline, tests, confirmations = reviews)
        val cutoff = today.minusDays(20)
        val snapshot = log.asOf(cutoff)
        assertEquals(Conversion(0.81, 1), snapshot.freshAlternatives.getValue(Lift.BENCH).conversion)
        assertEquals(history(incline, tests, confirmations = reviews).asOf(cutoff), snapshot)
        assertTrue(log.asOf().freshAlternatives.isEmpty())
    }

    @Test
    fun calibratedOnlyVariationRequiresBothConfirmationsAndExpiresFromTheLaterTest() {
        val day = today.minusDays(394)
        val direct = session(1, 394, exercise("Paused Bench Press", 200.0))
        val inclineTest = session(2, 366, exercise("Incline Bench Press", 160.0))
        val later = session(3, 219, exercise("Incline Bench Press", 170.0))
        val latest = session(4, 1, exercise("Incline Bench Press", 175.0))
        fun log(first: Confirmation, second: Confirmation) = history(
            later, direct, inclineTest, latest,
            confirmations = mapOf(SetKey(1, 0, 0) to first, SetKey(2, 0, 0) to second),
        )
        val whenExpired = day.plusDays(181)
        for (incomplete in listOf(Confirmation(true), Confirmation(testedToFailure = true))) {
            assertTrue(log(incomplete, tested).asOf(whenExpired).lifts.isEmpty())
            assertTrue(log(tested, incomplete).asOf(whenExpired).lifts.isEmpty())
        }
        val confirmed = log(tested, tested)
        assertFalse(confirmed.asOf(day.plusDays(180)).lifts.getValue(Lift.BENCH).substituted)
        for (elapsed in listOf(181L, 208L)) {
            val bench = confirmed.asOf(day.plusDays(elapsed)).lifts.getValue(Lift.BENCH)
            assertEquals(Conversion(0.81, 1), bench.conversion)
            assertEquals(170 / 0.81, bench.maxKg / kgPerLb, 1e-9)
        }
        val last = confirmed.asOf(today.minusDays(1)).lifts.getValue(Lift.BENCH)
        assertEquals(Conversion(0.81, 1), last.conversion)
        assertEquals(175 / 0.81, last.maxKg / kgPerLb, 1e-9)
        assertTrue(confirmed.asOf().lifts.isEmpty())
    }

    @Test
    fun calibrationPrefersShortTestsOnlyWhenCloseEnoughOnBothSidesOfThePair() {
        fun conversion(bench: Double, incline: Double, extraTest: WorkoutSession): Conversion? {
            val log = history(
                session(1, 181, exercise("Paused Bench Press", bench)),
                extraTest,
                session(2, 153, exercise("Incline Bench Press", incline)),
                session(4, 6, exercise("Incline Bench Press", 155.0)),
                confirmations = (1L..3L).associate { SetKey(it, 0, 0) to tested },
            )
            return log.asOf().lifts[Lift.BENCH]?.conversion
        }
        // Selecting either higher ten-rep estimate moves its pair outside the accepted band.
        val longBench = session(3, 181, exercise("Paused Bench Press", 190.0, 10))
        val longIncline = session(3, 153, exercise("Incline Bench Press", 160.0, 10))
        assertEquals(Conversion(0.81, 1), conversion(245.0, 150.0, longBench))
        assertNull(conversion(200.0, 175.0, longIncline))
        assertEquals(Conversion(0.81, 1), conversion(210.0, 210.0, longIncline))
    }

    @Test
    fun medianCalibrationUsesTotalLoadsAndOnlyRawTestsForItsOwnVariation() {
        val sessions = arrayOf(
            session(1, 193, exercise("Paused Bench Press", 200.0)),
            session(2, 190, exercise("Paused Bench Press", 200.0)),
            session(3, 179, exercise("Dumbbell Bench Press", 80.0)),
            session(4, 178, exercise("Dumbbell Bench Press", 90.0)),
            session(5, 1, exercise("Dumbbell Bench Press", 100.0), exercise("Smith Bench Press", 400.0)),
        )
        val log = history(*sessions, confirmations = (1L..4L).associate { SetKey(it, 0, 0) to tested })
        val result = log.asOf().lifts.getValue(Lift.BENCH)
        assertEquals(2, requireNotNull(result.conversion).confirmedPairs)
        assertEquals(0.85, result.conversion.ratio, 1e-9)
        assertEquals(200.0 / 0.85, result.maxKg / kgPerLb, 1e-9)
    }

    @Test
    fun threeConversionsKeepIndividualScoresAndSuppressOnlyOverall() {
        val workout = session(
            1, 0, exercise("Low Handle Trap Bar Deadlift", 324.0), exercise("Chin-ups", 20.0, 5),
            exercise("Dumbbell Bench Press", 80.0), exercise("Front Squat", 180.0),
        )
        val result = history(workout).asOf()
        assertEquals(setOf(Lift.DEADLIFT, Lift.BENCH, Lift.PULL_UP), result.lifts.keys)
        assertEquals(300.0, result.lifts.getValue(Lift.DEADLIFT).maxKg / kgPerLb, 1e-9)
        val pull = result.lifts.getValue(Lift.PULL_UP)
        assertEquals(237.5 * (1.0 + 5.0 / 30 + 36.0 / 32) / 2 / 1.03, pull.maxKg / kgPerLb, 1e-9)
        assertNull(result.ratings.overall)
        assertEquals(3, result.ratings.groups.values.filterNotNull().size)
    }

    @Test
    fun localDaysExcludeFutureAndUnreadableRecordsAndKeepTheFirstRatedDayForEachGroup() {
        val squat = session(1, 1, exercise("Back Squat", 150.0))
        val later = session(2, 1, exercise("Back Squat", 195.0))
        val curl = session(3, 0, exercise("Strict Curl", 65.0)).copy(performedAt = now.toEpochMilli())
        val future = session(4, 0, exercise("Deadlift", 220.0)).copy(performedAt = now.plusSeconds(1).toEpochMilli())
        val bad = session(5, 2, exercise("Deadlift", 250.0)).copy(hasUnreadableDetails = true)
        val log = history(curl, future, later, bad, squat)
        assertEquals(today, log.today)
        assertEquals(setOf(Lift.SQUAT), log.asOf(today.minusDays(1)).lifts.keys)
        val first = log.firstRatings()
        assertEquals(setOf(StrengthGroup.QUADS, StrengthGroup.ARMS), first.keys)
        assertEquals(today, first.getValue(StrengthGroup.ARMS).day)
        assertEquals(2L, first.getValue(StrengthGroup.QUADS).sources.single().source.key.sessionId)
        assertEquals(log.asOf(), history(squat, later, curl).asOf())
    }

    @Test
    fun underageAndEmptyHistoriesHaveNoCompetitorScores() {
        val workout = session(1, 0, exercise("Deadlift", 235.0))
        val junior = FoundationalHistory(listOf(workout), athlete.copy(age = 17), now, zone)
        assertEquals(history().asOf(), junior.asOf())
        assertTrue(junior.firstRatings().isEmpty())
        assertTrue(junior.asOf().ratings.groups.values.all { it == null })
        assertNull(junior.asOf().ratings.overall)
    }
}
