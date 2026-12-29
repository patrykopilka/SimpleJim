package com.simplejim.tracker

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.data.toJsonString
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.ExerciseTemplate
import com.simplejim.tracker.standards.LoadConvention
import com.simplejim.tracker.standards.Muscle
import com.simplejim.tracker.standards.StandardRow
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.standards.strengthTimeline
import com.simplejim.tracker.strength.calculateStrengthHistory
import com.simplejim.tracker.strength.legacyStrengthSets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutDateTest {
    private val zone = ZoneId.of("America/New_York")
    private val now = Instant.parse("2024-12-04T00:30:00.321Z") // December 3 in New York

    @Test
    fun todayPreservesTheSaveInstantAndTomorrowUsesTheLocalCalendar() {
        assertEquals(now.toEpochMilli(), workoutPerformedAt(null, now, zone))
        assertEquals(now.toEpochMilli(), workoutPerformedAt(LocalDate.of(2024, 12, 3), now, zone))
        assertNull(workoutPerformedAt(LocalDate.of(2024, 12, 4), now, zone))
    }

    @Test
    fun selectedDayUsesLocalNoonWithTheOffsetInEffectOnThatDate() {
        fun checkNoon(date: String, expectedUtc: String, inZone: ZoneId = zone) {
            val selected = LocalDate.parse(date)
            val saved = workoutPerformedAt(selected, now, inZone)
            assertEquals(Instant.parse(expectedUtc).toEpochMilli(), saved)
        }
        checkNoon("2024-02-29", "2024-02-29T17:00:00Z")
        checkNoon("2024-03-10", "2024-03-10T16:00:00Z")
        checkNoon("2024-11-03", "2024-11-03T17:00:00Z")
        checkNoon("2024-11-03", "2024-11-02T22:00:00Z", ZoneOffset.ofHours(14))
        checkNoon("1970-01-01", "1970-01-01T12:00:00Z", ZoneOffset.UTC)
    }

    @Test
    fun rejectsSkippedLocalDaysAndNonpositiveTimestamps() {
        assertNull(workoutPerformedAt(LocalDate.of(2011, 12, 30), now, ZoneId.of("Pacific/Apia")))
        assertNull(workoutPerformedAt(LocalDate.of(1969, 12, 31), now, ZoneOffset.UTC))
        val firstDay = LocalDate.of(1970, 1, 1)
        assertNull(workoutPerformedAt(firstDay, now, ZoneOffset.ofHours(12)))
        assertNull(workoutPerformedAt(firstDay, now, ZoneOffset.ofHours(13)))
        assertNull(workoutPerformedAt(null, Instant.EPOCH, ZoneOffset.UTC))
    }

    @Test
    fun backfillUpdatesTheCutoffAndKeepsSameDaySessionsDistinctInTheLiftTrend() {
        val press = ExerciseTemplate("Press", hasStandards = true, load = LoadConvention.BAR, muscle = Muscle.CHEST)
        val levels = listOf(20.0, 40.0, 60.0, 80.0, 100.0)
        val catalog = ExerciseCatalog(
            listOf(press),
            mapOf(press.name to listOf(StandardRow("M", "lb", "overall", null, levels))),
        )
        fun session(id: Long, date: LocalDate?, pounds: Double) = WorkoutSession(
            id, requireNotNull(workoutPerformedAt(date, now, zone)), "",
            listOf(WorkoutExercise(press.name, listOf(WorkoutSet(pounds, 6)))),
        )

        val current = session(1, null, 85.0)
        val before = strengthTimeline(listOf(current), catalog, "M", null, now, zone)
        assertTrue(before.past.getValue(StrengthRange.ONE_MONTH).estimates.isEmpty())

        val cutoff = LocalDate.of(2024, 11, 3)
        val sessions = listOf(
            current,
            session(2, cutoff.plusDays(1), 70.0),
            session(4, cutoff, 50.0), // 60 lb estimated max
            session(3, cutoff, 35.0),
        )
        val after = strengthTimeline(sessions, catalog, "M", null, now, zone)
        assertEquals(before.current, after.current)
        assertTrue(after.past.getValue(StrengthRange.THREE_MONTHS).estimates.isEmpty())
        for (range in listOf(StrengthRange.ONE_MONTH, StrengthRange.ALL_TIME)) {
            val estimate = after.past.getValue(range).estimates.getValue(Muscle.CHEST)
            assertEquals(3.0, estimate.score, 0.0)
            assertEquals(Instant.parse("2024-11-03T17:00:00Z").toEpochMilli(), estimate.overall?.performedAt)
        }

        val trend = calculateStrengthHistory(sessions.flatMap {
            legacyStrengthSets(it.id, it.performedAt, it.exercises.toJsonString())
        }).getValue("press")
        assertEquals(listOf(3L, 4L, 2L, 1L), trend.sessions.map { it.sessionId })
        assertEquals(listOf(35.0, 50.0, 70.0, 85.0), trend.sessions.map { it.bestEstimate?.sourceSet?.load?.value })
        assertEquals(current.id, trend.heaviestActual.sessionId)
    }
}
