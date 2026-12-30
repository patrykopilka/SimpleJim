package com.simplejim.tracker.standards

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.StrengthGroup
import com.simplejim.tracker.scoring.foundationalTimeline
import com.simplejim.tracker.scoring.nextRefreshAt
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun homeUsesAllTimeRecordsAtEachCutoffAndKeepsRecentAndFirstScoresSeparate() {
        val log = listOf(
            session(4, "2026-11-22T11:00:00Z", 120.0, "Paused Bench Press"),
            session(3, "2026-06-22T11:00:00Z", 140.0, "Paused Bench Press"),
            session(2, "2025-12-22T11:00:00Z", 65.0, "Strict Curl"),
            session(1, "2021-12-22T11:00:00Z", 100.0, "Paused Bench Press"),
        )
        val lifter = LifterProfile("F", 35, BigDecimal("65"), "kg")
        val home = foundationalTimeline(log, lifter, emptyMap(), now, newYork)
        assertEquals(StrengthRange.entries - StrengthRange.ALL_TIME, home.past.keys.toList())
        assertEquals(3L, home.current.lifts.getValue(Lift.BENCH).source.key.sessionId)
        assertEquals(4L, home.recent.lifts.getValue(Lift.BENCH).source.key.sessionId)
        assertEquals(setOf(Lift.BENCH), home.recent.lifts.keys)
        assertEquals(
            mapOf(
                StrengthRange.ONE_MONTH to 3L,
                StrengthRange.THREE_MONTHS to 3L,
                StrengthRange.SIX_MONTHS to 3L,
                StrengthRange.ONE_YEAR to 1L,
                StrengthRange.FIVE_YEARS to 1L,
            ),
            home.past.mapValues { it.value.lifts.getValue(Lift.BENCH).source.key.sessionId },
        )
        assertEquals(setOf(Lift.BENCH), home.past.getValue(StrengthRange.FIVE_YEARS).lifts.keys)
        assertEquals(setOf(Lift.BENCH, Lift.STRICT_CURL), home.past.getValue(StrengthRange.ONE_YEAR).lifts.keys)
        val chest = home.first.getValue(StrengthGroup.CHEST)
        assertEquals(LocalDate.of(2021, 12, 22), chest.day)
        assertTrue(chest.sources.single().usesCurrentProfileForPastSet)
        assertEquals(LocalDate.of(2025, 12, 22), home.first.getValue(StrengthGroup.ARMS).day)
    }

    @Test
    fun homeHonorsTheLocalDayAndSetConfirmationsAndExcludesFutureWorkouts() {
        val at = Instant.parse("2024-12-04T00:30:00Z")
        val log = listOf(
            session(1, "2024-11-04T04:59:59.999Z", 140.0, "Bench Press"),
            session(2, "2024-11-04T05:00:00Z", 180.0, "Paused Bench Press"),
            session(3, "2024-12-04T00:30:00.001Z", 200.0, "Paused Bench Press"),
        )
        val lifter = LifterProfile("M", 40, BigDecimal("180"), "lb")
        val unconfirmed = foundationalTimeline(log, lifter, emptyMap(), at, newYork)
        assertTrue(unconfirmed.past.getValue(StrengthRange.ONE_MONTH).lifts.isEmpty())
        val confirmed = mapOf(SetKey(1, 0, 0) to Confirmation(standardMet = true, testedToFailure = true))
        val stillNew = foundationalTimeline(log, lifter, confirmed, at, newYork)
        assertTrue(stillNew.past.getValue(StrengthRange.ONE_MONTH).lifts.isEmpty())
        val home = foundationalTimeline(log, lifter, emptyMap(), at, newYork, legacyBenchSessionIds = setOf(1L))
        assertTrue(home.past.getValue(StrengthRange.ONE_MONTH).lifts.getValue(Lift.BENCH).effortUnknown)
        assertEquals(1L, home.first.getValue(StrengthGroup.CHEST).sources.single().source.key.sessionId)
        val reviewed = foundationalTimeline(log, lifter, confirmed, at, newYork, legacyBenchSessionIds = setOf(1L))
        assertFalse(reviewed.past.getValue(StrengthRange.ONE_MONTH).lifts.getValue(Lift.BENCH).effortUnknown)
        assertEquals(1L, home.past.getValue(StrengthRange.ONE_MONTH).lifts.getValue(Lift.BENCH).source.key.sessionId)
        assertEquals(2L, home.current.lifts.getValue(Lift.BENCH).source.key.sessionId)
        assertEquals(home.current, home.recent)
        assertEquals(at.toEpochMilli() + 1, home.nextSessionAt)
        assertEquals(at.toEpochMilli() + 1, nextRefreshAt(at, newYork, home.nextSessionAt))
    }

    @Test
    fun noProfileOrUnderageMeansUnscoredAcrossAllDates() {
        val log = listOf(session(1, "2026-11-20T10:00:00Z", 100.0, "Deadlift"))
        for (profile in listOf(null, LifterProfile("M", 17, BigDecimal("160"), "lb"))) {
            val home = foundationalTimeline(log, profile, emptyMap(), now, newYork)
            assertTrue(home.first.isEmpty())
            for (snapshot in home.past.values + home.current + home.recent) {
                assertNull(snapshot.ratings.overall)
                assertTrue(snapshot.ratings.groups.values.all { it == null })
            }
        }
    }

    @Test
    fun refreshesAtTheNextLocalMidnightEvenAcrossClockChanges() {
        val spring = Instant.parse("2024-03-10T05:00:00Z")
        val fall = Instant.parse("2024-11-03T04:00:00Z")
        assertEquals(Instant.parse("2024-03-11T04:00:00Z").toEpochMilli(), nextRefreshAt(spring, newYork, null))
        assertEquals(Instant.parse("2024-11-04T05:00:00Z").toEpochMilli(), nextRefreshAt(fall, newYork, Long.MAX_VALUE))
    }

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

    @Test
    fun travellingWestKeepsTheRecordedFirstDayAndDoesNotWaitForMidnightToScore() {
        val here = LocalDate.of(2026, 12, 31)
        val there = here.plusDays(1)
        val at = Instant.parse("2026-12-31T23:30:00Z")
        // Very early Jan 1 in Tokyo occurred before the New York Dec 31 session.
        val away = session(1, "2026-12-31T15:15:00Z", 140.0, "Paused Bench Press")
            .copy(localDate = there, zoneId = "Asia/Tokyo")
        val home = session(2, "2026-12-31T23:00:00Z", 115.0, "Paused Bench Press")
            .copy(localDate = here, zoneId = newYork.id)
        val future = session(3, "2026-12-31T23:30:00.001Z", 200.0, "Paused Bench Press")
            .copy(localDate = here, zoneId = newYork.id)
        val lifter = LifterProfile("F", 35, BigDecimal("65"), "kg")
        fun scores(vararg log: WorkoutSession) =
            foundationalTimeline(log.toList(), lifter, emptyMap(), at, newYork)

        val onlyAway = scores(away)
        assertEquals(there, onlyAway.first.getValue(StrengthGroup.CHEST).day)
        val result = scores(future, home, away)
        val source = result.current.lifts.getValue(Lift.BENCH).source
        assertEquals(there, source.day)
        assertEquals(source, result.recent.lifts.getValue(Lift.BENCH).source)
        val first = result.first.getValue(StrengthGroup.CHEST)
        assertEquals(here, first.day)
        assertEquals(home.id, first.sources.single().source.key.sessionId)
        val matched = result.matchedWork.getValue(source.key).getValue(StrengthRange.ALL_TIME)
        assertEquals(here, matched.earlier.day)
        assertEquals(there, matched.current.day)
        assertEquals(future.performedAt, result.nextSessionAt)
    }

    @Test
    fun replayAtMonthCutoffSortsByStoredDayEvenWhenTimestampsAreReversed() {
        val cutoff = LocalDate.of(2026, 11, 22)
        val after = session(1, "2026-11-22T16:00:00Z", 95.0)
            .copy(localDate = cutoff.plusDays(1), zoneId = "Asia/Tokyo")
        val on = session(2, "2026-11-22T21:00:00Z", 40.0)
            .copy(localDate = cutoff, zoneId = newYork.id)
        val result = timeline(listOf(on, after))
        assertEquals(timeline(listOf(on)).current, result.past.getValue(StrengthRange.ONE_MONTH))
        assertEquals(timeline(listOf(on)).current.chest(), result.past.getValue(StrengthRange.ALL_TIME).chest(), 0.0)
        assertTrue(result.current.chest() > result.past.getValue(StrengthRange.ONE_MONTH).chest())
    }
}
