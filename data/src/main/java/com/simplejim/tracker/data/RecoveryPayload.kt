package com.simplejim.tracker.data

import androidx.sqlite.db.SupportSQLiteDatabase
import java.nio.charset.Charset
import java.util.UUID

internal const val MAX_FIELD_BYTES = 4 * 1024 * 1024
internal const val CHUNK_BYTES = 512 * 1024

/** Select only bounded BLOBs. TEXT substr counts code points and stops at a literal NUL. */
internal fun SupportSQLiteDatabase.largeText(
    table: String,
    column: String,
    key: Any,
    maxBytes: Int = MAX_FIELD_BYTES,
): String? {
    val source = SqlText(this, table, column, key)
    if (!source.isText || source.size > maxBytes) return null
    val bytes = ByteArray(source.size)
    for (offset in bytes.indices step CHUNK_BYTES) source.read(offset).copyInto(bytes, offset)
    return bytes.exactText(textCharset())
}

// Android's TEXT cursor can replace malformed bytes. Decode the raw SQLite bytes and
// accept only an exact round trip, including when the source really contains U+FFFD.
internal fun ByteArray.exactText(charset: Charset): String? =
    String(this, charset).takeIf { it.toByteArray(charset).contentEquals(this) }

internal fun SupportSQLiteDatabase.textCharset(): Charset = query("PRAGMA encoding").use {
    check(it.moveToFirst())
    Charset.forName(it.getString(0))
}

private class SqlText(
    private val db: SupportSQLiteDatabase,
    table: String,
    column: String,
    private val key: Any,
) {
    // Table and column come only from the schema, never from stored content.
    private val value = "CAST($column AS BLOB)"
    private val row = "FROM $table WHERE id=?"
    val size: Int
    val isText: Boolean

    init {
        db.query("SELECT length($value), typeof($column) $row", arrayOf(key)).use {
            check(it.moveToFirst() && !it.isNull(0))
            size = it.getInt(0)
            isText = it.getString(1) == "text"
        }
    }

    fun read(offset: Int) = db.query(
        "SELECT substr($value,?,?) $row", arrayOf(offset + 1, CHUNK_BYTES, key),
    ).use {
        check(it.moveToFirst())
        it.getBlob(0)
    }
}

internal fun SupportSQLiteDatabase.preserveColumn(
    table: String, column: String, key: Any, reason: String, now: Long,
    workoutId: String? = null, cardioId: String? = null, source: String = table,
) {
    val text = SqlText(this, table, column, key)
    val encoding = if (text.isText) textCharset().name() else "binary"
    parts(source, key.toString(), text.size, reason, now, workoutId, cardioId, encoding, text::read)
}

// A damaged integer column can contain text or even a large BLOB. Keep those
// bytes in bounded slices. Numeric values use a lossless, typed decimal spelling.
internal fun SupportSQLiteDatabase.preserveInvalidNumber(
    table: String, column: String, key: Long, source: String, now: Long,
) {
    val sql = """SELECT typeof($column), CASE WHEN typeof($column) IN ('integer','real') THEN $column END
                 FROM $table WHERE id=?"""
    query(sql, arrayOf(key)).use { row ->
        check(row.moveToFirst())
        val type = row.getString(0)
        val number = when (type) {
            "integer" -> row.getLong(1).toString()
            "real" -> row.getDouble(1).toString()
            else -> null
        }
        val reason = "invalid $column ($type)"
        if (number != null) {
            preserve(source, key.toString(), number.encodeToByteArray(), reason, now, encoding = "sqlite-$type")
        } else {
            preserveColumn(table, column, key, reason, now, source = source)
        }
    }
}

internal fun SupportSQLiteDatabase.preserve(
    source: String, key: String, payload: ByteArray, reason: String, now: Long,
    workoutId: String? = null, cardioId: String? = null, encoding: String = "UTF-8",
) {
    parts(source, key, payload.size, reason, now, workoutId, cardioId, encoding) {
        payload.copyOfRange(it, minOf(it + CHUNK_BYTES, payload.size))
    }
}

internal fun SupportSQLiteDatabase.parts(
    source: String, key: String, size: Int, reason: String, now: Long,
    workoutId: String?, cardioId: String?, encoding: String, read: (Int) -> ByteArray,
) {
    val count = maxOf(1, (size + CHUNK_BYTES - 1) / CHUNK_BYTES)
    for (part in 0 until count) {
        val bytes = if (size == 0) byteArrayOf() else read(part * CHUNK_BYTES)
        check(bytes.size == minOf(CHUNK_BYTES, size - part * CHUNK_BYTES))
        val id = UUID.randomUUID().toString()
        execSQL(
            """INSERT INTO legacy_unreadable
               (id,source,original_key,part,part_count,byte_count,payload,encoding,reason,
                workout_id,cardio_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            arrayOf(id, source, key, part, count, size, bytes, encoding, reason, workoutId, cardioId, now, now),
        )
        query("SELECT payload FROM legacy_unreadable WHERE id=?", arrayOf(id)).use {
            check(it.moveToFirst() && it.getBlob(0).contentEquals(bytes))
        }
    }
}

internal fun SupportSQLiteDatabase.recoveryBytes(source: String, key: String, maxBytes: Int): ByteArray? {
    query(
        """SELECT part,part_count,byte_count,payload FROM legacy_unreadable
           WHERE source=? AND original_key=? AND resolved_at IS NULL ORDER BY part""",
        arrayOf(source, key),
    ).use { cursor ->
        if (!cursor.moveToFirst()) return null
        val size = cursor.getInt(2)
        if (size !in 0..maxBytes) return null
        val result = ByteArray(size)
        val count = cursor.getInt(1)
        var next = 0
        var offset = 0
        do {
            check(cursor.getInt(0) == next++ && cursor.getInt(1) == count && cursor.getInt(2) == size)
            val bytes = cursor.getBlob(3)
            bytes.copyInto(result, offset)
            offset += bytes.size
        } while (cursor.moveToNext())
        check(next == count && offset == size)
        return result
    }
}
