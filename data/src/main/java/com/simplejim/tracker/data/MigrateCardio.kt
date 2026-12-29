package com.simplejim.tracker.data

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.DisplayedDistance
import com.simplejim.tracker.cardio.DistanceUnit
import com.simplejim.tracker.cardio.TimedDistanceEntry
import java.time.ZoneId
import java.util.UUID

private val columns = listOf(
    "id", "recorded_at", "kind", "duration_seconds", "distance_thousandths",
    "distance_unit", "incline_thousandths", "floor_thousandths", "level_thousandths",
)

// Never coerce damaged numeric storage to zero. Keep keys and enums small enough to
// fit together in a CursorWindow on later normal DAO reads too.
private fun readable(column: String, value: String = column): String = when (column) {
    "id", "kind", "distance_unit" -> "typeof($value)='text' AND length(CAST($value AS BLOB))<=65536"
    else -> "typeof($value)='integer'"
}

private val projection = columns.joinToString(",") { "CASE WHEN ${readable(it)} THEN $it END" }
private val optionalDamage = columns.drop(4).joinToString(" OR ") { "($it IS NOT NULL AND NOT (${readable(it)}))" }

internal fun SupportSQLiteDatabase.migrateCardio(zone: ZoneId, now: Long) {
    var after: Long? = null
    var copied = 0L
    var quarantined = 0L
    while (true) {
        val where = if (after == null) "" else "WHERE rowid>?"
        val args = after?.let { arrayOf<Any>(it) } ?: emptyArray()
        val sql = "SELECT rowid,$projection,$optionalDamage FROM cardio_entries $where ORDER BY rowid LIMIT 128"
        var batch = 0
        query(sql, args).use { rows ->
            while (rows.moveToNext()) {
                batch++
                val row = rows.getLong(0)
                after = row
                val entry = rows.readCardio()
                if (entry == null) {
                    preserveCardio(row, null, now)
                    quarantined++
                } else {
                    val uuid = UUID.randomUUID().toString()
                    val damaged = rows.getInt(10) != 0 || !entry.readableDetails()
                    execSQL(
                        """INSERT INTO cardio_entry
                            (id,entry_key,from_v3,recorded_at,kind,duration_seconds,distance_thousandths,
                             distance_unit,incline_thousandths,floor_thousandths,level_thousandths,
                             local_date,zone,zone_inferred,counts,confirmed,all_out,source,
                             details_incomplete,created_at,updated_at)
                           VALUES(?,?,1,?,?,?,?,?,?,?,?,?,?,1,1,0,0,'manual',?,?,?)""",
                        arrayOf<Any?>(
                            uuid, entry.id, entry.recordedAt, entry.kind, entry.durationSeconds,
                            entry.distanceThousandths, entry.distanceUnit, entry.inclineThousandths,
                            entry.floorThousandths, entry.levelThousandths, entry.day(zone).toString(),
                            zone.id, if (damaged) 1 else 0, now, now,
                        ),
                    )
                    if (damaged) preserveCardio(row, uuid, now)
                    copied++
                }
            }
        }
        if (batch < 128) break
    }
    fun count(sql: String) = compileStatement("SELECT count(*) FROM $sql").use { it.simpleQueryForLong() }
    check(copied + quarantined == count("cardio_entries"))
    check(quarantined == count("legacy_unreadable WHERE source='cardio_entries' AND part=0 AND cardio_id IS NULL"))
    val same = columns.drop(1).joinToString(" AND ") { column ->
        val valid = readable(column, "old.$column")
        "new.$column IS (CASE WHEN $valid THEN old.$column END)"
    }
    check(copied == count("cardio_entry new JOIN cardio_entries old ON new.entry_key=old.id WHERE new.from_v3=1 AND $same"))
}

private fun Cursor.readCardio(): CardioEntry? {
    if (getString(1).isNullOrBlank() || isNull(2) || isNull(3) || isNull(4)) return null
    fun number(index: Int) = if (isNull(index)) null else getLong(index)
    return CardioEntry(
        getString(1), getLong(2), getString(3), getLong(4), number(5),
        getString(6), number(7), number(8), number(9),
    )
}

// Match the v3 details view. Chart limits and scoring eligibility are independent.
private fun CardioEntry.readableDetails(): Boolean {
    if (durationSeconds <= 0) return false
    val activity = CardioKind.entries.firstOrNull { it.name == kind } ?: return false
    if (activity == CardioKind.STAIRS) return (floorThousandths ?: 0) > 0
    val unit = DistanceUnit.entries.firstOrNull { it.name == distanceUnit } ?: return false
    val distance = distanceThousandths?.takeIf { it > 0 } ?: return false
    return try {
        TimedDistanceEntry(durationSeconds, DisplayedDistance(distance, unit)).averagePaceSecondsPerEnteredUnit()
        true
    } catch (_: ArithmeticException) {
        false
    }
}

private class Field(val column: String, val type: String, val size: Int, val literal: ByteArray? = null)

// The first line lists column:storage-class:byte-count in source order. The concatenated
// fields follow, including the complete ID. Text uses the database encoding, integers
// use SQLite's decimal representation and malformed REALs use round-trip ASCII.
private fun SupportSQLiteDatabase.preserveCardio(row: Long, id: String?, now: Long) {
    val metadata = columns.joinToString(",") {
        "typeof($it),length(CAST($it AS BLOB)),CASE WHEN typeof($it)='real' THEN $it END"
    }
    val fields = query("SELECT $metadata FROM cardio_entries WHERE rowid=?", arrayOf(row)).use { cursor ->
        check(cursor.moveToFirst())
        columns.mapIndexed { i, column ->
            val type = cursor.getString(3 * i)
            val literal = if (type == "real") cursor.getDouble(3 * i + 2).toString().encodeToByteArray() else null
            Field(column, type, literal?.size ?: cursor.getInt(3 * i + 1), literal)
        }
    }
    val header = fields.joinToString(",", postfix = "\n") { "${it.column}:${it.type}:${it.size}" }.encodeToByteArray()
    val data = listOf(Field("", "", header.size, header)) + fields
    val encoding = query("PRAGMA encoding").use {
        check(it.moveToFirst())
        it.getString(0)
    }
    val reason = if (id == null) "unreadable header" else "unreadable details"
    val size = data.fold(0) { n, field -> Math.addExact(n, field.size) }
    parts("cardio_entries", "rowid:$row", size, reason, now, null, id, "cardio-v1-$encoding") { offset ->
        val bytes = ByteArray(minOf(CHUNK_BYTES, size - offset))
        var start = 0
        for (field in data) {
            val from = maxOf(start, offset)
            val until = minOf(start + field.size, offset + bytes.size)
            if (from < until) {
                if (field.literal != null) {
                    field.literal.copyInto(bytes, from - offset, from - start, until - start)
                } else {
                    val sql = "SELECT substr(CAST(${field.column} AS BLOB),?,?) FROM cardio_entries WHERE rowid=?"
                    query(sql, arrayOf<Any>(from - start + 1, until - from, row)).use {
                        check(it.moveToFirst())
                        val slice = it.getBlob(0)
                        check(slice.size == until - from)
                        slice.copyInto(bytes, from - offset)
                    }
                }
            }
            start += field.size
        }
        bytes
    }
}
