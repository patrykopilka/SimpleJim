package com.simplejim.tracker

import android.content.Context
import android.content.SharedPreferences
import com.simplejim.tracker.standards.LifterProfile
import java.time.LocalDate

class ComparisonPreferences(context: Context) {
    private val comparisons = context.getSharedPreferences("comparison", Context.MODE_PRIVATE)

    fun readGroup() = if (comparisons.getString("group", null) == "F") "F" else "M"

    fun saveGroup(group: String) {
        comparisons.edit().putString("group", group).apply()
    }

    fun readProfile() = LifterProfile.parse(
        comparisons.getString("sex", null).orEmpty(),
        comparisons.getString("age", null).orEmpty(),
        comparisons.getString("bodyweight", null).orEmpty(),
        comparisons.getString("weightUnit", null).orEmpty(),
    )

    fun saveProfile(value: LifterProfile?) {
        // A null string removes that key. Clearing a profile restores the pre-profile selection.
        comparisons.edit()
            .putString("sex", value?.sex)
            .putString("age", value?.age?.toString())
            .putString("bodyweight", value?.weight?.toPlainString())
            .putString("weightUnit", value?.weightUnit)
            .also { if (value == null) it.putVo2(null) }
            .apply()
    }

    fun readVo2() = comparisons.readVo2()

    fun saveVo2(reading: Vo2Reading?) {
        comparisons.edit().putVo2(reading).apply()
    }
}

fun SharedPreferences.readVo2(): Vo2Reading? {
    val stored = all
    val source = Vo2Source.entries.firstOrNull { it.name == stored["vo2Source"] } ?: return null
    val value = Vo2Reading.parseValue(stored["vo2Value"] as? String ?: return null) ?: return null
    val rawDay = stored["vo2Day"] as? String ?: return null
    val day = runCatching { LocalDate.parse(rawDay) }.getOrNull() ?: return null
    return Vo2Reading(source, value, day)
}

fun SharedPreferences.Editor.putVo2(reading: Vo2Reading?): SharedPreferences.Editor =
    putString("vo2Source", reading?.source?.name)
        .putString("vo2Value", reading?.value?.toString())
        .putString("vo2Day", reading?.day?.toString())
