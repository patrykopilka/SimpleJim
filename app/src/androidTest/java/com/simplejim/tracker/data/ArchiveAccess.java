package com.simplejim.tracker.data;

import androidx.sqlite.db.SupportSQLiteDatabase;

import java.io.File;

// Test APK only. Keep unchecked import internal to :data in every app build.
final class ArchiveAccess {
    static BackupSummary write(SupportSQLiteDatabase db, File file, boolean protectedFile) {
        return BackupArchiveKt.writeArchive(db, file, "test", protectedFile);
    }

    static BackupSummary replace(SupportSQLiteDatabase db, File file, boolean protectedFile) {
        return BackupArchiveKt.replaceArchive(db, file, protectedFile);
    }
}
