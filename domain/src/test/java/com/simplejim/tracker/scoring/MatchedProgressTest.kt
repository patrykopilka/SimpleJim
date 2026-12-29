package com.simplejim.tracker.scoring

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MatchedProgressTest {
    private val today = LocalDate.of(2024, 3, 31)
    private val now = today.atTime(15, 0).toInstant(ZoneOffset.UTC)
    private val profile = LifterProfile("M", 58, BigDecimal("217.5"), "lb")
    private val monthAgo = LocalDate.of(2024, 2, 29)

    private fun session(id: Long, day: LocalDate, lb: Double, name: String = "Paused Bench Press", reps: Int = 5) =
        WorkoutSession(
            id, day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), "",
            listOf(WorkoutExercise(name, listOf(WorkoutSet(lb, reps)))),
        )

    private fun timeline(vararg sessions: WorkoutSession, reviews: Map<SetKey, Confirmation> = emptyMap()) =
        foundationalTimeline(sessions.toList(), profile, reviews, now, ZoneOffset.UTC)

    private fun FoundationalTimeline.match(range: StrengthRange?, lift: Lift = Lift.BENCH) =
        recent.lifts[lift]?.let { matched(it.source, range) }

    @Test
    fun latestDayThenHeaviestSetAtEachCutoffEvenWhenTheScoreKeepsAnOlderBest() {
        val log = timeline(
            session(8, today, 500.0).copy(performedAt = now.toEpochMilli() + 1),
            session(3, monthAgo, 205.0, "PAUSED-bench   press"),
            session(7, today.minusDays(4), 220.0),
            session(1, monthAgo.minusDays(2), 235.0),
            session(6, today, 190.0),
            session(5, today, 200.0),
            session(4, monthAgo, 185.0),
        )
        assertEquals(235.0, log.current.lifts.getValue(Lift.BENCH).source.loggedLb, 0.0)
        val work = requireNotNull(log.match(StrengthRange.ONE_MONTH))
        assertEquals(monthAgo, work.earlier.day)
        assertEquals(205.0, work.earlier.loggedLb, 0.0)
        assertEquals(today, work.current.day)
        assertEquals(200.0, work.current.loggedLb, 0.0)
        assertNull(log.match(null))
    }

    @Test
    fun bothWindowsIncludeDayNinetyAndRejectDayNinetyOne() {
        val cutoff = today.minusYears(1)
        fun match(thenAge: Long, nowAge: Long) = timeline(
            session(1, cutoff.minusDays(thenAge), 155.0),
            session(2, today.minusDays(nowAge), 165.0),
        ).match(StrengthRange.ONE_YEAR)
        assertEquals(cutoff.minusDays(90), requireNotNull(match(90, 90)).earlier.day)
        assertNull(match(91, 90))
        assertNull(match(90, 91))
    }

    @Test
    fun aComparisonRequiresAnotherWorkoutDayAfterTheCutoff() {
        val log = timeline(
            session(1, monthAgo.minusDays(2), 150.0),
            session(2, monthAgo, 160.0),
            session(3, monthAgo, 170.0),
        )
        assertNull(log.match(StrengthRange.ONE_MONTH))
        assertEquals(150.0, requireNotNull(log.match(StrengthRange.ALL_TIME)).earlier.loggedLb, 0.0)
        val sameDay = timeline(session(1, today, 150.0), session(2, today, 160.0))
        assertNull(sameDay.match(StrengthRange.ALL_TIME))
    }

    @Test
    fun sameTargetDifferentVariantRepsOrReviewDoesNotQualify() {
        val log = timeline(
            session(1, monthAgo, 170.0, "Sumo Deadlift"),
            session(2, monthAgo, 160.0, "Deadlift"),
            session(3, monthAgo, 150.0, "Conventional Deadlift", 4),
            session(4, monthAgo, 140.0, "Conventional Deadlift"),
            session(5, monthAgo, 130.0, "Conventional Deadlift"),
            session(6, today, 200.0, "Conventional Deadlift"),
            reviews = mapOf(
                SetKey(1, 0, 0) to Confirmation(true),
                SetKey(2, 0, 0) to Confirmation(true),
                SetKey(3, 0, 0) to Confirmation(true),
                SetKey(5, 0, 0) to Confirmation(true, true),
                SetKey(6, 0, 0) to Confirmation(true),
            ),
        )
        assertNull(log.match(StrengthRange.ONE_MONTH, Lift.DEADLIFT))
        assertNull(log.match(StrengthRange.ALL_TIME, Lift.DEADLIFT))
    }

    @Test
    fun allUsesFirstMatchingWorkAndKeepsPerHandLoadOnAConvertedSource() {
        val firstMatch = today.minusYears(6)
        val log = timeline(
            session(1, firstMatch.minusDays(5), 100.0),
            session(2, firstMatch, 50.0, "Dumbbell Bench Press"),
            session(3, firstMatch, 55.0, "Dumbbell Bench Press"),
            session(4, today.minusYears(5), 65.0, "Dumbbell Bench Press"),
            session(5, today, 80.0, "Dumbbell Bench Press"),
        )
        val match = requireNotNull(log.match(StrengthRange.ALL_TIME))
        assertEquals(firstMatch, match.earlier.day)
        assertEquals(55.0, match.earlier.loggedLb, 0.0)
        assertEquals(80.0, match.current.loggedLb, 0.0)
        assertEquals(65.0, requireNotNull(log.match(StrengthRange.FIVE_YEARS)).earlier.loggedLb, 0.0)
    }

    @Test
    fun onlyTheRecentVariationGetsMatchedWorkBesideAnAllTimeDirectRecord() {
        val log = timeline(
            session(1, today.minusDays(120), 210.0),
            session(2, monthAgo, 75.0, "Dumbbell Bench Press"),
            session(3, today, 80.0, "Dumbbell Bench Press"),
        )
        val direct = log.current.lifts.getValue(Lift.BENCH).source
        assertEquals(Lift.BENCH, direct.movement)
        assertNull(log.matched(direct, StrengthRange.ONE_MONTH))
        assertEquals(Variation.DUMBBELL_BENCH, log.recent.lifts.getValue(Lift.BENCH).source.movement)
        val match = requireNotNull(log.match(StrengthRange.ONE_MONTH))
        assertEquals(75.0, match.earlier.loggedLb, 0.0)
        assertEquals(80.0, match.current.loggedLb, 0.0)
    }

    @Test
    fun anOlderRecordForTheSameExerciseDoesNotDuplicateRecentMatchedWork() {
        val log = timeline(
            session(1, today.minusYears(1), 255.0),
            session(2, monthAgo, 215.0),
            session(3, today, 225.0),
        )
        val record = log.current.lifts.getValue(Lift.BENCH).source
        assertEquals(255.0, record.loggedLb, 0.0)
        assertNull(log.matched(record, StrengthRange.ONE_MONTH))
        val match = requireNotNull(log.match(StrengthRange.ONE_MONTH))
        assertEquals(215.0, match.earlier.loggedLb, 0.0)
        assertEquals(225.0, match.current.loggedLb, 0.0)
    }

    @Test
    fun pullUpsUseAddedLoadIncludingZeroAndIgnoreExcludedAndFutureWork() {
        val log = timeline(
            session(1, monthAgo, 0.0, "Pull-Up"),
            session(2, today.minusDays(3), 10.0, "Pull Up"),
            session(3, today, 30.0, "Pull Up"),
            session(4, today.plusDays(1), 50.0, "Pull Up"),
            reviews = mapOf(SetKey(3, 0, 0) to Confirmation(false)),
        )
        val match = requireNotNull(log.match(StrengthRange.ONE_MONTH, Lift.PULL_UP))
        assertEquals(0.0, match.earlier.loggedLb, 0.0)
        assertEquals(10.0, match.current.loggedLb, 0.0)
    }
}
