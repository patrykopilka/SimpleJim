package com.simplejim.tracker.data

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.readableDetails
import java.nio.charset.Charset
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId

// Limit text in SQLite before it reaches the cursor. A damaged value can otherwise
// exceed the Android cursor window or be silently converted to a different type.
internal fun cardioText(column: String) =
    "CASE WHEN typeof($column)='text' AND length(CAST($column AS BLOB))<=65536 THEN CAST($column AS BLOB) END"

// The recovery check and the strict reader must agree before the originals are retired.
// Reviews can legitimately advance the revision even while verification is pending.
internal const val CARDIO_STATE_VALID =
    "typeof(revision)='integer' AND revision>=0 AND has_time IN (0,1) AND " +
        "counts IN (0,1) AND confirmed IN (0,1) AND all_out IN (0,1)"

internal val savedCardioColumns = """${cardioProjection("entry_key")},$optionalCardioDamage,
    ${cardioText("local_date")},${cardioText("zone")},
    CASE WHEN details_incomplete IN (0,1) THEN details_incomplete END,from_v3=1,
    CASE WHEN $CARDIO_STATE_VALID THEN revision END,has_time=1"""

/** Only the history list can skip unreadable converted rows, and only while originals remain. */
internal fun SupportSQLiteDatabase.savedCardio(id: String? = null): List<CardioEntry> {
    val verifying = id == null && verifyingOriginals()
    val charset = textCharset()
    val filter = if (id == null) "ORDER BY recorded_at DESC, entry_key DESC" else "AND entry_key=?"
    val args = if (id == null) emptyArray() else arrayOf<Any>(id)
    val sql = "SELECT rowid,$savedCardioColumns FROM cardio_entry WHERE deleted_at IS NULL $filter"
    return query(sql, args).use { rows ->
        buildList {
            while (rows.moveToNext()) {
                val entry = rows.savedEntry(charset)
                if (entry == null) {
                    check(verifying && rows.getInt(14) == 1) { "Unreadable cardio entry" }
                    continue
                }
                add(entry)
            }
        }
    }
}

// Use the same bounded, strict decoder for both history and Recently deleted.
internal fun Cursor.savedEntry(charset: Charset): CardioEntry? {
    val entry = readCardio(charset)
    val zone = getBlob(12)?.exactText(charset)
    val day = try {
        if (zone != null) ZoneId.of(zone)
        getBlob(11)?.exactText(charset)?.let(LocalDate::parse)
    } catch (_: DateTimeException) {
        null
    }
    val incomplete = getInt(13) == 1
    val damaged = entry == null || zone == null || day == null || isNull(13) || isNull(15) ||
        getInt(10) != 0 || (!isNull(6) && entry.distanceUnit == null) ||
        (!incomplete && !entry.readableDetails())
    if (damaged) return null
    return checkNotNull(entry).copy(
        localDate = day, zoneId = zone, detailsIncomplete = incomplete,
        revision = getLong(15), hasTime = getInt(16) == 1,
    )
}
