package com.simplejim.tracker.standards

import com.simplejim.tracker.data.WorkoutExercise
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.data.WorkoutSet
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthTimelineTest {
    private val now = Instant.parse("2026-12-22T12:00:00Z")
    private val newYork = ZoneId.of("America/New_York")
    private val press = ExerciseTemplate("Press", hasStandards = true, load = LoadConvention.BAR, muscle = Muscle.CHEST)
    private val row = press.copy(name = "Row", muscle = Muscle.BACK)
    private val levels = listOf(20.0, 40.0, 60.0, 80.0, 100.0)
    private val templates = listOf(press, row)
    private val catalog = ExerciseCatalog(
        templates,
        templates.associate { it.name to listOf(StandardRow("M", "lb", "overall", null, levels)) },
    )

    private fun session(id: Long, utc: String, pounds: Double, name: String = "Press", reps: Int = 1) =
        WorkoutSession(id, Instant.parse(utc).toEpochMilli(), "", listOf(WorkoutExercise(name, listOf(WorkoutSet(pounds, reps)))))

    private fun timeline(history: List<WorkoutSession>, at: Instant = now, zone: ZoneId = ZoneOffset.UTC) =
        strengthTimeline(history, catalog, "M", null, at, zone)

    private fun StrengthDashboard.chest() = estimates.getValue(Muscle.CHEST).score

    @Test
    fun calendarCutoffsClampMonthEndsAndLeapDays() {
        val march = LocalDate.of(2024, 3, 31)
        val leapDay = LocalDate.of(2024, 2, 29)
        assertEquals(leapDay, StrengthRange.ONE_MONTH.cutoff(march))
        assertEquals(LocalDate.of(2023, 12, 31), StrengthRange.THREE_MONTHS.cutoff(march))
        assertEquals(LocalDate.of(2023, 9, 30), StrengthRange.SIX_MONTHS.cutoff(march))
        assertEquals(LocalDate.of(2023, 2, 28), StrengthRange.ONE_YEAR.cutoff(leapDay))
        assertEquals(LocalDate.of(2019, 2, 28), StrengthRange.FIVE_YEARS.cutoff(leapDay))
        assertNull(StrengthRange.ALL_TIME.cutoff(march))
    }

    @Test
    fun snapshotsUsePerformanceDatesIncludingBackdatedEntriesAndRetainEarlierRecords() {
        val result = timeline(listOf(
            session(3, "2026-06-22T10:00:00Z", 40.0),
            session(1, "2026-09-22T10:00:00Z", 60.0),
            session(6, "2026-11-22T10:00:00Z", 80.0),
            session(4, "2026-12-22T11:00:00Z", 20.0),
            session(2, "2025-12-22T10:00:00Z", 20.0),
            session(7, "2018-01-01T10:00:00Z", 10.0),
        ))
        assertEquals(mapOf(
            StrengthRange.ONE_MONTH to 4.0,
            StrengthRange.THREE_MONTHS to 3.0,
            StrengthRange.SIX_MONTHS to 2.0,
            StrengthRange.ONE_YEAR to 1.0,
            StrengthRange.FIVE_YEARS to 0.0,
            StrengthRange.ALL_TIME to 0.0,
        ), result.past.mapValues { it.value.chest() })
        assertEquals(4.0, result.current.chest(), 0.0)
    }

    @Test
    fun cutoffIncludesLastMillisecondOfLongLocalDayAndExcludesNextMidnight() {
        // November 3 was a 25-hour day in New York. It is still December 3 there at this instant.
        val at = Instant.parse("2024-12-04T00:30:00Z")
        val history = listOf(
            session(1, "2024-11-04T04:59:59.999Z", 40.0),
            session(2, "2024-11-04T05:00:00Z", 80.0),
        )
        val local = timeline(history, at, newYork)
        assertEquals(2.0, local.past.getValue(StrengthRange.ONE_MONTH).chest(), 0.0)
        assertEquals(4.0, timeline(history, at).past.getValue(StrengthRange.ONE_MONTH).chest(), 0.0)
    }

    @Test
    fun recentFirstLiftHasNoEarlierEstimateAndEvenTodaysFutureSetsAreExcluded() {
        val result = timeline(listOf(
            session(1, "2026-12-22T12:00:00Z", 60.0),
            session(2, "2026-12-22T12:00:00.001Z", 100.0),
            session(3, "2026-12-23T00:00:00Z", 80.0, "Row"),
        ))
        assertEquals(setOf(Muscle.CHEST), result.current.estimates.keys)
        assertEquals(now.toEpochMilli() + 1, result.nextSessionAt)
        assertEquals(3.0, result.current.chest(), 0.0)
        assertEquals(result.current.estimates, result.past.getValue(StrengthRange.ALL_TIME).estimates)
        for ((range, snapshot) in result.past) {
            if (range != StrengthRange.ALL_TIME) assertTrue(snapshot.estimates.isEmpty())
        }
    }

    @Test
    fun emptyOrUnscorableHistoryNeverCreatesZeroScores() {
        val invalid = listOf(
            session(0, "2020-01-01T10:00:00Z", 100.0),
            session(1, "1970-01-01T00:00:00Z", 100.0),
            session(2, "2020-01-01T10:00:00Z", 100.0).copy(hasUnreadableDetails = true),
            session(3, "2020-01-01T10:00:00Z", 100.0, "Other press"),
            session(4, "2020-01-01T10:00:00Z", 100.0, reps = 11),
            session(5, "2020-01-01T10:00:00Z", 0.0),
        )
        for (result in listOf(timeline(emptyList()), timeline(invalid))) {
            assertTrue(result.current.estimates.isEmpty())
            assertEquals(StrengthRange.entries.toSet(), result.past.keys)
            assertTrue(result.past.values.all { it.estimates.isEmpty() })
        }
    }

    @Test
    fun allTimeUsesEachMusclesFirstScorableLocalDayIncludingEverySessionRegardlessOfOrder() {
        val history = listOf(
            session(1, "2020-04-01T12:00:00Z", 100.0, reps = 0),
            session(2, "2021-01-01T16:00:00Z", 20.0),
            session(3, "2021-01-02T04:00:00Z", 50.0, reps = 6), // 60 lb e1RM, still January 1 locally
            session(4, "2021-01-02T05:00:00Z", 100.0),
            session(5, "2025-05-01T14:00:00Z", 40.0, "Row"),
            session(6, "2025-05-02T14:00:00Z", 80.0, "Row"),
        )
        for (sessions in listOf(history, history.reversed())) {
            val result = timeline(sessions, zone = newYork)
            val first = result.past.getValue(StrengthRange.ALL_TIME)
            assertEquals(3.0, first.chest(), 0.0)
            assertEquals(2.0, first.estimates.getValue(Muscle.BACK).score, 0.0)
            assertEquals(setOf(Muscle.CHEST), result.past.getValue(StrengthRange.FIVE_YEARS).estimates.keys)
            assertEquals(5.0, result.past.getValue(StrengthRange.FIVE_YEARS).chest(), 0.0)
            assertEquals(4.0, result.current.estimates.getValue(Muscle.BACK).score, 0.0)
        }
    }

    @Test
    fun firstDayStartsWithEitherReferenceAndNeverBorrowsALaterRating() {
        val incline = press.copy(name = "Incline")
        val references = ExerciseCatalog(
            listOf(press, incline),
            mapOf(
                press.name to listOf(StandardRow("M", "lb", "age", 30.0, levels)),
                incline.name to listOf(StandardRow("M", "lb", "bodyweight", 160.0, levels)),
            ),
        )
        val history = listOf(
            session(1, "2020-04-01T10:00:00Z", 80.0),
            session(2, "2026-12-21T11:00:00Z", 40.0, "Incline"),
        )
        val lifter = LifterProfile("M", 30, BigDecimal("160"), "lb")
        val result = strengthTimeline(history, references, "M", lifter, now, ZoneOffset.UTC)
        assertEquals(3.0, result.current.chest(), 0.0)
        for (past in result.past.values) {
            assertEquals(4.0, past.chest(), 0.0)
            assertNull(past.estimates.getValue(Muscle.CHEST).weight)
        }
    }

    @Test
    fun profileChangesApplyToEverySnapshotAndPreserveIndependentWinnersAndHalfSteps() {
        val incline = press.copy(name = "Incline")
        val harder = levels.map { it + 60.0 }
        fun rows(weight: List<Double>, age: List<Double>) = listOf(
            StandardRow("M", "lb", "bodyweight", 160.0, weight),
            StandardRow("M", "lb", "age", 30.0, age),
            StandardRow("M", "lb", "overall", null, harder),
        )
        val references = ExerciseCatalog(
            listOf(press, incline),
            mapOf(press.name to rows(levels, harder), incline.name to rows(harder, levels)),
        )
        val history = listOf(
            session(1, "2020-04-01T10:00:00Z", 80.0),
            session(2, "2020-04-01T11:00:00Z", 60.0, "Incline"),
        )
        val lifter = LifterProfile("M", 30, BigDecimal("160"), "lb")
        val combined = strengthTimeline(history, references, "M", lifter, now, ZoneOffset.UTC)
        val overall = strengthTimeline(history, references, "M", null, now, ZoneOffset.UTC)
        for (snapshot in combined.past.values + combined.current) {
            val estimate = snapshot.estimates.getValue(Muscle.CHEST)
            assertEquals("Press", estimate.weight?.exercise)
            assertEquals("Incline", estimate.age?.exercise)
            assertEquals(3.5, estimate.score, 0.0)
        }
        for (snapshot in overall.past.values + overall.current) {
            assertEquals(1.0, snapshot.chest(), 0.0)
        }
    }
}
