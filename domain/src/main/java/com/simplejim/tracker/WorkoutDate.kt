package com.simplejim.tracker

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Today follows the clock until save. A chosen past day has no measured time. */
fun workoutPerformedAt(date: LocalDate?, now: Instant, zone: ZoneId): Long? {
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

// The session key can advance past the save instant when two saves collide.
fun isBackdatedWorkout(savedAt: Long, performedAt: Long): Boolean = savedAt > performedAt
