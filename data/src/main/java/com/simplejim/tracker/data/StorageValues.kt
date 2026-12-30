package com.simplejim.tracker.data

import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.strength.strengthExerciseKey
import java.math.BigDecimal
import java.util.UUID

/** Retain exactly what the original reader observed, including negative zero. */
internal fun loadFields(value: Double): Pair<Long?, String?> {
    require(value.isFinite() && value >= 0)
    val scaled = try {
        BigDecimal.valueOf(value).movePointRight(3).longValueExact()
    } catch (_: ArithmeticException) {
        null
    }
    return if (scaled != null && (scaled.toDouble() / 1000.0).toBits() == value.toBits()) {
        scaled to null
    } else {
        null to value.toString()
    }
}

internal fun storedLoad(thousandths: Long?, exactText: String?): Double =
    checkNotNull(storedLoadOrNull(thousandths, exactText))

internal fun storedLoadOrNull(thousandths: Long?, exactText: String?): Double? = when {
    thousandths == null -> exactText?.toDoubleOrNull()
    exactText == null -> thousandths.toDouble() / 1000.0
    else -> null
}

/** Run in the writer's transaction. Catalog choices must never rename recorded occurrences. */
internal fun SupportSQLiteDatabase.exerciseFor(name: String, now: Long): String {
    val key = strengthExerciseKey(name)
    require(key.isNotBlank())
    query("SELECT id FROM exercise WHERE strength_key=?", arrayOf(key)).use {
        if (it.moveToFirst()) return it.getString(0)
    }
    val id = UUID.randomUUID().toString()
    execSQL(
        "INSERT INTO exercise(id,name,strength_key,archived,created_at,updated_at) VALUES(?,?,?,0,?,?)",
        arrayOf<Any>(id, name, key, now, now),
    )
    execSQL(
        "INSERT INTO exercise_alias(id,normalized_name,exercise_id,created_at,updated_at) VALUES(?,?,?,?,?)",
        arrayOf<Any>(UUID.randomUUID().toString(), key, id, now, now),
    )
    return id
}
