package com.simplejim.tracker.data

import android.util.JsonReader
import android.util.JsonToken
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.IOException

// A damaged timestamp alone must never authorize permanent removal. Check an actual deletion
// of this ID and revision, not an edit, consumed Undo or an earlier deletion of the same row.
// Read only the envelope and header fields. No stored JSON supplies a target for a write.
private fun matchesDeletion(body: String, entity: String, id: String, revision: Long): Boolean {
    return try {
        JsonReader(body.reader()).use { reader ->
            var version = false
            var deletion = false
            var sameId = false
            var previousRevision = false
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "version" -> version = reader.integer() == 1L
                    "deletion" -> deletion = reader.nextBoolean()
                    entity -> {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "id" -> sameId = reader.nextString() == id
                                "revision" -> {
                                    // The first edit of a migrated workout advances null to 1.
                                    if (reader.peek() == JsonToken.NULL) {
                                        reader.nextNull()
                                        previousRevision = entity == "workout" && revision == 1L
                                    } else previousRevision = reader.integer() == revision - 1
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            version && deletion && sameId && previousRevision && reader.peek() == JsonToken.END_DOCUMENT
        }
    } catch (_: IOException) {
        false
    } catch (_: IllegalStateException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}

private fun SupportSQLiteDatabase.expiredIds(entity: String, cutoff: Long): Set<String> {
    val workout = entity == "workout"
    val table = if (workout) "workout" else "cardio_entry"
    val scope = if (workout) "a.status='done' AND a.draft_slot IS NULL" else "1"
    // Keep both the recovery bytes and their original links, even for dismissed warnings.
    val sql = """SELECT a.id, a.revision, l.id FROM $table a JOIN change_log l ON l.entity_id=a.id
                 WHERE $scope AND typeof(a.deleted_at)='integer' AND a.deleted_at<=?
                   AND a.deleted_at=a.updated_at AND typeof(a.revision)='integer' AND a.revision>0
                   AND l.entity=? AND l.deleted_at IS NULL AND l.changed_at=a.deleted_at
                   AND l.created_at=l.changed_at AND l.updated_at=l.changed_at
                   AND NOT EXISTS(SELECT 1 FROM legacy_unreadable r WHERE r.${entity}_id=a.id)"""
    return query(sql, arrayOf<Any>(cutoff, entity)).use { rows ->
        buildSet {
            while (rows.moveToNext()) {
                val id = rows.getString(0)
                // The same upper bound as a portable backup. Defer unsafe or oversized evidence.
                val body = largeText("change_log", "before_json", rows.getString(2), 16 * 1024 * 1024) ?: continue
                if (matchesDeletion(body, entity, id, rows.getLong(1))) add(id)
            }
        }
    }
}

/** Caller holds a recovery-checked Room write transaction, including the backup generation update. */
internal fun SupportSQLiteDatabase.purgeExpired(cutoff: Long): Int {
    check(inTransaction())
    var count = 0
    for (entity in listOf("workout", "cardio")) {
        val table = if (entity == "workout") "workout" else "cardio_entry"
        for (batch in expiredIds(entity, cutoff).chunked(200)) {
            val ids = batch.toTypedArray()
            val parameters = batch.joinToString(",") { "?" }
            if (entity == "workout") {
                // Include siblings retained for earlier edits. Exercise definitions can be shared.
                delete("set_entry", "workout_exercise_id IN " +
                    "(SELECT id FROM workout_exercise WHERE workout_id IN ($parameters))", ids)
                delete("workout_exercise", "workout_id IN ($parameters)", ids)
            }
            // Even consumed changes must have a parent when an archive is validated.
            delete("change_log", "entity=? AND entity_id IN ($parameters)", arrayOf(entity, *ids))
            val scope = if (entity == "workout") "status='done' AND draft_slot IS NULL" else "1"
            val removed = delete(table, "$scope AND deleted_at<=? AND id IN ($parameters)", arrayOf<Any>(cutoff, *ids))
            check(removed == batch.size)
            count += removed
        }
    }
    return count
}
