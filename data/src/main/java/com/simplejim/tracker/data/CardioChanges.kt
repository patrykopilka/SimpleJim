package com.simplejim.tracker.data

import android.content.ContentValues
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioInputResult
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.toCardioDraft
import com.simplejim.tracker.cardio.toCardioEntry
import com.simplejim.tracker.workoutPerformedAt
import java.time.Instant
import java.time.ZoneId
import org.json.JSONObject

// The public activity key of an upgraded entry can differ from its permanent row UUID.
class CardioEdit internal constructor(val entry: CardioEntry, internal val rowId: String)

class CardioUndo internal constructor(val id: String, internal val change: LoggedChange) {
    val deletion: Boolean get() = change.deletion
    val revision: Long get() = change.revision
}

private val cardioFields = listOf(
    "recorded_at", "local_date", "has_time", "duration_seconds", "distance_thousandths", "distance_unit",
    "incline_thousandths", "floor_thousandths", "level_thousandths", "details_incomplete",
    "counts", "confirmed", "all_out",
)

private suspend fun <T> WorkoutDatabase.cardioTransaction(block: SupportSQLiteDatabase.() -> T): T =
    withTransaction {
        val db = openHelper.writableDatabase
        db.requireRecoveryComplete()
        db.block()
    }

suspend fun WorkoutDatabase.openCardioEdit(id: String): CardioEdit = cardioTransaction {
    val entry = savedCardio(id).singleOrNull() ?: throw WorkoutRevisionConflict()
    val rowId = query("SELECT id FROM cardio_entry WHERE entry_key=?", arrayOf(id)).use {
        check(it.moveToFirst())
        it.getString(0)
    }
    CardioEdit(entry, rowId)
}

suspend fun WorkoutDatabase.saveCardioEdit(edit: CardioEdit, replacement: CardioEntry): CardioUndo =
    changeCardio(edit, replacement, Instant.now())

suspend fun WorkoutDatabase.deleteCardio(edit: CardioEdit): CardioUndo =
    changeCardio(edit, null, Instant.now())

private suspend fun WorkoutDatabase.changeCardio(
    edit: CardioEdit, replacement: CardioEntry?, tap: Instant,
): CardioUndo = cardioTransaction {
    val old = edit.entry
    if (savedCardio(old.id).singleOrNull() != old) throw WorkoutRevisionConflict()
    val before = captureRows(
        "cardio_entry", cardioFields + listOf("entry_key", "kind", "zone", "revision"),
        "entry_key=? AND deleted_at IS NULL", old.id,
    ).single()
    if (before.id != edit.rowId) throw WorkoutRevisionConflict()
    // Reserve one revision for the change itself and one for its immediate Undo.
    check(old.revision <= Long.MAX_VALUE - 2)
    val now = tap.toEpochMilli()
    val fields = if (replacement == null) {
        ContentValues().apply { put("deleted_at", now) }
    } else old.changes(replacement, tap)
    val change = logChange("cardio", JSONObject().put("cardio", before), now, deletion = replacement == null)
    advanceCardio(edit.rowId, old.id, old.revision, deleted = false, fields, now)
    CardioUndo(old.id, change)
}

private fun CardioEntry.changes(next: CardioEntry, tap: Instant): ContentValues {
    // Apply the logging form's validation at the write boundary, including precision and
    // absent vs zero. The caller cannot change the identity, kind, timestamp or time zone.
    val day = requireNotNull(next.localDate)
    val activity = CardioKind.valueOf(kind)
    val parsed = next.toCardioDraft().toCardioEntry(activity)
    require(parsed is CardioInputResult.Valid)
    val checked = parsed.entry.copy(
        id = id, recordedAt = recordedAt, localDate = day, zoneId = zoneId, hasTime = hasTime,
    )
    require(checked == next.copy(detailsIncomplete = false, revision = 0))

    return ContentValues().apply {
        if (durationSeconds != next.durationSeconds) put("duration_seconds", next.durationSeconds)
        if (activity == CardioKind.STAIRS) {
            if (floorThousandths != next.floorThousandths) put("floor_thousandths", next.floorThousandths)
            if (levelThousandths != next.levelThousandths) put("level_thousandths", next.levelThousandths)
        } else {
            if (distanceThousandths != next.distanceThousandths) put("distance_thousandths", next.distanceThousandths)
            if (distanceUnit != next.distanceUnit) put("distance_unit", next.distanceUnit)
            if (activity == CardioKind.TREADMILL && inclineThousandths != next.inclineThousandths) {
                put("incline_thousandths", next.inclineThousandths)
            }
        }
        // Changing only the date cannot repair unreadable measurements or change reviews.
        if (size() > 0) {
            // A corrected run needs a fresh review. An explicit exclusion still applies.
            put("confirmed", false)
            put("all_out", false)
            put("details_incomplete", false)
        }
        if (day != localDate) {
            val zone = ZoneId.of(requireNotNull(zoneId))
            put("recorded_at", requireNotNull(workoutPerformedAt(day, tap, zone)))
            put("local_date", day.toString())
            put("has_time", day == tap.atZone(zone).toLocalDate())
        }
    }
}

suspend fun WorkoutDatabase.undoCardio(token: CardioUndo) = cardioTransaction {
    val change = token.change
    val before = readChange("cardio", change).getJSONObject("cardio")
    check(before.getString("entry_key") == token.id)
    val now = System.currentTimeMillis()
    val fields = before.values(cardioFields).apply { putNull("deleted_at") }
    advanceCardio(change.entityId, token.id, change.revision, change.deletion, fields, now)
    consumeChange(change, now)
}

private fun SupportSQLiteDatabase.advanceCardio(
    rowId: String, key: String, revision: Long, deleted: Boolean, fields: ContentValues, now: Long,
) {
    fields.put("revision", Math.addExact(revision, 1L))
    fields.put("updated_at", now)
    val expected = if (deleted) "IS NOT NULL" else "IS NULL"
    val where = "id=? AND entry_key=? AND revision=? AND deleted_at $expected"
    if (update("cardio_entry", 0, fields, where, arrayOf<Any>(rowId, key, revision)) != 1) {
        throw WorkoutRevisionConflict()
    }
    markBackupPending()
}
