package com.simplejim.tracker.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ExerciseRow::class, ExerciseAliasRow::class, WorkoutRow::class,
        WorkoutExerciseRow::class, SetEntryRow::class, CardioEntryRow::class, LegacyUnreadableRow::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class WorkoutDatabase : RoomDatabase() {
    internal abstract fun cardioRows(): CardioRowDao

    fun cardioDao(): CardioDao = RoomCardioStore(cardioRows())

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS workout_draft (" +
                        "id INTEGER NOT NULL PRIMARY KEY, revision INTEGER NOT NULL, payload_json TEXT)",
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS cardio_entries (" +
                        "id TEXT NOT NULL PRIMARY KEY, recorded_at INTEGER NOT NULL, kind TEXT NOT NULL, " +
                        "duration_seconds INTEGER NOT NULL, distance_thousandths INTEGER, distance_unit TEXT, " +
                        "incline_thousandths INTEGER, floor_thousandths INTEGER, level_thousandths INTEGER)",
                )
            }
        }

        val INITIALIZE = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.initializeDraft()
            }
        }

        fun MIGRATION_3_4(context: Context): Migration = UpgradeToFour(context)

        @Volatile
        private var instance: WorkoutDatabase? = null
        private val safeOpen = PreservingOpenHelper()
        val unavailable = safeOpen.unavailable

        fun getInstance(context: Context): WorkoutDatabase {
            return instance ?: synchronized(this) {
                val upgrade = UpgradeToFour(context.applicationContext)
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WorkoutDatabase::class.java,
                    "simple_jim.db",
                ).openHelperFactory(safeOpen)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, upgrade)
                    .addCallback(object : Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) = upgrade.opened()
                    })
                    .addCallback(INITIALIZE)
                    .build().also { instance = it }
            }
        }
    }
}

/** Complete the open, including any upgrade, before constructing a screen that can save. */
object WorkoutStorage {
    val unavailable = WorkoutDatabase.unavailable

    fun prepare(context: Context) {
        WorkoutDatabase.getInstance(context).openHelper.writableDatabase
    }

    fun close(context: Context) {
        WorkoutDatabase.getInstance(context).close()
    }
}
