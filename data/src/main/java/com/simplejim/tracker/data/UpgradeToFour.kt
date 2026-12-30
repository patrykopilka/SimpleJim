package com.simplejim.tracker.data

import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.WorkoutDraftJson
import java.time.DateTimeException
import java.time.ZoneId
import org.json.JSONException

internal fun SupportSQLiteDatabase.initializeDraft() {
    insertEmptySlot(0, System.currentTimeMillis())
}

/** Room owns the transaction. No preference edits or other external writes on this path. */
internal class UpgradeToFour(private val context: Context) : Migration(3, 4) {
    var converted = false
        private set
    private var inputs: LegacyReviews? = null
    private val zone by lazy { ZoneId.systemDefault() }

    override fun migrate(db: SupportSQLiteDatabase) {
        converted = true
        val frozen = inputs ?: LegacyReviews.capture(context).also { inputs = it }
        val now = System.currentTimeMillis()
        db.createVersionFour()
        db.migrateSessions(zone, now)
        db.migrateCardio(zone, now)
        db.migrateDraft(now)
        frozen.apply(db, now)
        db.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) { "Unlinked history" } }
        db.query("PRAGMA quick_check").use {
            check(it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext()) { "Storage check failed" }
        }
    }

    // FrameworkSQLite may retry the entire upgrade before opening the final handle.
    fun opened() {
        inputs = null
    }
}

private fun SupportSQLiteDatabase.migrateDraft(now: Long) {
    var revision = 0L
    var present = false
    val source = """SELECT id, CASE WHEN typeof(revision)='integer' THEN revision END,
                           payload_json IS NOT NULL FROM workout_draft ORDER BY id"""
    query(source).use { cursor ->
        while (cursor.moveToNext()) {
            val key = cursor.getLong(0)
            if (key == 1L) {
                // The new UUID isolates this slot from old tokens. Keep a readable
                // draft editable even when its old counter cannot advance.
                if (cursor.isNull(1) || cursor.getLong(1) !in 0L until Long.MAX_VALUE) {
                    preserveInvalidNumber("workout_draft", "revision", key, "workout_draft_revision", now)
                } else {
                    revision = cursor.getLong(1)
                }
                present = cursor.getInt(2) != 0
            } else if (cursor.getInt(2) != 0) {
                preserveColumn("workout_draft", "payload_json", key, "unexpected draft", now)
            } else {
                preserve("workout_draft", key.toString(), byteArrayOf(), "unexpected empty draft", now)
            }
        }
    }
    val token = insertEmptySlot(revision, now)
    val draft = if (present) largeText("workout_draft", "payload_json", 1)?.let(::decodeDraft) else null
    if (draft != null) {
        draftRows(token.id, draft, now)
        execSQL(
            "UPDATE workout SET draft_state='editing',notes=?,local_date=? WHERE id=?",
            arrayOf(draft.notes, draft.performedDate?.toString(), token.id),
        )
    } else if (present) {
        preserveColumn("workout_draft", "payload_json", 1, "unreadable draft", now, workoutId = token.id)
        execSQL("UPDATE workout SET draft_state='blocked',details_incomplete=1 WHERE id=?", arrayOf(token.id))
    }
    val restored = readSlot(retryBlocked = false)
    check(restored.token.id == token.id && restored.revision == revision && restored.draft == draft)
    check(restored.blocked == (present && draft == null))
}

internal fun decodeDraft(payload: String): WorkoutDraft? = try {
    WorkoutDraftJson.decode(payload)
} catch (_: JSONException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: DateTimeException) {
    null
}
