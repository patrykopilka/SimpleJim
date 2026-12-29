package com.simplejim.tracker.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID

/** A private copy of the v3 database plus only fabricated preference inputs. */
internal class ReviewFixture : AutoCloseable {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "reviews-${UUID.randomUUID()}"
    private val directory = File(target.cacheDir, name)
    val prefs = File(directory, "shared_prefs").apply { check(mkdirs()) }
    private val source = object : ContextWrapper(target) {
        override fun getDataDir() = directory
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            error("Do not open or mutate real preferences in the migration")
    }
    private var database: WorkoutDatabase? = null

    init {
        val path = target.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL(
                "CREATE TABLE workout_sessions (id INTEGER NOT NULL PRIMARY KEY, performed_at INTEGER NOT NULL, " +
                    "notes TEXT NOT NULL, exercises_json TEXT NOT NULL)",
            )
            db.execSQL("CREATE TABLE workout_draft (id INTEGER NOT NULL PRIMARY KEY, revision INTEGER NOT NULL, payload_json TEXT)")
            db.execSQL(
                "CREATE TABLE cardio_entries (id TEXT NOT NULL PRIMARY KEY, recorded_at INTEGER NOT NULL, " +
                    "kind TEXT NOT NULL, duration_seconds INTEGER NOT NULL, distance_thousandths INTEGER, " +
                    "distance_unit TEXT, incline_thousandths INTEGER, floor_thousandths INTEGER, level_thousandths INTEGER)",
            )
            db.version = 3
        }
    }

    fun sql(statement: String, vararg values: Any) {
        target.openOrCreateDatabase(name, 0, null).use { db -> db.execSQL(statement, values) }
    }

    fun session(id: Long, exercises: String, at: Long = 1700000000000L) =
        sql("INSERT INTO workout_sessions VALUES(?, ?, '', ?)", id, at, exercises)

    fun run(id: String) = sql(
        "INSERT INTO cardio_entries VALUES(?, 1700000000000, 'OUTDOOR_RUN', 1500, 5000, 'KILOMETER', NULL, NULL, NULL)", id,
    )

    /** Use Android's own serializer, on a disposable filename, without touching the app's stores. */
    fun preference(file: String, edit: SharedPreferences.Editor.() -> Unit) {
        val temporary = "$name-$file"
        try {
            val editor = target.getSharedPreferences(temporary, 0).edit()
            edit(editor)
            check(editor.commit())
            File(target.dataDir, "shared_prefs/$temporary.xml").copyTo(File(prefs, "$file.xml"))
        } finally {
            target.deleteSharedPreferences(temporary)
        }
    }

    fun open(): WorkoutDatabase {
        database?.close()
        return Room.databaseBuilder(target, WorkoutDatabase::class.java, name)
            .addMigrations(WorkoutDatabase.MIGRATION_3_4(source))
            .addCallback(WorkoutDatabase.INITIALIZE)
            .build().also { database = it }
    }

    override fun close() {
        database?.close()
        target.deleteDatabase(name)
        directory.deleteRecursively()
    }
}
