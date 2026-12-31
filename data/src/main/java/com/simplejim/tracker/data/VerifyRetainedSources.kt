package com.simplejim.tracker.data

import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

/**
 * Read-only precondition for retiring the 1.1 sources, in the same transaction as retirement.
 * Only the v3 reader, never a writer, is replayed. A failed comparison leaves all copies intact.
 */
internal fun SupportSQLiteDatabase.verifyRetainedSources() {
    try {
        // The live editor must still open. Do not retry a blocked draft or
        // compare this potentially newer draft against the migration input.
        readSlot(retryBlocked = false)
        val copies = RecoveryCopies(this)
        verifyImportedWorkouts(copies)
        verifyImportedCardio(copies)
        verifyDraftExceptions(copies)
        verifyReviewInputs(copies)
        copies.checkComplete()
    } catch (error: DateTimeException) {
        throw IllegalStateException("Invalid imported day", error)
    } catch (error: IllegalArgumentException) {
        throw IllegalStateException("Invalid imported observation", error)
    }
}

private fun recordedDay(at: Long, zone: String?) =
    Instant.ofEpochMilli(at).atZone(ZoneId.of(checkNotNull(zone))).toLocalDate().toString()

private fun SupportSQLiteDatabase.countRows(source: String) =
    compileStatement("SELECT COUNT(*) FROM $source").use { it.simpleQueryForLong() }

private fun SupportSQLiteDatabase.verifyImportedWorkouts(copies: RecoveryCopies) {
    val charset = textCharset()
    var imported = 0L
    forEachLegacySession(untimed = { key ->
        val (time, reason) = invalidNumberPayload("workout_sessions", "performed_at", key)
        copies.match("workout_performed_at", key.toString(), time, reason)
        val notes = columnPayload("workout_sessions", "notes", key)
        val exercises = columnPayload("workout_sessions", "exercises_json", key)
        copies.match("workout_notes", key.toString(), notes, "unreadable workout time")
        copies.match("workout_sessions", key.toString(), exercises, "unreadable workout time")
    }) { key, at, readableNote, decoded ->
        // Use the zone recorded at conversion, even if the user has travelled since then.
        // Compare notes inside SQLite so large values and embedded zeros are safe.
        val id = query(
            """SELECT w.id, w.local_date, w.zone, CAST(w.notes AS BLOB)=CAST(old.notes AS BLOB), w.notes=''
               FROM workout_sessions old JOIN workout w ON w.session_key=old.id
               WHERE old.id=? AND w.from_v3=1 AND w.status='done' AND w.deleted_at IS NULL
                 AND w.saved_at=old.id AND w.performed_at=old.performed_at AND w.zone_inferred=1
                 AND typeof(w.notes)='text' AND w.details_incomplete=?""",
            arrayOf<Any>(key, if (decoded.incomplete) 1 else 0),
        ).use { row ->
            check(row.moveToFirst() && row.getString(1) == recordedDay(at, row.getString(2)))
            check(row.getInt(if (readableNote) 3 else 4) == 1)
            checkNotNull(row.getString(0))
        }
        verifyExercises(id, decoded, charset)
        if (!readableNote) {
            val notes = columnPayload("workout_sessions", "notes", key)
            copies.match("workout_notes", key.toString(), notes, "unreadable or oversized note", workout = id)
        }
        if (decoded.incomplete) {
            val exercises = columnPayload("workout_sessions", "exercises_json", key)
            copies.match("workout_sessions", key.toString(), exercises, "incomplete exercises", workout = id)
        }
        imported++
    }
    check(imported == countRows("workout WHERE from_v3=1"))
}

private fun SupportSQLiteDatabase.verifyImportedCardio(copies: RecoveryCopies) {
    var imported = 0L
    forEachLegacyCardio { row, entry, reason ->
        val id = if (entry == null) null else {
            imported++
            query(
                """SELECT id, local_date, zone FROM cardio_entry
                   WHERE from_v3=1 AND zone_inferred=1 AND has_time=1 AND deleted_at IS NULL AND entry_key=?
                     AND $CARDIO_STATE_VALID AND typeof(local_date)='text' AND typeof(zone)='text'
                     AND recorded_at=? AND kind=? AND duration_seconds=? AND distance_thousandths IS ?
                     AND distance_unit IS ? AND incline_thousandths IS ? AND floor_thousandths IS ?
                     AND level_thousandths IS ? AND details_incomplete=?""",
                arrayOf<Any?>(
                    entry.id, entry.recordedAt, entry.kind, entry.durationSeconds, entry.distanceThousandths,
                    entry.distanceUnit, entry.inclineThousandths, entry.floorThousandths, entry.levelThousandths,
                    if (reason == null) 0 else 1,
                ),
            ).use { result ->
                check(result.moveToFirst() && result.getString(1) == recordedDay(entry.recordedAt, result.getString(2)))
                checkNotNull(result.getString(0))
            }
        }
        if (reason != null) copies.match("cardio_entries", "rowid:$row", cardioPayload(row), reason, cardio = id)
    }
    check(imported == countRows("cardio_entry WHERE from_v3=1"))
}

