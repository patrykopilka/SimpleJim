package com.simplejim.tracker.data

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class RecoveryStatus { Ready, Reopen, Retry }

private data class Checkpoint(val phase: String, val files: String?)

private fun SupportSQLiteDatabase.checkpoint(): Checkpoint? =
    query("SELECT phase,pending_files FROM recovery_state WHERE deleted_at IS NULL").use {
        if (it.count != 1 || !it.moveToFirst()) null else Checkpoint(it.getString(0), it.getString(1))
    }

internal fun SupportSQLiteDatabase.recoveryComplete(): Boolean =
    checkpoint() == Checkpoint("ready", null)

internal fun SupportSQLiteDatabase.verifyingOriginals(): Boolean = checkpoint()?.phase == "verify"

/** Check inside the same transaction as each mutation, even if an outdated screen allowed it. */
internal fun SupportSQLiteDatabase.requireRecoveryComplete() {
    check(recoveryComplete()) { "Recovery cleanup is not complete" }
}

private fun SupportSQLiteDatabase.advance(from: String, to: String, files: String? = null) {
    compileStatement("UPDATE recovery_state SET phase=?, pending_files=?, updated_at=? WHERE phase=?").use {
        it.bindString(1, to)
        if (files == null) it.bindNull(2) else it.bindString(2, files)
        it.bindLong(3, System.currentTimeMillis())
        it.bindString(4, from)
        check(it.executeUpdateDelete() == 1)
    }
}

private fun fingerprint(bytes: ByteArray): String =
    Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))

// A restored or replaced preferences file might contain different choices. Only schedule
// files we can match to a frozen source. Never open SharedPreferences (it can rename .bak).
private fun SupportSQLiteDatabase.obsoleteFiles(context: Context): String {
    val pending = JSONObject()
    for ((name, bytes) in readReviewFiles(context)) {
        val key = name.substringBefore(".xml")
        val interrupted = recoveryBytes("recovery_review_inputs", "$key.interrupted", MAX_REVIEW_INPUT_BYTES)
        val frozen = if (name.endsWith(".xml") && interrupted != null) interrupted else {
            recoveryBytes("recovery_review_inputs", key, MAX_REVIEW_INPUT_BYTES)
        }
        check(frozen != null && frozen.contentEquals(bytes))
        pending.put(name, fingerprint(bytes))
    }
    return pending.toString()
}

private fun removeObsoleteFiles(context: Context, files: String) {
    val expected = JSONObject(files)
    val directory = context.dataDir.toPath().resolve("shared_prefs")
    // Iterate only the six allowlisted paths supplied by the reader, never paths from the DB.
    val current = readReviewFiles(context)
    for ((name, bytes) in current) check(expected.optString(name) == fingerprint(bytes))
    for (name in current.keys) Files.deleteIfExists(directory.resolve(name))
}

private fun SupportSQLiteDatabase.checkLinks() {
    query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) }
}

private fun SupportSQLiteDatabase.retireOriginals(context: Context): String {
    checkLinks()
    verifyRetainedSources()
    val files = obsoleteFiles(context)
    execSQL("DROP TABLE workout_sessions")
    execSQL("DROP TABLE workout_draft")
    execSQL("DROP TABLE cardio_entries")
    execSQL("DELETE FROM legacy_unreadable WHERE source='recovery_review_inputs'")
    execSQL(
        """DELETE FROM legacy_unreadable WHERE source='workout_draft' AND resolved_at IS NOT NULL
           AND workout_id IN (SELECT id FROM workout WHERE status='retired_draft')""",
    )
    execSQL(
        """DELETE FROM workout WHERE status='retired_draft' AND draft_slot IS NULL AND NOT EXISTS
           (SELECT 1 FROM legacy_unreadable WHERE workout_id=workout.id)""",
    )
    checkLinks()
    advance("verify", "files", files)
    return files
}

/**
 * Run after Room opens, independently of the schema upgrade. A logical mismatch rolls back
 * this attempt and leaves the checkpoint for a later repair. Cancellation after the first
 * commit can only repeat the file step. Corruption remains a blocking storage failure.
 */
suspend fun WorkoutDatabase.cleanupRecovery(context: Context): Boolean = withContext(Dispatchers.IO) {
    try {
        val files = withTransaction {
            val db = openHelper.writableDatabase
            val state = checkNotNull(db.checkpoint())
            when (state.phase) {
                "ready" -> { db.requireRecoveryComplete(); null }
                "verify" -> {
                    check(!needsReopen)
                    db.retireOriginals(context)
                }
                "files" -> checkNotNull(state.files)
                else -> error("Unexpected recovery checkpoint")
            }
        }
        if (files != null) {
            removeObsoleteFiles(context, files)
            withTransaction {
                val db = openHelper.writableDatabase
                if (!db.recoveryComplete()) {
                    check(db.checkpoint() == Checkpoint("files", files))
                    db.advance("files", "ready")
                }
            }
        }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (corrupt: SQLiteDatabaseCorruptException) {
        throw corrupt
    } catch (_: Exception) {
        false
    }
}
