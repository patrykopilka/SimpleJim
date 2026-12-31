package com.simplejim.tracker.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

@Database(
    entities = [
        ChangeRow::class, RecoveryRow::class,
        SettingsRow::class, BackupStateRow::class,
        ExerciseRow::class, ExerciseAliasRow::class, WorkoutRow::class,
        WorkoutExerciseRow::class, SetEntryRow::class, CardioEntryRow::class, LegacyUnreadableRow::class,
    ],
    version = 8,
    exportSchema = true,
)
abstract class WorkoutDatabase : RoomDatabase() {
    private var conversion: UpgradeToFour? = null
    internal val needsReopen: Boolean get() = conversion?.converted == true

    internal abstract fun cardioRows(): CardioRowDao
    internal abstract fun settingsDao(): SettingsDao
    val settings by lazy { AppSettingsStore(this) }

    fun cardioDao(): CardioDao = RoomCardioStore(this)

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
                db.initializeRecovery("ready")
                db.initializeSettings()
            }
        }

        fun MIGRATION_3_4(context: Context): Migration = UpgradeToFour(context)

        val MIGRATION_4_5: Migration = UpgradeToFive

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cardio_entry ADD COLUMN revision INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7: Migration = UpgradeToSeven

        fun MIGRATION_7_8(context: Context): Migration = UpgradeToEight(context)

        /** The framework may reopen SQLite during migration. Require a new Room instance after import. */
        fun buildStorage(builder: Builder<WorkoutDatabase>, context: Context): WorkoutDatabase {
            val upgrade = UpgradeToFour(context)
            return builder.addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, upgrade, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                MIGRATION_7_8(context),
            )
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) = upgrade.opened()
                })
                .addCallback(INITIALIZE)
                .build().also { it.conversion = upgrade }
        }

        @Volatile
        private var instance: WorkoutDatabase? = null
        private val safeOpen = PreservingOpenHelper { File(it.dataDir, "shared_prefs") }
        val unavailable = safeOpen.unavailable

        fun getInstance(context: Context): WorkoutDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildStorage(
                    Room.databaseBuilder(context.applicationContext, WorkoutDatabase::class.java, "simple_jim.db")
                        .openHelperFactory(safeOpen),
                    context.applicationContext,
                ).also { instance = it }
            }
        }
    }
}

/** Complete the open, including any upgrade, before constructing a screen that can save. */
object WorkoutStorage {
    val unavailable = WorkoutDatabase.unavailable

    fun settings(context: Context): AppSettingsStore = WorkoutDatabase.getInstance(context).settings

    fun prepare(context: Context) {
        val database = WorkoutDatabase.getInstance(context)
        database.openHelper.writableDatabase
        database.settings.load()
    }

    fun close(context: Context) {
        WorkoutDatabase.getInstance(context).close()
    }
}
