package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.scoring.RunReview
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RetainedSourcesTest {
    private val squat = """{"name":"Squat","sets":[{"weight":102.0625,"reps":5}]}"""

    // Reopen after conversion and introduce one discrepancy at a time. A failed
    // check cannot drop even an unrelated original. Repairs here are synthetic.
    private suspend fun ReviewFixture.mismatch(damage: String, repair: String) {
        val db = open()
        val sql = db.openHelper.writableDatabase
        sql.execSQL(damage)
        assertFalse(damage, db.cleanupRecovery(source))
        sql.query(
            """SELECT count(*) FROM sqlite_master WHERE type='table'
               AND name IN ('workout_sessions','workout_draft','cardio_entries')""",
        ).use { rows ->
            assertTrue(rows.moveToFirst())
            assertEquals(3, rows.getInt(0))
        }
        sql.execSQL(repair)
    }

    private suspend fun ReviewFixture.damagedCopy(sourceName: String, key: String, part: Int = 0) {
        val db = open()
        val sql = db.openHelper.writableDatabase
        val filter = "WHERE source=? AND original_key=? AND part=?"
        val args = arrayOf<Any>(sourceName, key, part)
        val original = sql.query("SELECT payload FROM legacy_unreadable $filter", args).use { rows ->
            assertTrue(rows.moveToFirst())
            rows.getBlob(0)
        }
        val changed = original.clone()
        changed[changed.lastIndex] = (changed.last().toInt() xor 1).toByte()
        fun replace(bytes: ByteArray) = sql.execSQL(
            "UPDATE legacy_unreadable SET payload=? $filter", arrayOf<Any>(bytes, *args),
        )
        replace(changed)
        assertFalse("$sourceName $key $part", db.cleanupRecovery(source))
        replace(original)
    }

    @Test fun changedPositionValuesDatesAndExactNotesHoldCleanupUntilRepaired() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, "[$squat]")
            f.sql("UPDATE workout_sessions SET notes=CAST(x'610062' AS TEXT)")
            f.run("walk")
            f.open().openHelper.writableDatabase
            f.mismatch(
                "UPDATE workout SET notes=CAST(x'610063' AS TEXT) WHERE from_v3=1",
                "UPDATE workout SET notes=CAST(x'610062' AS TEXT) WHERE from_v3=1",
            )
            f.mismatch("UPDATE set_entry SET original_position=NULL", "UPDATE set_entry SET original_position=0")
            f.mismatch("UPDATE set_entry SET load_exact_text='102.063'", "UPDATE set_entry SET load_exact_text='102.0625'")
            f.mismatch("UPDATE workout_exercise SET position=1", "UPDATE workout_exercise SET position=0")
            f.mismatch("UPDATE cardio_entry SET distance_unit='MILE'", "UPDATE cardio_entry SET distance_unit='KILOMETER'")
            // Use another valid zone to model travelling after the original conversion.
            val db = f.open().openHelper.writableDatabase
            db.execSQL("UPDATE workout SET zone='Pacific/Kiritimati',local_date='2023-11-14' WHERE from_v3=1")
            assertFalse(f.open().cleanupRecovery(f.source))
            f.open().openHelper.writableDatabase.execSQL(
                "UPDATE workout SET local_date='2023-11-15' WHERE from_v3=1",
            )
            assertTrue(f.open().cleanupRecovery(f.source))
        }
    }

    @Test fun untimedFieldsAndDraftExceptionsAreCheckedSeparatelyAcrossChunks() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.sql("INSERT INTO workout_sessions VALUES(7,x'ffe0','keep',?)", "[$squat]")
            f.sql("INSERT INTO workout_draft VALUES(1,-1,?)", "x".repeat(600_000))
            f.sql("INSERT INTO workout_draft VALUES(2,1,NULL)")
            f.sql("INSERT INTO workout_draft VALUES(3,1,'unexpected')")
            f.open().openHelper.writableDatabase
            for (source in listOf("workout_performed_at", "workout_notes", "workout_sessions")) {
                f.damagedCopy(source, "7")
            }
            f.damagedCopy("workout_draft_revision", "1")
            f.damagedCopy("workout_draft", "1", 1)
            f.damagedCopy("workout_draft", "3")
            assertTrue(f.open().cleanupRecovery(f.source))
            val reopened = f.open()
            assertTrue(WorkoutRepository(reopened).readDraft().blocked)
            assertTrue(WorkoutRepository(reopened).loadWorkouts().isEmpty())
        }
    }

    @Test fun partialWorkoutsKeepOriginalPositionsAndCorrectRecoveryOwner() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, "[null,$squat]")
            f.session(2, "[$squat]")
            f.open().openHelper.writableDatabase
            f.mismatch(
                "UPDATE workout_exercise SET original_position=0 WHERE original_position=1",
                "UPDATE workout_exercise SET original_position=1 WHERE workout_id=(SELECT id FROM workout WHERE session_key=1)",
            )
            fun link(id: Int) = """UPDATE legacy_unreadable SET workout_id=(SELECT id FROM workout WHERE session_key=$id)
                                  WHERE source='workout_sessions'"""
            f.mismatch(link(2), link(1))
            f.damagedCopy("workout_sessions", "1")
            assertTrue(f.open().cleanupRecovery(f.source))
            val history = WorkoutRepository(f.open()).loadWorkouts()
            assertTrue(history.single { it.id == 1L }.hasUnreadableDetails)
            assertFalse(history.single { it.id == 2L }.hasUnreadableDetails)
        }
    }

    @Test fun invalidDraftCounterIsCheckedWithoutReplayingChangedText() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val draft = WorkoutDraft("draft", listOf(DraftExercise(1, "Row", listOf(DraftSet("102.", "")))))
            f.sql("INSERT INTO workout_draft VALUES(1,?,?)", 1.0000000000000002, WorkoutDraftJson.encode(draft))
            val repo = WorkoutRepository(f.open())
            val changed = draft.copy(notes = "continued")
            val token = repo.writeDraft(repo.readDraft().token, changed)
            f.damagedCopy("workout_draft_revision", "1")
            f.mismatch(
                "UPDATE workout SET local_date='broken' WHERE draft_state='editing'",
                "UPDATE workout SET local_date=NULL WHERE draft_state='editing'",
            )
            assertTrue(f.open().cleanupRecovery(f.source))
            val restored = WorkoutRepository(f.open()).readDraft()
            assertEquals(token, restored.token)
            assertEquals(changed, restored.draft)
        }
    }

    @Test fun reviewWarningsMustKeepEveryOriginalByteEvenAfterResolution() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.prefs.resolve("run_reviews.xml").writeText("<map>")
            f.prefs.resolve("bench_rollout.xml").writeText("<map>")
            f.open().openHelper.writableDatabase.execSQL(
                "UPDATE legacy_unreadable SET resolved_at=123 WHERE source='prefs_run_reviews'",
            )
            f.damagedCopy("prefs_run_reviews", "run_reviews")
            f.damagedCopy("prefs_bench_rollout", "bench_rollout")
            val where = "WHERE source='recovery_review_inputs' AND original_key='set_reviews'"
            f.mismatch(
                "UPDATE legacy_unreadable SET original_key='missing' $where",
                "UPDATE legacy_unreadable SET original_key='set_reviews' WHERE original_key='missing'",
            )
            f.mismatch(
                "UPDATE legacy_unreadable SET byte_count=1 $where",
                "UPDATE legacy_unreadable SET byte_count=0 $where",
            )
            assertTrue(f.open().cleanupRecovery(f.source))
            val snapshot = ReviewStore(f.open()).read()
            assertTrue(snapshot.setWarning)
            assertFalse(snapshot.runWarning)
        }
    }

    @Test fun frozenReviewStatusMustMatchXmlButInterruptedInputMayBeBroken() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.prefs.resolve("run_reviews.xml").writeText("<map")
            f.prefs.resolve("run_reviews.xml.bak").writeText("<map/>")
            f.prefs.resolve("set_reviews.xml").writeText("<map/>")
            f.open().openHelper.writableDatabase
            val where = "WHERE source='recovery_review_inputs' AND original_key='set_reviews'"
            f.mismatch(
                "UPDATE legacy_unreadable SET reason='present' $where",
                "UPDATE legacy_unreadable SET reason='empty' $where",
            )
            f.damagedCopy("recovery_review_inputs", "run_reviews")
            assertTrue(f.open().cleanupRecovery(f.source))
            assertFalse(ReviewStore(f.open()).read().runWarning)
        }
    }

    @Test fun changedBenchEligibilityHoldsCleanupUntilEachOccurrenceMatchesTheFrozenChoice() = runBlocking<Unit> {
        val bench = squat.replace("Squat", "Bench Press")
        val subset = """<map><set name="bench_session_ids"><string>1</string></set></map>"""
        val cases = listOf<Pair<String?, Set<Int>>>(
            null to setOf(1, 2),
            """<map><set name="bench_session_ids"/></map>""" to emptySet(),
            "<map>" to emptySet(),
            subset.replace("</set>", "<string>bad</string></set>") to emptySet(),
            subset to setOf(1),
        )
        for ((xml, eligible) in cases) ReviewFixture().use { f ->
            f.session(1, "[$bench,$squat,$bench]")
            f.session(2, "[$bench]")
            if (xml != null) f.prefs.resolve("bench_rollout.xml").writeText(xml)
            if (xml == subset) {
                // The committed backup takes precedence over the interrupted main file.
                f.prefs.resolve("bench_rollout.xml.bak").writeText(subset)
                f.prefs.resolve("bench_rollout.xml").writeText("<map/>")
            }
            f.open().openHelper.writableDatabase
            fun flip(filter: String) = "UPDATE workout_exercise SET legacy_paused_bench=1-legacy_paused_bench WHERE $filter"
            for (filter in listOf(
                "position=2", "recorded_name='Squat'", "workout_id=(SELECT id FROM workout WHERE session_key=2)",
            )) {
                f.mismatch(flip(filter), flip(filter))
            }
            assertTrue(f.open().cleanupRecovery(f.source))
            f.open().openHelper.readableDatabase.query(
                """SELECT w.session_key, e.position, e.legacy_paused_bench FROM workout_exercise e
                   JOIN workout w ON w.id=e.workout_id""",
            ).use { rows ->
                assertEquals(4, rows.count)
                while (rows.moveToNext()) {
                    assertEquals(rows.getInt(0) in eligible && rows.getInt(1) != 1, rows.getInt(2) == 1)
                }
            }
        }
    }

    @Test fun longRecordedNamesAndNormalizedKeysMustBothMatch() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val name = "İ" + "A".repeat(150_000)
            f.session(1, "[${squat.replace("Squat", name)}]")
            f.open().openHelper.writableDatabase
            f.mismatch(
                "UPDATE exercise SET strength_key='damaged'",
                "UPDATE exercise SET strength_key='i\u0307'||lower(substr(name,2))",
            )
            assertTrue(f.open().cleanupRecovery(f.source))
            assertEquals(name, WorkoutRepository(f.open()).loadWorkouts().single().exercises.single().name)
        }
    }

    @Test fun staleCardioIndexAndDuplicateIdsUsePhysicalRows() = runBlocking<Unit> {
        for (collision in listOf(false, true)) ReviewFixture().use { f ->
            f.run("run-2")
            if (collision) f.sql("INSERT INTO cardio_entries VALUES('sun-2',1,'STAIRS',900,NULL,NULL,NULL,1000,NULL)")
            f.flipRowBit("cardio_entries", "run-2", 1)
            val db = f.open()
            val entries = db.cardioDao().entries()
            if (collision) {
                assertTrue(entries.isEmpty())
                f.damagedCopy("cardio_entries", "rowid:1")
                f.damagedCopy("cardio_entries", "rowid:2")
            } else {
                assertEquals("sun-2", entries.single().id)
                ReviewStore(db).updateRun("sun-2", RunReview(confirmed = true))
            }
            assertTrue(f.open().cleanupRecovery(f.source))
            val reopened = f.open()
            assertEquals(entries.map { it.copy(revision = 1) }, reopened.cardioDao().entries())
            if (!collision) assertTrue(ReviewStore(reopened).read().runs.getValue("sun-2").confirmed)
        }
    }
}