// A valid draft may have been changed, promoted or discarded. Only its exceptional
// originals have immutable counterparts. A damaged counter and damaged text are separate.
private fun SupportSQLiteDatabase.verifyDraftExceptions(copies: RecoveryCopies) {
    query(
        """SELECT id, typeof(revision)='integer' AND revision>=0 AND revision<9223372036854775807,
                  payload_json IS NOT NULL FROM workout_draft""",
    ).use { rows ->
        while (rows.moveToNext()) {
            val key = rows.getLong(0)
            val present = rows.getInt(2) == 1
            if (key == 1L) {
                if (rows.getInt(1) != 1) {
                    val (value, reason) = invalidNumberPayload("workout_draft", "revision", key)
                    copies.match("workout_draft_revision", "1", value, reason)
                }
                if (!present || largeText("workout_draft", "payload_json", key)?.let(::decodeDraft) != null) continue
                val owner = query(
                    """SELECT w.id FROM legacy_unreadable u JOIN workout w ON u.workout_id=w.id
                       WHERE u.source='workout_draft' AND u.original_key='1' AND u.part=0 AND w.from_v3=0
                         AND ((u.resolved_at IS NULL AND w.status='draft' AND w.draft_state='blocked')
                              OR (u.resolved_at IS NOT NULL AND w.status IN ('retired_draft','draft','done')
                                  AND w.draft_state IS NOT 'blocked'))""",
                ).use { row ->
                    check(row.moveToFirst())
                    checkNotNull(row.getString(0))
                }
                val text = columnPayload("workout_draft", "payload_json", key)
                copies.match("workout_draft", "1", text, "unreadable draft", workout = owner)
            } else if (present) {
                val text = columnPayload("workout_draft", "payload_json", key)
                copies.match("workout_draft", key.toString(), text, "unexpected draft")
            } else {
                copies.match("workout_draft", key.toString(), byteArrayOf().asRecoveryPayload(), "unexpected empty draft")
            }
        }
    }
}

private const val SNAPSHOT = "recovery_review_inputs"

// A review warning refers to a whole original file, including good siblings. It can be
// resolved, but the bytes must still match. Never reapply the preferences to live reviews.
private fun SupportSQLiteDatabase.verifyReviewInputs(copies: RecoveryCopies) {
    var remaining = MAX_REVIEW_INPUT_BYTES
    for (name in listOf("set_reviews", "run_reviews", "bench_rollout")) {
        val reason = query(
            "SELECT reason FROM legacy_unreadable WHERE source=? AND original_key=? AND part=0",
            arrayOf(SNAPSHOT, name),
        ).use { row ->
            check(row.moveToFirst())
            checkNotNull(row.getString(0))
        }
        val data = checkNotNull(recoveryBytes(SNAPSHOT, name, remaining))
        remaining -= data.size
        val bytes = data.asRecoveryPayload("android-preferences-xml-v1")
        copies.match(SNAPSHOT, name, bytes, reason)
        verifyReviewSnapshot(name, data, reason)
        if (reason == "unreadable" || reason == "unmatched") {
            copies.match("prefs_$name", name, bytes, reason)
        }
        val interrupted = "$name.interrupted"
        recoveryBytes(SNAPSHOT, interrupted, remaining)?.let { main ->
            check(reason in setOf("backup", "unmatched", "unreadable"))
            remaining -= main.size
            copies.match(SNAPSHOT, interrupted, main.asRecoveryPayload(), "interrupted")
        }
    }
}

/** Each expected (source, key) is visited exactly once. Require complete, ordered
 * parts with the expected links, and count all parts to catch unexpected extras. */
private class RecoveryCopies(private val db: SupportSQLiteDatabase) {
    private var verified = 0L

    fun match(
        source: String, key: String, bytes: RecoveryPayload, reason: String,
        workout: String? = null, cardio: String? = null,
    ) {
        db.query(
            """SELECT part, payload, resolved_at FROM legacy_unreadable
               WHERE source=? AND original_key=? AND part_count=? AND byte_count=? AND encoding=? AND reason=?
                 AND workout_id IS ? AND cardio_id IS ? AND deleted_at IS NULL
                 AND typeof(part)='integer' AND typeof(payload)='blob' AND length(payload)<=?
                 AND typeof(resolved_at) IN ('null','integer') ORDER BY part""",
            arrayOf<Any?>(source, key, bytes.count, bytes.size, bytes.encoding, reason, workout, cardio, CHUNK_BYTES),
        ).use { rows ->
            var resolution: Long? = null
            for (part in 0 until bytes.count) {
                check(rows.moveToNext() && rows.getLong(0) == part.toLong())
                check(rows.getBlob(1).contentEquals(bytes.part(part)))
                val resolved = if (rows.isNull(2)) null else rows.getLong(2)
                if (part == 0 && (source.startsWith("prefs_") || source == "workout_draft" && workout != null)) {
                    resolution = resolved
                }
                check(resolution == resolved)
                verified++
            }
            check(!rows.moveToNext())
        }
    }

    fun checkComplete() {
        check(verified == db.countRows("legacy_unreadable"))
    }
}
