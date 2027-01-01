package com.simplejim.tracker.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.DataInputStream
import java.nio.file.Files

internal const val MAX_SETTING_BYTES = 4096

@Entity(tableName = "app_settings")
internal data class SettingsRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "group_key") val group: String?,
    val sex: String?,
    val age: String?,
    val bodyweight: String?,
    @ColumnInfo(name = "weight_unit") val weightUnit: String?,
    @ColumnInfo(name = "vo2_source") val vo2Source: String?,
    @ColumnInfo(name = "vo2_value") val vo2Value: String?,
    @ColumnInfo(name = "vo2_day") val vo2Day: String?,
    val design: String?,
    val theme: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

/** Local progress only. Never import a different installation's backup progress. */
@Entity(tableName = "backup_state")
internal class BackupStateRow(
    @PrimaryKey val id: String,
    @ColumnInfo(defaultValue = "0") val generation: Long,
    @ColumnInfo(defaultValue = "0") val completed: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Dao
internal interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id='settings' AND deleted_at IS NULL")
    fun read(): SettingsRow

    @Update fun update(row: SettingsRow): Int

    @Query("""UPDATE backup_state SET generation=generation+1, updated_at=:now
              WHERE id='local' AND deleted_at IS NULL AND generation < 9223372036854775807""")
    fun markPending(now: Long): Int
}

internal class UpgradeToEight(private val context: Context) : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE app_settings (
               id TEXT NOT NULL, group_key TEXT, sex TEXT, age TEXT, bodyweight TEXT, weight_unit TEXT,
               vo2_source TEXT, vo2_value TEXT, vo2_day TEXT, design TEXT, theme TEXT,
               created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, PRIMARY KEY(id))""",
        )
        db.execSQL(
            """CREATE TABLE backup_state (
               id TEXT NOT NULL, generation INTEGER NOT NULL DEFAULT 0, completed INTEGER NOT NULL DEFAULT 0,
               created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, PRIMARY KEY(id))""",
        )
        db.initializeSettings(readSettings("comparison"), readSettings("appearance"))
    }

    // Reading through SharedPreferences can silently reset bad XML or rename a .bak.
    // Preserve the files even on success. Only 7 → 8 ever consults these old keys.
    private fun readSettings(name: String): Map<String, Any> {
        val directory = context.dataDir.toPath().resolve("shared_prefs")
        val backup = directory.resolve("$name.xml.bak")
        val source = if (Files.notExists(backup)) directory.resolve("$name.xml") else backup
        if (Files.notExists(source)) return emptyMap()
        check(Files.isRegularFile(source))
        val size = Files.size(source)
        // Ten short strings. Reject oversized or changing inputs before committing the upgrade.
        check(size in 1..128 * 1024L)
        val bytes = ByteArray(size.toInt())
        DataInputStream(Files.newInputStream(source)).use { input ->
            input.readFully(bytes)
            check(input.read() == -1)
        }
        return checkNotNull(readTypedMap(bytes)) { "Cannot read saved settings" }
    }
}

internal fun SupportSQLiteDatabase.initializeSettings(
    comparison: Map<String, Any> = emptyMap(),
    appearance: Map<String, Any> = emptyMap(),
) {
    fun Map<String, Any>.string(key: String): String? = (this[key] as? String)?.also {
        check(it.toByteArray().size <= MAX_SETTING_BYTES)
    }
    val now = System.currentTimeMillis()
    // Keep each string independently, including incomplete profiles. Apply defaults only when reading.
    execSQL(
        """INSERT INTO app_settings (id, group_key, sex, age, bodyweight, weight_unit,
           vo2_source, vo2_value, vo2_day, design, theme, created_at, updated_at)
           VALUES ('settings', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        arrayOf<Any?>(
            comparison.string("group"), comparison.string("sex"), comparison.string("age"),
            comparison.string("bodyweight"), comparison.string("weightUnit"),
            comparison.string("vo2Source"), comparison.string("vo2Value"), comparison.string("vo2Day"),
            appearance.string("design"), appearance.string("theme"), now, now,
        ),
    )
    execSQL("INSERT INTO backup_state (id, created_at, updated_at) VALUES ('local', ?, ?)", arrayOf(now, now))
}
