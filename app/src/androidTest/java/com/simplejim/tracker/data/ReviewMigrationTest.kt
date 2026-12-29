package com.simplejim.tracker.data

import android.database.sqlite.SQLiteFullException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.R
import com.simplejim.tracker.openFailureMessage
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.SetKey
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReviewMigrationTest {
    private val bench = """[{"name":"Bench Press","sets":[{"weight":110,"reps":5}]}]"""
    private fun key(id: Int, index: Int, name: String, weight: Double = 110.0) =
        "$id/0/$index/1700000000000/${weight.toBits()}/5/$name"

    @Test
    fun oldReviewKeysAreMatchedBeforeFilteringOrConvertingAndNeverReapplied() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val name = "My lift / test & special"
            f.session(1, """[{"name":"$name","sets":[{"weight":102.0625,"reps":5},{"weight":102.0625,"reps":5}]}]""")
            f.session(2, """[{"name":"Squat","sets":[{"reps":5},{"weight":110,"reps":5}]}]""")
            f.session(3, bench)
            f.preference("set_reviews") {
                putString(key(1, 0, name, 102.0625), "tested")
                putString(key(1, 1, name, 102.0625), "excluded")
                putString(key(2, 1, "Squat"), "met")
                putString(key(3, 0, "Bench Press"), "met")
            }
            val original = File(f.prefs, "set_reviews.xml").readText()
            val db = f.open()
            val history = WorkoutRepository(db).loadWorkouts()
            val snapshot = ReviewStore(db).read()
            assertTrue(history.single { it.id == 3L }.legacyBench)
            assertEquals(
                mapOf(
                    SetKey(1, 0, 0) to Confirmation(true, true),
                    SetKey(1, 0, 1) to Confirmation(false),
                    SetKey(3, 0, 0) to Confirmation(true),
                ),
                snapshot.confirmations(history),
            )
            assertTrue(snapshot.setWarning)
            val set = history.single { it.id == 3L }.exercises.single().sets.single()
            ReviewStore(db).updateSet(3, requireNotNull(set.setId), Confirmation())
            val reopened = ReviewStore(f.open()).read()
            assertFalse(reopened.confirmations(history).containsKey(SetKey(3, 0, 0)))
            assertEquals(2, reopened.confirmations(history).size)
            assertEquals(original, File(f.prefs, "set_reviews.xml").readText())
        }
    }

    @Test
    fun permanentIdWinsOverSparsePositionAndWrongParentIsRejected() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val sets = """[{"weight":100,"reps":5},{"weight":110,"reps":5},{"weight":120,"reps":5}]"""
            f.session(1, """[{"name":"Squat","sets":$sets}]""")
            f.session(2, bench)
            val db = f.open()
            val history = WorkoutRepository(db).loadWorkouts()
            val last = history.single { it.id == 1L }.exercises.single().sets.last()
            val id = requireNotNull(last.setId)
            db.openHelper.writableDatabase.execSQL("UPDATE set_entry SET position=position+1 WHERE position>0")
            val store = ReviewStore(db)
            assertThrows(IllegalStateException::class.java) {
                runBlocking { store.updateSet(2, id, Confirmation(true)) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { store.updateSet(1, id, Confirmation(false, true)) }
            }
            store.updateSet(1, id, Confirmation(true, true))
            val next = f.open()
            val loaded = WorkoutRepository(next).loadWorkouts()
            assertEquals(mapOf(SetKey(1, 0, 2) to Confirmation(true, true)), ReviewStore(next).read().confirmations(loaded))
            assertEquals(120.0, loaded.single { it.id == 1L }.exercises.single().sets.last().weight, 0.0)
        }
    }

    @Test
    fun malformedXmlPreservedAndEmptyBenchSetNeverGrantsCredit() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(3, bench)
            f.preference("bench_rollout") { putStringSet("bench_session_ids", emptySet()) }
            val suspect = File(f.prefs, "run_reviews.xml")
            suspect.writeText("<map><set name=\"oops\">")
            val db = f.open()
            assertFalse(WorkoutRepository(db).loadWorkouts().single().legacyBench)
            val snapshot = ReviewStore(db).read()
            assertTrue(snapshot.runWarning)
            assertFalse(snapshot.setWarning)
            db.openHelper.readableDatabase.query(
                "SELECT payload FROM legacy_unreadable WHERE source='prefs_run_reviews' AND part=0",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(suspect.readBytes().contentEquals(cursor.getBlob(0)))
            }
            assertTrue(ReviewStore(f.open()).read().runWarning)
        }
    }

    @Test
    fun suspectBenchInputNeverCreatesAnAssumedPauseAndWarningsRequireResolution() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(3, bench)
            f.preference("bench_rollout") { putStringSet("bench_session_ids", setOf("3", "unknown")) }
            val db = f.open()
            assertFalse(WorkoutRepository(db).loadWorkouts().single().legacyBench)
            assertTrue(ReviewStore(db).read().setWarning)
            val reopened = f.open()
            assertTrue(ReviewStore(reopened).read().setWarning)
            reopened.openHelper.writableDatabase.execSQL(
                "UPDATE legacy_unreadable SET resolved_at=1700000000010 WHERE source='prefs_bench_rollout'",
            )
            val resolved = ReviewStore(f.open()).read()
            assertFalse(resolved.setWarning)
            assertFalse(resolved.historyWarning)
        }
    }

    @Test
    fun truncatedBenchAndWrongSetChoicesArePreservedTogetherWithoutGrantingCredit() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(3, bench)
            val broken = File(f.prefs, "bench_rollout.xml")
            broken.writeText("""<map><set name="bench_session_ids"><string>3</string>""")
            f.preference("set_reviews") { putString(key(3, 0, "Bench Press"), "unknown") }
            val db = f.open()
            val history = WorkoutRepository(db).loadWorkouts()
            assertFalse(history.single().legacyBench)
            val snapshot = ReviewStore(db).read()
            assertTrue(snapshot.setWarning)
            assertTrue(snapshot.confirmations(history).isEmpty())
            val retained = mutableMapOf<String, String>()
            db.openHelper.readableDatabase.query(
                "SELECT original_key,reason FROM legacy_unreadable WHERE source='recovery_review_inputs' AND part=0",
            ).use { cursor ->
                while (cursor.moveToNext()) retained[cursor.getString(0)] = cursor.getString(1)
            }
            assertEquals(
                mapOf("set_reviews" to "unmatched", "run_reviews" to "absent", "bench_rollout" to "unreadable"),
                retained,
            )
        }
    }

    @Test
    fun unsafeSourceAccessStopsUpgradeAndOffersAnActionableMessage() {
        ReviewFixture().use { f ->
            f.session(3, bench)
            val blocked = File(f.prefs, "set_reviews.xml")
            check(blocked.mkdir())
            val error = assertThrows(Exception::class.java) { f.open().openHelper.writableDatabase }
            assertTrue(blocked.isDirectory)
            assertEquals(R.string.review_input_failed, openFailureMessage(error))
            assertEquals(R.string.storage_full, openFailureMessage(IllegalStateException(SQLiteFullException())))
            assertEquals(R.string.open_failed, openFailureMessage(IllegalStateException()))
            check(blocked.delete())
            val loaded = runBlocking { WorkoutRepository(f.open()).loadWorkouts() }
            assertTrue(loaded.single().legacyBench)
        }
    }

    @Test
    fun badTypedValuesAndDuplicateKeysCannotHideOrOverrideGoodSiblings() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            listOf("before", "mixed", "duplicate", "nested", "empty", "after").forEach(f::run)
            val runs = File(f.prefs, "run_reviews.xml")
            runs.writeText(
                """<map>
                    <set name="before"><string>all_out</string></set>
                    <set name="mixed"><string>confirmed</string><int value="1"/></set>
                    <set name="duplicate"><string>confirmed</string></set>
                    <set><string>all_out</string></set>
                    <set name="nested"><string>confirmed<int value="1"/></string></set>
                    <set name="duplicate"><string>excluded</string></set>
                    <set name="empty"/>
                    <set name="missing-id"><string>confirmed</string></set>
                    <set name="after"><string>excluded</string></set>
                </map>""",
            )
            f.session(3, bench)
            f.session(4, bench)
            val sets = File(f.prefs, "set_reviews.xml")
            sets.writeText(
                """<map>
                    <string name="${key(3, 0, "Bench Press")}">met<int value="1"/></string>
                    <string name="${key(4, 0, "Bench Press")}">tested</string>
                </map>""",
            )
            repeat(2) {
                val db = f.open()
                val snapshot = ReviewStore(db).read()
                val history = WorkoutRepository(db).loadWorkouts()
                assertTrue(snapshot.setWarning)
                assertTrue(snapshot.runWarning)
                assertEquals(
                    mapOf("before" to RunReview(allOut = true), "after" to RunReview(excluded = true)),
                    snapshot.runs,
                )
                assertEquals(mapOf(SetKey(4, 0, 0) to Confirmation(true, true)), snapshot.confirmations(history))
                db.openHelper.readableDatabase.query(
                    "SELECT source,payload FROM legacy_unreadable WHERE source IN ('prefs_run_reviews','prefs_set_reviews')",
                ).use { rows ->
                    val originals = buildMap {
                        while (rows.moveToNext()) put(rows.getString(0), String(rows.getBlob(1), Charsets.UTF_8))
                    }
                    assertEquals(mapOf("prefs_run_reviews" to runs.readText(), "prefs_set_reviews" to sets.readText()), originals)
                }
            }
        }
    }

    @Test
    fun allThreeFilesAndTheirBackupsShareASinglePreflightBudget() {
        ReviewFixture().use { f ->
            f.session(3, bench)
            val files = listOf("set_reviews", "run_reviews", "bench_rollout").flatMap { name ->
                listOf(File(f.prefs, "$name.xml"), File(f.prefs, "$name.xml.bak"))
            }
            // Each file fits alone, and five fit together. Only the sixth exceeds 8 MiB.
            val size = 1_500_000L
            for (file in files) RandomAccessFile(file, "rw").use { it.setLength(size) }
            val error = assertThrows(Exception::class.java) { f.open().openHelper.writableDatabase }
            assertEquals(R.string.review_input_failed, openFailureMessage(error))
            assertTrue(files.all { it.length() == size })
            for (file in files) check(file.delete())
            val history = runBlocking { WorkoutRepository(f.open()).loadWorkouts() }
            assertEquals(3L, history.single().id)
        }
    }

    @Test
    fun interruptedWriteKeepsBackupIntactAndImportsOnlyCommittedFlags() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val expected = (1..7).associate { i ->
                val id = "run-$i"
                f.run(id)
                id to RunReview(i and 1 != 0, i and 2 != 0, i and 4 != 0)
            }
            f.run("run-0")
            f.preference("run_reviews") {
                expected.forEach { (id, flags) ->
                    putStringSet(id, buildSet {
                        if (flags.allOut) add("all_out")
                        if (flags.confirmed) add("confirmed")
                        if (flags.excluded) add("excluded")
                    })
                }
            }
            val xml = File(f.prefs, "run_reviews.xml")
            val backup = File(f.prefs, "run_reviews.xml.bak")
            xml.copyTo(backup)
            xml.writeText("<map>")
            val snapshot = ReviewStore(f.open()).read()
            assertEquals(expected, snapshot.runs)
            assertTrue(backup.isFile)
            assertEquals("<map>", xml.readText())
        }
    }
}
