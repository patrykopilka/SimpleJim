package com.simplejim.tracker.data

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A corrupt file is evidence. AndroidX's default error handler deletes it, separately
 * from Room's destructive migration option. Both the framework and helper may retry. */
class PreservingOpenHelper(
    private val upgradePreferences: ((Context) -> File)? = null,
) : SupportSQLiteOpenHelper.Factory {
    private val blocked = MutableStateFlow(false)
    val unavailable = blocked.asStateFlow()

    private fun stop(): Nothing {
        blocked.value = true
        throw SQLiteDatabaseCorruptException("Workout database unavailable")
    }

    private fun checkAvailable() {
        if (blocked.value) stop()
    }

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val delegate = configuration.callback
        val context = configuration.context
        val name = requireNotNull(configuration.name)
        val file = context.getDatabasePath(name)
        val marker = File(context.noBackupFilesDir, "$name.opened")
        var copiedVersion: Int? = null
        val guarded = object : SupportSQLiteOpenHelper.Callback(delegate.version) {
            override fun onCorruption(db: SupportSQLiteDatabase) = stop()
            override fun onConfigure(db: SupportSQLiteDatabase) {
                checkAvailable()
                delegate.onConfigure(db)
                // Room's onOpen PRAGMA applies to one connection. Configure the
                // framework pool before migration so new WAL readers inherit it too.
                db.setForeignKeyConstraintsEnabled(true)
            }
            override fun onCreate(db: SupportSQLiteDatabase) {
                checkAvailable()
                // A truncated version field can make a populated database look brand new.
                if (marker.exists() || db.query(
                        "SELECT 1 FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' " +
                            "AND name!='android_metadata' LIMIT 1",
                    ).use { it.moveToFirst() }
                ) stop()
                delegate.onCreate(db)
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                checkAvailable()
                if (upgradePreferences != null) check(copiedVersion == oldVersion)
                delegate.onUpgrade(db, oldVersion, newVersion)
            }
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                checkAvailable()
                delegate.onDowngrade(db, oldVersion, newVersion)
            }
            override fun onOpen(db: SupportSQLiteDatabase) {
                checkAvailable()
                delegate.onOpen(db)
            }
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name).callback(guarded).allowDataLossOnRecovery(false).build(),
        )
        return object : SupportSQLiteOpenHelper by helper {
            private var checked = false

            @Synchronized
            private fun open(writable: Boolean): SupportSQLiteDatabase {
                checkAvailable()
                // Missing markers are possible on upgrades or restores. Even on the
                // first open, preserve a journal beside an empty file before SQLite
                // gets a chance to discard it. See docs/architecture-and-data.md.
                if (!checked && file.length() == 0L && (
                    marker.exists() || listOf("-wal", "-shm", "-journal").any { File(file.path + it).length() > 0 }
                )) stop()
                if (!checked && upgradePreferences != null && copiedVersion == null) {
                    copiedVersion = saveBeforeEight(file, upgradePreferences(context), context.noBackupFilesDir)
                }
                val result = if (writable) helper.writableDatabase else helper.readableDatabase
                checkAvailable()
                if (!checked) {
                    marker.createNewFile()
                    checked = true
                }
                return result
            }

            override val writableDatabase get() = open(true)
            override val readableDatabase get() = open(false)
        }
    }
}
