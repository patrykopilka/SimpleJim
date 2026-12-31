package com.simplejim.tracker.data

import androidx.sqlite.db.SupportSQLiteDatabase

/** History counts exclude soft-deleted entries. The archive itself includes them. */
data class BackupSummary(
    val createdAt: Long,
    val workouts: Long,
    val cardio: Long,
    val hasDraft: Boolean,
    val recoveryParts: Long,
)

private fun SupportSQLiteDatabase.none(sql: String) {
    query(sql).use { check(!it.moveToFirst()) { "Invalid backup data" } }
}

internal fun SupportSQLiteDatabase.requireBackupReady() {
    check(inTransaction())
    requireRecoveryComplete()
    none("SELECT 1 FROM legacy_unreadable WHERE source='recovery_review_inputs' LIMIT 1")
}

internal fun SupportSQLiteDatabase.backupSummary(): BackupSummary {
    requireBackupReady()
    fun count(from: String) = compileStatement("SELECT count(*) FROM $from").use { it.simpleQueryForLong() }
    return BackupSummary(
        System.currentTimeMillis(),
        count("workout WHERE status='done' AND deleted_at IS NULL"),
        count("cardio_entry WHERE deleted_at IS NULL"),
        currentSlot().state != "empty",
        count("legacy_unreadable"), // Include dismissed warnings and resolved drafts.
    )
}

internal fun SupportSQLiteDatabase.validatePortableRows() {
    none("PRAGMA foreign_key_check")
    // Leave room for the next save, including the immediate Undo of an edit.
    none("SELECT 1 FROM cardio_entry WHERE revision NOT BETWEEN 0 AND 9223372036854775805 LIMIT 1")
    none("SELECT 1 WHERE (SELECT count(*) FROM app_settings) != 1 OR " +
        "NOT EXISTS(SELECT 1 FROM app_settings WHERE id='settings' AND deleted_at IS NULL)")
    none(
        """SELECT 1 FROM workout WHERE status NOT IN ('draft','done','retired_draft') OR revision<0
           OR revision>=9223372036854775806 OR session_key=9223372036854775807
           OR (status='draft' AND (draft_slot IS NOT 1 OR session_key IS NOT NULL))
           OR (status!='draft' AND (draft_slot IS NOT NULL OR draft_state IS NOT NULL))
           OR (status='done' AND (session_key IS NULL OR saved_at IS NULL OR performed_at IS NULL
               OR local_date IS NULL OR zone IS NULL)) LIMIT 1""",
    )
    none(
        """SELECT 1 FROM workout_exercise e JOIN workout w ON w.id=e.workout_id
           WHERE e.position<0 OR w.status='retired_draft'
           OR (w.status='draft' AND (w.draft_state!='editing' OR e.draft_exercise_key IS NULL
               OR e.draft_exercise_key<=0 OR e.draft_exercise_key=9223372036854775807 OR e.deleted_at IS NOT NULL))
           OR (w.status='done' AND e.exercise_id IS NULL) LIMIT 1""",
    )
    none(
        """SELECT 1 FROM set_entry s JOIN workout_exercise e ON e.id=s.workout_exercise_id
           JOIN workout w ON w.id=e.workout_id WHERE s.position<0 OR
           (w.status='done' AND (s.done!=1 OR s.load_unit IS NOT 'lb' OR s.reps IS NULL
              OR s.reps NOT BETWEEN 1 AND 2147483647 OR (s.load_thousandths IS NULL)=(s.load_exact_text IS NULL)))
           OR (w.status='draft' AND (s.done!=0 OR s.deleted_at IS NOT NULL
              OR s.draft_set_key IS NULL OR s.draft_set_key='')) LIMIT 1""",
    )
    none(
        """SELECT 1 FROM legacy_unreadable WHERE source='recovery_review_inputs'
           OR part<0 OR part>=part_count OR byte_count NOT BETWEEN 0 AND $MAX_CONTENT_BYTES
           OR part_count!=max(1,(byte_count+$CHUNK_BYTES-1)/$CHUNK_BYTES)
           OR length(payload)!=min($CHUNK_BYTES,byte_count-part*$CHUNK_BYTES) LIMIT 1""",
    )
    // (source, original_key, part) is unique. Every part of one original must
    // agree on size, encoding, links and resolution, including dismissed warnings.
    none(
        """SELECT 1 FROM legacy_unreadable GROUP BY source,original_key,part_count,byte_count,
           encoding,reason,workout_id,cardio_id,resolved_at,deleted_at HAVING count(*)!=part_count LIMIT 1""",
    )
    none(
        """SELECT 1 FROM change_log l WHERE l.entity NOT IN ('workout','cardio')
           OR (l.entity='workout' AND NOT EXISTS(SELECT 1 FROM workout w WHERE w.id=l.entity_id AND w.status='done'))
           OR (l.entity='cardio' AND NOT EXISTS(SELECT 1 FROM cardio_entry c WHERE c.id=l.entity_id)) LIMIT 1""",
    )
    // Exercise the normal strict readers before accepting new state. In particular
    // never retry a blocked draft or resolve any retained bytes during preview.
    readSlot(retryBlocked = false)
    completedSessions()
    savedCardio()
}
