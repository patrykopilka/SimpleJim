package com.simplejim.tracker.data

import android.content.ContentValues
import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

internal val JSONObject.id: String get() = getString("id")

internal fun SupportSQLiteDatabase.captureRows(
    table: String, columns: List<String>, where: String, key: Any,
): List<JSONObject> {
    val projection = columns.joinToString(",") { if (it == "notes" || it == "recorded_name") inlineText(it) else it }
    return query("SELECT id,$projection FROM $table WHERE $where", arrayOf(key)).use { rows ->
        buildList {
            while (rows.moveToNext()) {
                val id = rows.getString(0)
                val row = JSONObject().put("id", id)
                columns.forEachIndexed { index, column ->
                    val field = index + 1
                    when (rows.getType(field)) {
                        Cursor.FIELD_TYPE_INTEGER -> row.put(column, rows.getLong(field))
                        Cursor.FIELD_TYPE_STRING -> row.put(column, rows.getString(field))
                        Cursor.FIELD_TYPE_NULL -> {
                            if (column == "notes" || column == "recorded_name") {
                                row.put(column, checkNotNull(largeText(table, column, id)))
                            } else row.put(column, JSONObject.NULL)
                        }
                        else -> error("Unexpected snapshot field type")
                    }
                }
                add(row)
            }
        }
    }
}

// Restore from an allowlist. The JSON cannot supply a table name, column name,
// parent link or SQL expression to a write.
internal fun JSONObject.values(columns: List<String>) = ContentValues().also { result ->
    for (name in columns) {
        when (val value = get(name)) {
            JSONObject.NULL -> result.putNull(name)
            is String -> result.put(name, value)
            is Int -> result.put(name, value)
            is Long -> result.put(name, value)
            else -> error("Invalid change field")
        }
    }
}

/** Receipt for a single committed edit or deletion. Each entity owns its snapshot format. */
internal class LoggedChange(
    val changeId: String,
    val entityId: String,
    val revision: Long,
    val deletion: Boolean,
    val byteCount: Int,
    val checksum: ByteArray,
)

private fun ByteArray.checksum() = MessageDigest.getInstance("SHA-256").digest(this)

// Workouts migrated from v3 can have a null starting revision.
internal val JSONObject.revision: Long get() = if (isNull("revision")) 0L else getLong("revision")

internal fun SupportSQLiteDatabase.logChange(
    entity: String, snapshot: JSONObject, now: Long, deletion: Boolean,
): LoggedChange {
    val header = snapshot.getJSONObject(entity)
    val body = snapshot.put("version", 1).put("deletion", deletion).toString()
    val change = UUID.randomUUID().toString()
    execSQL(
        """INSERT INTO change_log(id,entity,entity_id,before_json,changed_at,created_at,updated_at)
           VALUES (?,?,?,?,?,?,?)""",
        arrayOf<Any>(change, entity, header.id, body, now, now, now),
    )
    val encoded = body.toByteArray(textCharset())
    return LoggedChange(change, header.id, Math.addExact(header.revision, 1L), deletion, encoded.size, encoded.checksum())
}

internal fun SupportSQLiteDatabase.readChange(entity: String, change: LoggedChange): JSONObject {
    val available = query(
        "SELECT changed_at FROM change_log WHERE id=? AND entity=? AND entity_id=? AND deleted_at IS NULL",
        arrayOf(change.changeId, entity, change.entityId),
    ).use {
        // An open screen may outlive the recovery window, even when cleanup was deferred.
        it.moveToFirst() && (!change.deletion || it.getLong(0) > deletionCutoff(System.currentTimeMillis()))
    }
    if (!available) throw WorkoutRevisionConflict()
    // A workout can exceed both one CursorWindow and the limit for a single field.
    // Bound the read by the original size and reject a damaged log before any write.
    val body = checkNotNull(largeText("change_log", "before_json", change.changeId, change.byteCount))
    check(body.toByteArray(textCharset()).checksum().contentEquals(change.checksum))
    val json = JSONObject(body)
    check(json.getInt("version") == 1 && json.getBoolean("deletion") == change.deletion)
    val header = json.getJSONObject(entity)
    check(header.id == change.entityId && header.revision == change.revision - 1)
    return json
}

internal fun SupportSQLiteDatabase.consumeChange(change: LoggedChange, now: Long) {
    check(update("change_log", 0, ContentValues().apply {
        put("deleted_at", now)
        put("updated_at", now)
    }, "id=? AND deleted_at IS NULL", arrayOf(change.changeId)) == 1)
}
