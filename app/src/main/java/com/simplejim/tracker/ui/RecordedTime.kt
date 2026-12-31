package com.simplejim.tracker.ui

import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.isBackdatedWorkout
import com.simplejim.tracker.model.WorkoutSession
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal fun DateFormat.inZone(zoneId: String?) = apply {
    if (zoneId != null) timeZone = TimeZone.getTimeZone(ZoneId.of(zoneId))
}

internal fun formatCardioDate(entry: CardioEntry): String {
    val format = if (entry.hasTime) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    } else DateFormat.getDateInstance(DateFormat.MEDIUM)
    return format.inZone(entry.zoneId).format(Date(entry.recordedAt))
}

internal fun formatSessionDate(session: WorkoutSession, locale: Locale = Locale.getDefault()): String =
    formatWorkoutTime(session.savedAt, session.performedAt, session.zoneId, locale)

internal fun formatWorkoutTime(savedAt: Long, performedAt: Long, zoneId: String?, locale: Locale = Locale.getDefault()): String {
    val format = if (isBackdatedWorkout(savedAt, performedAt)) {
        DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
    } else SimpleDateFormat("MMM d, yyyy 'at' h:mm a", locale)
    return format.inZone(zoneId).format(Date(performedAt))
}
