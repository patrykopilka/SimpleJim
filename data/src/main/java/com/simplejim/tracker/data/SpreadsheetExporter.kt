package com.simplejim.tracker.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SpreadsheetResult(
    val folder: String,
    val sets: Int,
    val cardio: Int,
    val bodyweight: Int,
    val incompleteWorkouts: Int,
    val incompleteCardio: Int,
    val invalidWeight: Boolean,
)

class SpreadsheetExporter(
    context: Context,
    private val database: WorkoutDatabase = WorkoutDatabase.getInstance(context),
    private val documents: SpreadsheetDocuments = SpreadsheetDocuments(context),
) {
    private val staging = File(context.cacheDir, "spreadsheet-export")

    suspend fun export(tree: Uri): SpreadsheetResult = withContext(Dispatchers.IO) {
        // Only one writer owns this private cache. Remove leftovers from interrupted exports.
        lock.withLock {
            check(staging.deleteRecursively() && staging.mkdirs())
            try {
                database.settings.flush()
                val rows = database.withTransaction {
                    val db = database.openHelper.writableDatabase
                    db.requireBackupReady()
                    val settings = database.settingsDao().read()
                    // Read saved history, never scores, edit buffers, recovery payloads or undo logs.
                    SpreadsheetRows(
                        db.completedSessions(includeNotes = false), db.savedCardio(),
                        settings.bodyweight, settings.weightUnit,
                    )
                }
                // Release the database before formatting or calling a potentially slow provider.
                val files = rows.write(staging)
                rows.result(documents.publish(tree, files))
            } finally {
                staging.deleteRecursively()
            }
        }
    }

    private companion object {
        val lock = Mutex()
    }
}
