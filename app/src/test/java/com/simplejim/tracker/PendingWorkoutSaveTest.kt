package com.simplejim.tracker

import com.simplejim.tracker.ui.formatSessionDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingWorkoutSaveTest {
    private val tap = ZonedDateTime.parse("2026-12-31T23:59:59.123+09:00[Asia/Tokyo]")
    private val draft = WorkoutDraft("", listOf(DraftExercise(1, "Squat", listOf(DraftSet("95", "5")))))

    @Test
    fun slowSaveAndRetryAfterMidnightKeepTapTimeEvenIfTheSessionKeyAdvances() {
        for (chosen in listOf(null, tap.toLocalDate())) {
            var now = tap
            var reads = 0
            val save = PendingWorkoutSave {
                reads++
                now
            }
            val input = draft.copy(performedDate = chosen)
            val prepared = requireNotNull(save.prepare(input) { error(it) })
            // A queued save stalls, fails and is retried after a change of day and zone.
            now = tap.plusDays(2).withZoneSameInstant(ZoneId.of("America/New_York"))
            assertSame(prepared, save.prepare(input.copy()) { error(it) })
            assertEquals(1, reads)
            val committed = prepared.copy(id = prepared.savedAt + 5)
            assertEquals(tap.toInstant().toEpochMilli(), committed.savedAt)
            assertEquals(committed.savedAt, committed.performedAt)
            assertEquals(tap.toLocalDate(), committed.localDate)
            assertEquals(tap.zone.id, committed.zoneId)
            assertFalse(isBackdatedWorkout(committed.savedAt, committed.performedAt))
            assertEquals("Dec 31, 2026 at 11:59 PM", formatSessionDate(committed, Locale.US))

            save.clear()
            val next = requireNotNull(save.prepare(draft) { error(it) })
            assertEquals(now.toInstant().toEpochMilli(), next.savedAt)
            assertEquals(2, reads)
        }
    }

    @Test
    fun genuinePastDayStillOmitsTheArtificialTimeOfDay() {
        val save = PendingWorkoutSave { tap }
        val chosen = tap.toLocalDate().minusDays(1)
        val past = requireNotNull(save.prepare(draft.copy(performedDate = chosen)) { error(it) })
        assertEquals(chosen, past.localDate)
        assertTrue(isBackdatedWorkout(past.savedAt, past.performedAt))
        assertEquals("Dec 30, 2026", formatSessionDate(past, Locale.US))
    }
}
