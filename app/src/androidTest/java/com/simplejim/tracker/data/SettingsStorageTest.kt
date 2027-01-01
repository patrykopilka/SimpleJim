package com.simplejim.tracker.data

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.Vo2Reading
import com.simplejim.tracker.Vo2Source
import com.simplejim.tracker.standards.LifterProfile
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsStorageTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    @get:Rule val helper = MigrationTestHelper(instrumentation, WorkoutDatabase::class.java)

    private fun fixture(block: suspend (String, File) -> Unit) = runBlocking<Unit> {
        val name = "settings-test-${UUID.randomUUID()}"
        val directory = File(context.cacheDir, name)
        val prefs = File(directory, "shared_prefs")
        check(prefs.mkdirs())
        try {
            block(name, prefs)
        } finally {
            context.deleteDatabase(name)
            directory.deleteRecursively()
            File(context.noBackupFilesDir, "$name.opened").delete()
            File(context.noBackupFilesDir, "$name.before8").deleteRecursively()
            File(context.noBackupFilesDir, "$name.before8.partial").deleteRecursively()
        }
    }

    private suspend fun withDatabase(name: String, block: suspend (WorkoutDatabase) -> Unit) {
        val db = isolatedStorage(context, name)
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private fun WorkoutDatabase.scalar(sql: String) =
        openHelper.readableDatabase.compileStatement(sql).use { it.simpleQueryForString() }

    @Test fun failedPreUpgradeCopyNeverOpensTheSourceAndRetryPublishesVerifiedSeven() = fixture { name, prefs ->
        helper.createDatabase(name, 7).use { db ->
            db.execSQL("INSERT INTO recovery_state VALUES('checkpoint','ready',NULL,10,11,NULL)")
            db.execSQL("INSERT INTO change_log VALUES('original','workout','w','{}',12,12,12,NULL)")
        }
        val before = context.getDatabasePath(name).readBytes()
        val copy = File(context.noBackupFilesDir, "$name.before8")
        val pending = File(context.noBackupFilesDir, "$name.before8.partial")
        val input = File(prefs, "comparison.xml")
        check(input.mkdir()) // A present but unreadable preference file must block the snapshot.
        fun open() = isolatedStorage(
            context, name, Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
                .openHelperFactory(PreservingOpenHelper { prefs }),
        )
        val first = open()
        try {
            assertTrue(runCatching { first.openHelper.writableDatabase }.isFailure)
        } finally {
            first.close()
        }
        assertArrayEquals(before, context.getDatabasePath(name).readBytes())
        assertFalse(copy.exists())
        assertFalse(pending.exists())
        check(input.delete())
        input.writeText("""<map><string name="group">F</string></map>""")
        val backup = File(prefs, "appearance.xml.bak").apply {
            writeText("""<map><string name="theme">dark</string></map>""")
        }
        check(pending.mkdir())
        File(pending, name).writeBytes(before.copyOf(100)) // Interrupted scratch file.
        val retry = open()
        try {
            retry.settings.reload()
            assertEquals("dark", retry.settings.values.value.themeKey)
            assertEquals("F", retry.settings.values.value.group)
            assertEquals(8, retry.openHelper.readableDatabase.version)
        } finally {
            retry.close()
        }
        assertFalse(pending.exists())
        assertArrayEquals(input.readBytes(), File(copy, "shared_prefs/comparison.xml").readBytes())
        assertArrayEquals(backup.readBytes(), File(copy, "shared_prefs/appearance.xml.bak").readBytes())
        SQLiteDatabase.openDatabase(File(copy, name).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals(7, db.version)
            assertEquals("original", db.compileStatement("SELECT id FROM change_log").use { it.simpleQueryForString() })
            assertEquals("ok", db.compileStatement("PRAGMA quick_check").use { it.simpleQueryForString() })
        }
    }

    @Test fun interruptedUpgradeLeavesSevenAndPreferencesUntouchedUntilSuccessfulRetry() = fixture { name, prefs ->
        helper.createDatabase(name, 7).use { db ->
            db.execSQL("INSERT INTO recovery_state VALUES('checkpoint','ready',NULL,10,11,NULL)")
            db.execSQL("INSERT INTO change_log VALUES('original','workout','w','{}',12,12,12,NULL)")
        }
        val isolated = object : ContextWrapper(context) {
            override fun getDataDir() = prefs.parentFile!!
        }
        val xml = """<map><string name="theme">dark</string></map>"""
        val file = File(prefs, "appearance.xml").apply { writeText(xml) }
        var interrupted = false
        val interrupt = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                WorkoutDatabase.MIGRATION_7_8(isolated).migrate(db)
                interrupted = true
                error("simulated interruption")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(name, 8, true, interrupt).close() }.isFailure)
        assertTrue(interrupted)
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals(7, db.version)
            assertEquals("original", db.compileStatement("SELECT id FROM change_log").use { it.simpleQueryForString() })
            db.rawQuery("SELECT name FROM sqlite_master WHERE name IN ('app_settings','backup_state')", null).use {
                assertEquals(0, it.count)
            }
        }
        assertEquals(xml, file.readText())
        withDatabase(name) { db ->
            db.settings.reload()
            assertEquals("dark", db.settings.values.value.themeKey)
            assertEquals("original", db.scalar("SELECT id FROM change_log"))
        }
        assertEquals(xml, file.readText())
    }

    @Test fun partialSettingsSurviveSkippedVersionsAndStaleFilesNeverOverrideLaterEdits() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            fixture.preference("comparison") {
                putString("group", "F")
                putString("sex", "M")
                putString("bodyweight", "60.500")
                putInt("age", 37)
            }
            fixture.preference("appearance") { putString("theme", "light") }
            val current = File(fixture.prefs, "appearance.xml")
            val backup = current.copyTo(File(fixture.prefs, "appearance.xml.bak"))
            val committed = backup.readBytes()
            current.writeText("<map>")
            val db = fixture.open()
            db.settings.reload()
            val partial = db.settings.values.value
            assertEquals("light", partial.themeKey)
            assertNull(partial.designKey)
            assertEquals("F", partial.group)
            assertNull(partial.profile)
            db.settings.saveDesign("classic")
            db.settings.saveTheme("dark")
            db.settings.flush()
            assertEquals("<map>", current.readText())
            assertArrayEquals(committed, backup.readBytes())
            val reopened = fixture.open()
            reopened.settings.reload()
            assertEquals("dark", reopened.settings.values.value.themeKey)
            assertEquals("classic", reopened.settings.values.value.designKey)
            assertEquals("F:M:60.500", reopened.scalar(
                "SELECT group_key||':'||sex||':'||bodyweight FROM app_settings WHERE age IS NULL AND weight_unit IS NULL",
            ))
        }
    }

    @Test fun unreadableCommittedSettingsStopUpgradeInsteadOfSilentlyLosingValues() = fixture { name, prefs ->
        helper.createDatabase(name, 7).close()
        val malformed = File(prefs, "comparison.xml").apply { writeText("<map>") }
        withDatabase(name) { db ->
            assertTrue(runCatching { db.openHelper.writableDatabase }.isFailure)
        }
        assertEquals("<map>", malformed.readText())
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use {
            assertEquals(7, it.version)
        }
        malformed.writeText("""<map><string name="group">F</string></map>""")
        withDatabase(name) { db ->
            db.settings.reload()
            assertEquals("F", db.settings.values.value.group)
        }
    }

    @Test fun rapidChangesDrainInOrderAndRestoreReloadsTheCommittedSettings() = fixture { name, _ ->
        val profile = LifterProfile("F", 40, "73.500".toBigDecimal(), "kg")
        val reading = Vo2Reading(Vo2Source.LAB, 44.625, LocalDate.of(2020, 3, 14))
        withDatabase(name) { db ->
            val settings = db.settings
            settings.reload()
            settings.saveGroup("F")
            settings.saveProfile(profile)
            settings.saveVo2(reading)
            settings.saveTheme("dark")
            settings.saveTheme("light")
            settings.saveTheme("light")
            settings.saveDesign("classic")
            settings.flush()
            assertEquals("6:0", db.scalar("SELECT generation||':'||completed FROM backup_state"))
        }
        withDatabase(name) { db ->
            db.settings.reload()
            val saved = db.settings.values.value
            assertEquals(profile, saved.profile)
            assertEquals(reading, saved.vo2)
            assertEquals("light", saved.themeKey)
            assertEquals("classic", saved.designKey)
            db.openHelper.writableDatabase.execSQL("UPDATE app_settings SET group_key='M', theme='dark', age=NULL")
            db.settings.reload()
            assertNull(db.settings.values.value.profile)
            assertEquals("dark", db.settings.values.value.themeKey)
            assertEquals("M", db.settings.values.value.group)
            db.settings.saveProfile(null)
            db.settings.reload()
            assertNull(db.settings.values.value.vo2)
            assertEquals("7:0", db.scalar("SELECT generation||':'||completed FROM backup_state"))
        }
    }

    @Test fun failedBackupMarkerRollsBackSettingsAndBlocksFlushUntilRetry() = fixture { name, _ ->
        withDatabase(name) { db ->
            db.settings.reload()
            val sql = db.openHelper.writableDatabase
            sql.execSQL("CREATE TRIGGER fail BEFORE UPDATE ON backup_state BEGIN SELECT RAISE(ABORT, 'fail'); END")
            db.settings.saveTheme("dark")
            assertTrue(runCatching { db.settings.flush() }.isFailure)
            assertTrue(db.settings.saveFailed.value)
            assertEquals("1", db.scalar("SELECT theme IS NULL FROM app_settings"))
            assertEquals("0", db.scalar("SELECT generation FROM backup_state"))
            sql.execSQL("DROP TRIGGER fail")
            db.settings.retry()
            db.settings.flush()
            assertFalse(db.settings.saveFailed.value)
            assertEquals("dark", db.scalar("SELECT theme FROM app_settings"))
            assertEquals("1", db.scalar("SELECT generation FROM backup_state"))
        }
    }

    @Test fun failedPostRestoreReadCannotReuseOrSaveThePreviousSettings() = fixture { name, _ ->
        withDatabase(name) { db ->
            db.settings.reload()
            db.settings.saveTheme("dark")
            db.settings.flush()
            val sql = db.openHelper.writableDatabase
            sql.execSQL("UPDATE app_settings SET deleted_at=123, theme='light'")
            assertTrue(runCatching { db.settings.reload() }.isFailure)
            assertNull(db.settings.values.value.themeKey)
            assertTrue(runCatching { db.settings.saveGroup("F") }.isFailure)
            sql.execSQL("UPDATE app_settings SET deleted_at=NULL")
            db.settings.reload()
            assertEquals("light", db.settings.values.value.themeKey)
        }
    }
}
