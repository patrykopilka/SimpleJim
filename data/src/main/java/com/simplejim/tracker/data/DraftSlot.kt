package com.simplejim.tracker.data

import android.content.ContentValues
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.model.WorkoutSession
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.json.JSONException

internal fun SupportSQLiteDatabase.currentSlot(): DraftToken =
    query(
        "SELECT id, draft_state, revision, status, draft_slot, deleted_at FROM workout " +
            "WHERE draft_slot IS NOT NULL OR status = 'draft'",
    ).use { rows ->
        check(rows.count == 1 && rows.moveToFirst()) { "Invalid workout draft count" }
        check(rows.getString(3) == "draft" && rows.getInt(4) == 1 && rows.isNull(5))
        val state = rows.getString(1)
        check(state == "empty" || state == "editing" || state == "blocked")
        check(!rows.isNull(2) && rows.getLong(2) >= 0)
        DraftToken(rows.getString(0), state, rows.getLong(2))
    }

internal fun SupportSQLiteDatabase.readSlot(retryBlocked: Boolean): StoredDraft {
    val token = currentSlot()
    return when (token.state) {
        "empty" -> StoredDraft(token)
        "blocked" -> readBlocked(token, retryBlocked)
        else -> {
            val (notes, date) = query(
                "SELECT ${inlineText("notes")}, local_date FROM workout WHERE id = ?", arrayOf(token.id),
            ).use { rows ->
                check(rows.moveToFirst())
                requiredText(rows, 0, "workout", "notes", token.id) to rows.getString(1)?.let(LocalDate::parse)
            }
            StoredDraft(token, WorkoutDraft(notes, readDraftExercises(token.id), date))
        }
    }
}

private fun SupportSQLiteDatabase.readBlocked(token: DraftToken, retry: Boolean): StoredDraft {
    val (recoveryId, encoding) = query(
        "SELECT id, encoding FROM legacy_unreadable WHERE source = 'workout_draft' AND original_key = '1' " +
            "AND workout_id = ? AND part = 0 AND resolved_at IS NULL", arrayOf(token.id),
    ).use { rows ->
        check(rows.moveToFirst())
        rows.getString(0) to rows.getString(1)
    }
    val blocked = StoredDraft(token, recoveryId = recoveryId)
    if (!retry) return blocked
    val bytes = recoveryBytes("workout_draft", "1", 4 * 1024 * 1024) ?: return blocked
    val decoded = try {
        WorkoutDraftJson.decode(String(bytes, charset(encoding)))
    } catch (_: JSONException) {
        return blocked
    } catch (_: IllegalArgumentException) {
        return blocked
    } catch (_: java.time.DateTimeException) {
        return blocked
    }
    return StoredDraft(storeEditingSlot(token, decoded), decoded)
}

private const val SLOT_WHERE =
    "id = ? AND status = 'draft' AND draft_slot = 1 AND draft_state = ? AND revision = ? AND deleted_at IS NULL"

private fun DraftToken.bindings() = arrayOf<Any>(id, state, revision)

private fun SupportSQLiteDatabase.updateSlot(token: DraftToken, values: ContentValues) {
    if (update("workout", 0, values, SLOT_WHERE, token.bindings()) != 1) throw DraftRevisionConflict()
}

internal fun SupportSQLiteDatabase.storeEditingSlot(token: DraftToken, draft: WorkoutDraft): DraftToken {
    val revision = Math.addExact(token.revision, 1L)
    val now = System.currentTimeMillis()
    draftRows(token.id, draft, now)
    if (token.state == "blocked") resolveDraft(token.id, now)
    updateSlot(token, ContentValues().apply {
        put("notes", draft.notes)
        put("local_date", draft.performedDate?.toString())
        put("revision", revision)
        put("draft_state", "editing")
        put("updated_at", now)
        put("details_incomplete", false)
    })
    return DraftToken(token.id, "editing", revision)
}

private fun SupportSQLiteDatabase.resolveDraft(id: String, now: Long) {
    update("legacy_unreadable", 0, ContentValues().apply {
        put("resolved_at", now)
        put("updated_at", now)
    }, "workout_id = ? AND source = 'workout_draft' AND resolved_at IS NULL", arrayOf(id))
}

internal fun SupportSQLiteDatabase.clearSlot(token: DraftToken): DraftToken {
    val now = System.currentTimeMillis()
    removeDraftRows(token.id)
    val hasReference = query(
        "SELECT 1 FROM legacy_unreadable WHERE workout_id = ? LIMIT 1", arrayOf(token.id),
    ).use { it.moveToFirst() }
    if (hasReference) {
        updateSlot(token, ContentValues().apply {
            put("status", "retired_draft")
            putNull("draft_slot")
            putNull("draft_state")
            putNull("revision")
            putNull("local_date")
            put("notes", "")
            put("updated_at", now)
        })
        resolveDraft(token.id, now)
    } else {
        if (delete("workout", SLOT_WHERE, token.bindings()) != 1) throw DraftRevisionConflict()
    }
    return insertEmptySlot(Math.addExact(token.revision, 1L), now)
}

internal fun SupportSQLiteDatabase.promoteSlot(
    token: DraftToken,
    workout: WorkoutSession,
    key: Long,
    day: LocalDate,
    zone: ZoneId,
): DraftToken {
    updateSlot(token, ContentValues().apply {
        put("status", "done")
        putNull("draft_slot")
        putNull("draft_state")
        putNull("revision")
        put("session_key", key)
        put("saved_at", workout.savedAt)
        put("performed_at", workout.performedAt)
        put("updated_at", workout.savedAt)
        put("local_date", day.toString())
        put("zone", zone.id)
        put("zone_inferred", false)
        put("notes", workout.notes)
        put("details_incomplete", false)
        put("from_v3", false)
    })
    // The unique slot must be released before we insert its replacement.
    return insertEmptySlot(Math.addExact(token.revision, 1L), workout.savedAt)
}

internal fun SupportSQLiteDatabase.insertEmptySlot(revision: Long, now: Long): DraftToken {
    val id = UUID.randomUUID().toString()
    execSQL(
        "INSERT INTO workout (id, created_at, updated_at, status, from_v3, zone_inferred, notes, " +
            "details_incomplete, draft_slot, draft_state, revision) VALUES (?, ?, ?, 'draft', 0, 0, '', 0, 1, 'empty', ?)",
        arrayOf(id, now, now, revision),
    )
    return DraftToken(id, "empty", revision)
}
