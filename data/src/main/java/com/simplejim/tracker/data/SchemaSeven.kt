package com.simplejim.tracker.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONException
import org.json.JSONObject

internal object UpgradeToSeven : Migration(6, 7) {
    private data class DateEdit(val revision: Long, val hasTime: Boolean)

    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE cardio_entry ADD COLUMN has_time INTEGER NOT NULL DEFAULT 1")

        // Only v6 could move an activity to another day. Find the most recent
        // unconsumed date change by revision, even if later reviews or edits
        // changed updated_at. Never infer precision from the clock reading alone.
        val latest = mutableMapOf<String, DateEdit>()
        db.query(
            """SELECT l.id,c.id,c.local_date,c.recorded_at,l.changed_at,c.revision
               FROM change_log l JOIN cardio_entry c ON c.id=l.entity_id
               WHERE l.entity='cardio' AND l.deleted_at IS NULL AND c.revision>0
                 AND length(CAST(l.id AS BLOB))<=128 AND length(CAST(c.id AS BLOB))<=128
                 AND length(CAST(c.local_date AS BLOB))<=64""",
        ).use { rows ->
            while (rows.moveToNext()) {
                val body = db.largeText("change_log", "before_json", rows.getString(0)) ?: continue
                val id = rows.getString(1)
                val revision = try {
                    val snapshot = JSONObject(body)
                    if (snapshot.getInt("version") != 1 || snapshot.getBoolean("deletion")) continue
                    val before = snapshot.getJSONObject("cardio")
                    if (before.id != id || before.getString("local_date") == rows.getString(2)) continue
                    before.getLong("revision")
                } catch (_: JSONException) {
                    // Unreadable evidence cannot establish a date change. Keep it intact.
                    continue
                }
                if (revision !in 0L until rows.getLong(5) || revision <= (latest[id]?.revision ?: -1L)) continue
                // Moving to today used the exact save tap. Earlier days used local noon.
                latest[id] = DateEdit(revision, hasTime = rows.getLong(3) == rows.getLong(4))
            }
        }
        for ((id, edit) in latest) {
            if (!edit.hasTime) db.execSQL("UPDATE cardio_entry SET has_time=0 WHERE id=?", arrayOf(id))
        }
    }
}
