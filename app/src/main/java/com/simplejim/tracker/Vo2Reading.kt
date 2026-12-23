package com.simplejim.tracker

import android.content.SharedPreferences
import com.simplejim.tracker.scoring.RECENT_DAYS
import com.simplejim.tracker.scoring.VO2_INPUT_RANGE
import java.time.LocalDate

internal enum class Vo2Source { WATCH, LAB }

/** One explicitly saved reading. Run estimates and projected scores are always derived. */
internal data class Vo2Reading(val source: Vo2Source, val value: Double, val day: LocalDate) {
    init {
        require(value in VO2_INPUT_RANGE)
    }

    fun isRecent(today: LocalDate) = day in today.minusDays(RECENT_DAYS)..today

    companion object {
        private val decimal = Regex("[0-9]+([.,][0-9]+)?")

        fun parseValue(raw: String): Double? = raw.trim().takeIf { it.matches(decimal) }
            ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in VO2_INPUT_RANGE }
    }
}

internal fun SharedPreferences.readVo2(): Vo2Reading? {
    val stored = all
    val source = Vo2Source.entries.firstOrNull { it.name == stored["vo2Source"] } ?: return null
    val value = Vo2Reading.parseValue(stored["vo2Value"] as? String ?: return null) ?: return null
    val rawDay = stored["vo2Day"] as? String ?: return null
    val day = runCatching { LocalDate.parse(rawDay) }.getOrNull() ?: return null
    return Vo2Reading(source, value, day)
}

internal fun SharedPreferences.Editor.putVo2(reading: Vo2Reading?): SharedPreferences.Editor =
    putString("vo2Source", reading?.source?.name)
        .putString("vo2Value", reading?.value?.toString())
        .putString("vo2Day", reading?.day?.toString())
