package com.simplejim.tracker.data

import android.database.Cursor
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.hasUnpairedSurrogate
import java.nio.charset.Charset
import java.util.Base64

// Format 1 is an explicit list in parent-first order. A Room migration must never
// silently change an old file's meaning or include a new device-local table.
internal val backupTables = listOf(
    BackupTable(
        "app_settings",
        text = "group_key sex age bodyweight weight_unit vo2_source vo2_value vo2_day design theme",
    ),
    BackupTable(
        "exercise",
        text = "name strength_key catalog_key kind load_rule unit_override notes",
        integers = "weight_step rest_seconds",
        flags = "archived",
    ),
    BackupTable("exercise_alias", text = "normalized_name exercise_id"),
    BackupTable(
        "workout",
        text = "status local_date zone name notes draft_state",
        integers = "session_key saved_at performed_at started_at ended_at draft_slot revision",
        flags = "from_v3 zone_inferred details_incomplete",
    ),
    BackupTable(
        "workout_exercise",
        text = "workout_id exercise_id recorded_name superset_key notes",
        integers = "position original_position draft_exercise_key",
        flags = "apply_name_merges legacy_paused_bench",
    ),
    BackupTable(
        "set_entry",
        text = "workout_exercise_id draft_set_key load_exact_text load_unit raw_load raw_reps load_kind side note",
        integers = "position original_position load_thousandths reps duration_s reps_left",
        flags = "warm_up done technique_ok to_failure",
    ),
    BackupTable(
        "cardio_entry",
        text = "entry_key kind distance_unit local_date zone notes source source_key",
        integers = "recorded_at duration_seconds distance_thousandths incline_thousandths floor_thousandths " +
            "level_thousandths revision",
        flags = "from_v3 zone_inferred counts confirmed all_out details_incomplete has_time",
    ),
    BackupTable(
        "legacy_unreadable",
        text = "source original_key encoding reason workout_id cardio_id",
        integers = "part part_count byte_count resolved_at",
        blobs = "payload",
    ),
    BackupTable("change_log", text = "entity entity_id before_json", integers = "changed_at"),
)

private enum class Kind { TEXT, INTEGER, FLAG, BLOB }

// Notes can exceed a CursorWindow. Snapshots contain several such fields at once.
private fun maxTextBytes(name: String) = when (name) {
    "before_json" -> 16 * 1024 * 1024
    "notes", "recorded_name", "name", "strength_key", "normalized_name",
    "draft_set_key", "raw_load", "raw_reps" -> MAX_FIELD_BYTES
    "id" -> 256
    else -> 65536
}

private class Column(val name: String, val kind: Kind, table: String) {
    private val limit = if (table == "app_settings") MAX_SETTING_BYTES else maxTextBytes(name)
    // Select bounded raw bytes so Android cannot silently repair damaged UTF-8.
    // A non-null value of the wrong type is an error, including on optional fields.
    val projection = when (kind) {
        Kind.TEXT -> "CASE WHEN $name IS NULL THEN NULL WHEN typeof($name)='text' AND " +
            "length(CAST($name AS BLOB))<=65536 THEN CAST($name AS BLOB) ELSE 0 END"
        Kind.BLOB -> "CASE WHEN typeof($name)='blob' AND length($name)<=$CHUNK_BYTES THEN $name ELSE 0 END"
        Kind.INTEGER, Kind.FLAG -> "CASE WHEN typeof($name) IN ('integer','null') THEN $name ELSE '' END"
    }

    fun read(db: SupportSQLiteDatabase, table: String, row: Cursor, index: Int, charset: Charset): Any? {
        if (row.isNull(index)) return null
        return when (kind) {
            Kind.INTEGER, Kind.FLAG -> {
                check(row.getType(index) == Cursor.FIELD_TYPE_INTEGER)
                row.getLong(index).also { check(kind != Kind.FLAG || it in 0..1) }
            }
            Kind.BLOB -> {
                check(row.getType(index) == Cursor.FIELD_TYPE_BLOB)
                row.getBlob(index)
            }
            Kind.TEXT -> if (row.getType(index) == Cursor.FIELD_TYPE_BLOB) {
                val bytes = row.getBlob(index)
                check(bytes.size <= limit)
                checkNotNull(bytes.exactText(charset))
            } else {
                check(index != 0)
                val key = checkNotNull(row.getBlob(0).exactText(charset))
                checkNotNull(db.largeText(table, name, key, limit))
            }
        }
    }

    fun parse(reader: JsonReader): Any? {
        require(reader.nextName() == name)
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            return null // SQLite also enforces the required columns.
        }
        return when (kind) {
            Kind.INTEGER, Kind.FLAG -> reader.integer().also { require(kind != Kind.FLAG || it in 0..1) }
            Kind.TEXT -> {
                require(reader.peek() == JsonToken.STRING)
                val text = reader.nextString()
                require(text.length <= limit && !text.hasUnpairedSurrogate() && text.toByteArray().size <= limit)
                text
            }
            Kind.BLOB -> {
                require(reader.peek() == JsonToken.STRING)
                val base64 = reader.nextString()
                require(base64.length <= (CHUNK_BYTES + 2) / 3 * 4)
                Base64.getDecoder().decode(base64).also { require(it.size <= CHUNK_BYTES) }
            }
        }
    }
}

// nextLong() can round through Double on overflow. Only accept exact decimal integers.
internal fun JsonReader.integer(): Long {
    require(peek() == JsonToken.NUMBER)
    return nextString().toLong()
}

internal class BackupTable(
    val name: String,
    text: String,
    integers: String = "",
    flags: String = "",
    blobs: String = "",
) {
    private val columns = buildList {
        fun fields(names: String, kind: Kind) {
            if (names.isNotBlank()) names.split(' ').forEach { add(Column(it, kind, name)) }
        }
        fields("id $text", Kind.TEXT)
        fields(integers, Kind.INTEGER)
        fields(flags, Kind.FLAG)
        fields(blobs, Kind.BLOB)
        fields("created_at updated_at deleted_at", Kind.INTEGER)
    }
    val fileName = "$name.jsonl"
    val insert = "INSERT INTO $name (${columns.joinToString { it.name }}) VALUES (${columns.joinToString { "?" }})"

    fun write(db: SupportSQLiteDatabase, out: RowWriter): Long {
        val charset = db.textCharset()
        val query = "SELECT ${columns.joinToString { it.projection }} FROM $name ORDER BY id"
        var count = 0L
        db.query(query).use { rows ->
            while (rows.moveToNext()) {
                val json = JsonWriter(out).beginObject()
                columns.forEachIndexed { index, field ->
                    json.name(field.name)
                    when (val value = field.read(db, name, rows, index, charset)) {
                        null -> json.nullValue()
                        is Long -> json.value(value)
                        is String -> json.value(value)
                        is ByteArray -> json.value(Base64.getEncoder().encodeToString(value))
                    }
                }
                json.endObject()
                out.endRow()
                count++
            }
        }
        return count
    }

    fun parse(reader: JsonReader): List<Any?> {
        reader.beginObject()
        val values = columns.map { it.parse(reader) }
        reader.endObject()
        require(reader.peek() == JsonToken.END_DOCUMENT)
        require(!(values.first() as String?).isNullOrBlank())
        return values
    }
}
