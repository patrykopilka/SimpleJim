package com.simplejim.tracker.data

import androidx.sqlite.db.SupportSQLiteDatabase

// Part of the user's write transaction. An interrupted or failed copy never needs a second Save.
internal fun SupportSQLiteDatabase.markBackupPending() {
    compileStatement(
        "UPDATE backup_state SET generation=generation+1, updated_at=? " +
            "WHERE id='local' AND generation<9223372036854775807",
    ).use {
        it.bindLong(1, System.currentTimeMillis())
        check(it.executeUpdateDelete() == 1)
    }
}

internal data class BackupRevision(val generation: Long, val draft: DraftToken)

internal fun SupportSQLiteDatabase.backupRevision(): BackupRevision {
    requireRecoveryComplete()
    return BackupRevision(
        compileStatement("SELECT generation FROM backup_state WHERE id='local'").use { it.simpleQueryForLong() },
        currentSlot(),
    )
}

internal fun SupportSQLiteDatabase.acknowledgeBackup(generation: Long) {
    compileStatement(
        "UPDATE backup_state SET completed=?, updated_at=? WHERE id='local' AND generation>=? AND completed<=?",
    ).use {
        it.bindLong(1, generation)
        it.bindLong(2, System.currentTimeMillis())
        it.bindLong(3, generation)
        it.bindLong(4, generation)
        check(it.executeUpdateDelete() == 1)
    }
}
