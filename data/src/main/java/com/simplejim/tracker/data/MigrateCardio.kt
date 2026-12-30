package com.simplejim.tracker.data

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.readableDetails
import java.nio.charset.Charset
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

private fun projected(column: String, value: String = column): String {
    val field = when (column) {
        "id", "kind", "distance_unit" -> "CAST($value AS BLOB)"
        else -> value
    }
    return "CASE WHEN ${readable(column, value)} THEN $field END"
}

internal fun cardioProjection(key: String) = columns.joinToString(",") {
    projected(it, if (it == "id") key else it)
}

private val projection = cardioProjection("id")
internal val optionalCardioDamage = columns.drop(4).joinToString(" OR ") { "($it IS NOT NULL AND NOT (${readable(it)}))" }

// A bit flip in the table can leave the old ID index pointing to a different key.
// If several rows now claim the same readable key, no review can safely pick a winner.
private fun SupportSQLiteDatabase.ambiguousCardioRows(): Set<Long> {
    val sql = """SELECT rowid FROM cardio_entries NOT INDEXED
                 WHERE ${readable("id")} AND CAST(id AS BLOB) IN (
                     SELECT CAST(id AS BLOB) FROM cardio_entries NOT INDEXED
                     WHERE ${readable("id")} GROUP BY CAST(id AS BLOB) HAVING COUNT(*) > 1
                 )"""
    return query(sql).use { rows ->
        buildSet { while (rows.moveToNext()) add(rows.getLong(0)) }
    }
}

// Iterate actual table rows on both migration and cleanup. Looking up an old ID through
// its index can silently retrieve the wrong row after a bit flip.
internal fun SupportSQLiteDatabase.forEachLegacyCardio(
    visit: (row: Long, entry: CardioEntry?, reason: String?) -> Unit,
) {
    val charset = textCharset()
    val ambiguous = ambiguousCardioRows()
    var after: Long? = null
    while (true) {
        val where = if (after == null) "" else "WHERE rowid>?"
        val args = after?.let { arrayOf<Any>(it) } ?: emptyArray()
        val sql = "SELECT rowid,$projection,$optionalCardioDamage FROM cardio_entries NOT INDEXED $where ORDER BY rowid LIMIT 128"
        var batch = 0
        query(sql, args).use { rows ->
            while (rows.moveToNext()) {
                batch++
                val row = rows.getLong(0)
                after = row
                val entry = rows.readCardio(charset)
                when {
                    row in ambiguous -> visit(row, null, "ambiguous activity ID")
                    entry == null -> visit(row, null, "unreadable header")
                    else -> {
                        val malformedUnit = !rows.isNull(6) && entry.distanceUnit == null
                        val damaged = rows.getInt(10) != 0 || malformedUnit || !entry.readableDetails()
                        visit(row, entry, if (damaged) "unreadable details" else null)
                    }
                }
            }
        }
        if (batch < 128) break
    }
}

internal fun SupportSQLiteDatabase.migrateCardio(zone: ZoneId, now: Long) {
    val charset = textCharset()
    var copied = 0L
    var quarantined = 0L
    forEachLegacyCardio { row, entry, reason ->
        val uuid = entry?.let { UUID.randomUUID().toString() }
        if (entry == null) {
            quarantined++
        } else {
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
                    zone.id, if (reason != null) 1 else 0, now, now,
                ),
            )
            copied++
        }
        if (reason != null) {
            preserve("cardio_entries", "rowid:$row", cardioPayload(row), reason, now, cardioId = uuid)
        }
    }
    fun count(sql: String) = compileStatement("SELECT count(*) FROM $sql").use { it.simpleQueryForLong() }
    check(copied + quarantined == count("cardio_entries NOT INDEXED"))
    check(quarantined == count("legacy_unreadable WHERE source='cardio_entries' AND part=0 AND cardio_id IS NULL"))
    check(copied == count("cardio_entry WHERE from_v3=1"))
    val same = columns.drop(1).filterNot { it == "distance_unit" }.joinToString(" AND ") { column ->
        val valid = readable(column, "old.$column")
        "new.$column IS (CASE WHEN $valid THEN old.$column END)"
    }
    // Always scan the same table rows used for import. Only the new key index is
    // trustworthy. Verify the optional unit byte-for-byte even on incomplete rows.
    query(
        """SELECT ${projected("distance_unit", "old.distance_unit")}, CAST(new.distance_unit AS BLOB),
                  new.details_incomplete FROM cardio_entries AS old NOT INDEXED
           JOIN cardio_entry AS new ON new.entry_key=old.id
           WHERE new.from_v3=1 AND $same""",
    ).use { rows ->
        check(rows.count.toLong() == copied)
        while (rows.moveToNext()) {
            val unit = rows.getBlob(0)
            if (unit != null && unit.exactText(charset) == null) {
                check(rows.isNull(1) && rows.getInt(2) == 1)
            } else {
                check(unit.contentEquals(rows.getBlob(1)))
            }
        }
    }
}

internal fun Cursor.readCardio(charset: Charset): CardioEntry? {
    val id = getBlob(1)?.exactText(charset) ?: return null
    val kind = getBlob(3)?.exactText(charset) ?: return null
    if (id.isBlank() || isNull(2) || isNull(4)) return null
    fun number(index: Int) = if (isNull(index)) null else getLong(index)
    return CardioEntry(
        id, getLong(2), kind, getLong(4), number(5),
        getBlob(6)?.exactText(charset), number(7), number(8), number(9),
    )
}

private class Field(val column: String, val type: String, val size: Int, val literal: ByteArray? = null)

// The first line lists column:storage-class:byte-count in source order. The concatenated
// fields follow, including the complete ID. Text uses the database encoding, integers
// use SQLite's decimal representation and malformed REALs use round-trip ASCII.
internal fun SupportSQLiteDatabase.cardioPayload(row: Long): RecoveryPayload {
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
    val encoding = textCharset().name()
    val size = data.fold(0) { n, field -> Math.addExact(n, field.size) }
    return RecoveryPayload(size, "cardio-v1-$encoding") { offset ->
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
