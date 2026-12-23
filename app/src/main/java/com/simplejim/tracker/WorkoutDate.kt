package com.simplejim.tracker

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Today follows the clock until save. A chosen past day has no measured time. */
internal fun workoutPerformedAt(date: LocalDate?, now: Instant, zone: ZoneId): Long? {
    val today = now.atZone(zone).toLocalDate()
    val instant = when {
        date == null || date == today -> now
        date.year < 1970 || date > today -> return null
        else -> {
            // Local noon avoids midnight transitions. Reject skipped days rather than
            // silently moving the workout to another calendar date.
            val noon = date.atTime(LocalTime.NOON).atZone(zone)
            if (noon.toLocalDate() != date) return null
            noon.toInstant()
        }
    }
    return instant.toEpochMilli().takeIf { it > 0 }
}

// SimpleJim session IDs are the save instant in milliseconds. Live sessions have
// matching timestamps. Only backfilled sessions were saved after their workout day.
internal fun isBackdatedWorkout(sessionId: Long, performedAt: Long): Boolean = sessionId > performedAt
