package com.simplejim.tracker

import com.simplejim.tracker.scoring.RECENT_DAYS
import com.simplejim.tracker.scoring.VO2_INPUT_RANGE
import java.time.LocalDate

enum class Vo2Source { WATCH, LAB }

/** One explicitly saved reading. Run estimates and projected scores are always derived. */
data class Vo2Reading(val source: Vo2Source, val value: Double, val day: LocalDate) {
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
