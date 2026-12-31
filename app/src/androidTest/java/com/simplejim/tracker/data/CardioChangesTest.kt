package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.canChart
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.RunningHistory
import com.simplejim.tracker.standards.LifterProfile
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardioChangesTest {
    private suspend fun ReviewFixture.cleaned(): WorkoutDatabase {
        open().openHelper.writableDatabase
        return open().also { check(it.cleanupRecovery(source)) }
    }

    private fun WorkoutDatabase.count(rows: String) =
        openHelper.readableDatabase.compileStatement("SELECT count(*) FROM $rows").use { it.simpleQueryForLong() }

    @Test
    fun editDeleteAndUndoKeepExactValuesForAllFourActivitiesAfterReopening() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            val at = 1_700_000_000_000L
            val entries = listOf(
                CardioEntry("t", at, "TREADMILL", 1500, 3107, "MILE", -1001),
                CardioEntry("s", at, "STAIRS", 900, floorThousandths = 81234, levelThousandths = 0),
                CardioEntry("r", at, "OUTDOOR_RUN", 1500, 5000, "KILOMETER"),
                CardioEntry("w", at, "OUTDOOR_WALK", 3600, 3001, "MILE"),
            )
            var db = fixture.cleaned()
            for (entry in entries) {
                val dao = db.cardioDao()
                check(dao.insert(entry) != -1L)
                val edit = db.openCardioEdit(entry.id)
                val old = edit.entry
                val next = when (CardioKind.valueOf(entry.kind)) {
                    CardioKind.TREADMILL -> old.copy(inclineThousandths = 0)
                    CardioKind.STAIRS -> old.copy(floorThousandths = 81235, levelThousandths = null)
                    CardioKind.OUTDOOR_RUN -> old.copy(durationSeconds = 1440)
                    CardioKind.OUTDOOR_WALK -> old.copy(distanceUnit = "KILOMETER", distanceThousandths = 4830)
                }
                // Merely opening an editor and working on the copy cannot change the original.
                assertEquals(old, dao.entry(entry.id))
                assertEquals(0L, db.count("change_log WHERE deleted_at IS NULL"))
                val undo = db.saveCardioEdit(edit, next)
                assertFalse(undo.deletion)
                assertEquals(next.copy(revision = 1), dao.entry(entry.id))
                db.undoCardio(undo)
                assertEquals(old.copy(revision = 2), dao.entry(entry.id))
                val deletion = db.deleteCardio(db.openCardioEdit(entry.id))
                assertTrue(deletion.deletion)
                assertNull(dao.entry(entry.id))
                assertFalse(dao.entries().any { it.id == entry.id })
                assertEquals(1L, db.count("cardio_entry WHERE deleted_at IS NOT NULL"))
                db = fixture.open()
                db.undoCardio(deletion)
                assertEquals(old.copy(revision = 4), db.cardioDao().entry(entry.id))
                assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { db.undoCardio(deletion) } }
            }
            assertEquals(4L, db.count("cardio_entry"))
            assertEquals(8L, db.count("change_log WHERE entity='cardio' AND deleted_at IS NOT NULL"))
        }
    }

    @Test
    fun changedPerformanceClearsConfirmationsKeepsExclusionAndUndoRestoresAllChoices() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            val id = "legacy-run"
            fixture.run(id)
            val db = fixture.cleaned()
            val sql = db.openHelper.writableDatabase
            sql.execSQL("UPDATE cardio_entry SET notes='keep',source_key='import',counts=0,confirmed=1,all_out=1")
            val edit = db.openCardioEdit(id)
            val reviews = ReviewStore(db)
            val original = RunReview(allOut = true, confirmed = true, excluded = true)
            assertEquals(original, reviews.read().runs[id])
            val undo = db.saveCardioEdit(edit, edit.entry.copy(distanceUnit = "MILE"))
            assertEquals(RunReview(excluded = true), reviews.read().runs[id])
            assertEquals(1L, db.count(
                """change_log l JOIN cardio_entry c ON l.entity_id=c.id WHERE l.entity='cardio'
                   AND c.id!=c.entry_key AND c.entry_key='legacy-run' AND c.from_v3=1 AND c.zone_inferred=1""",
            ))
            db.undoCardio(undo)
            assertEquals(original, reviews.read().runs[id])
            assertEquals(edit.entry.copy(revision = 2), db.cardioDao().entry(id))
            val deletion = db.deleteCardio(db.openCardioEdit(id))
            assertTrue(reviews.read().runs.isEmpty())
            db.undoCardio(deletion)
            assertEquals(original, reviews.read().runs[id])
            assertEquals(1L, db.count("cardio_entry WHERE notes='keep' AND source_key='import'"))
        }
    }

    @Test
    fun realNoonAndDateOnlySurviveReopenMeasurementChangeDeletionAndUndo() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            var db = fixture.cleaned()
            val noon = Instant.parse("2024-01-02T12:00:00Z").toEpochMilli()
            val run = CardioEntry("noon", noon, "OUTDOOR_RUN", 1500, 5000, "KILOMETER", zoneId = "UTC")
            check(db.cardioDao().insert(run) > 0)
            val original = db.openCardioEdit(run.id)
            assertTrue(original.entry.hasTime)
            val day = LocalDate.of(2024, 1, 1)
            val undoMove = db.saveCardioEdit(original, original.entry.copy(localDate = day))
            db = fixture.open()
            val moved = db.openCardioEdit(run.id)
            assertFalse(moved.entry.hasTime)
            assertEquals(day, moved.entry.localDate)
            assertEquals(Instant.parse("2024-01-01T12:00:00Z").toEpochMilli(), moved.entry.recordedAt)
            db.undoCardio(undoMove)
            assertEquals(original.entry.copy(revision = 2), db.cardioDao().entry(run.id))

            val again = db.openCardioEdit(run.id)
            db.saveCardioEdit(again, again.entry.copy(localDate = day))
            val edit = db.openCardioEdit(run.id)
            db.saveCardioEdit(edit, edit.entry.copy(durationSeconds = 1490))
            val changed = db.openCardioEdit(run.id)
            assertFalse(changed.entry.hasTime)
            val undoDeletion = db.deleteCardio(changed)
            db = fixture.open()
            db.undoCardio(undoDeletion)
            assertEquals(changed.entry.copy(revision = 6), db.cardioDao().entry(run.id))
        }
    }

    @Test
    fun movingARunUsesItsOriginalZoneAndChangesOnlyTheRecentBest() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            val db = fixture.cleaned()
            val dao = db.cardioDao()
            val zone = ZoneId.of("America/Los_Angeles")
            val at = Instant.parse("2024-03-10T04:00:00Z")
            val run = CardioEntry("run", at.toEpochMilli(), "OUTDOOR_RUN", 1500, 5000, "KILOMETER", zoneId = zone.id)
            check(dao.insert(run) != -1L)
            val reviews = ReviewStore(db)
            val choice = RunReview(allOut = true, confirmed = true)
            reviews.updateRun(run.id, choice)
            val profile = LifterProfile("F", 35, BigDecimal("65"), "kg")
            suspend fun best() = RunningHistory(
                dao.entries(), profile, Instant.parse("2024-06-01T12:00:00Z"), ZoneId.of("Asia/Tokyo"), reviews.read().runs,
            ).bestAsOf()
            val edit = db.openCardioEdit(run.id)
            assertEquals(LocalDate.of(2024, 3, 9), edit.entry.localDate)
            assertEquals(choice, best().recent?.review)
            val day = LocalDate.of(2024, 2, 29)
            val token = db.saveCardioEdit(edit, edit.entry.copy(localDate = day))
            val moved = dao.entries().single()
            assertEquals(day, moved.localDate)
            assertEquals(zone.id, moved.zoneId)
            assertEquals(Instant.parse("2024-02-29T20:00:00Z"), Instant.ofEpochMilli(moved.recordedAt))
            assertEquals(choice, best().allTime?.review)
            assertNull(best().recent)
            db.undoCardio(token)
            assertEquals(edit.entry.copy(revision = edit.entry.revision + 2), dao.entries().single())
            assertEquals(choice, best().recent?.review)
            val deletion = db.deleteCardio(db.openCardioEdit(run.id))
            assertNull(best().allTime)
            db.undoCardio(deletion)
            assertNotNull(best().recent)
        }
    }

    @Test
    fun repairingPartialCardioPreservesArchivedBytesAndUndoRestoresIncompleteStatus() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            fixture.sql(
                """INSERT INTO cardio_entries VALUES
                   ('partial',1700000000000,'TREADMILL',1500,5000,'KILOMETER','broken',NULL,NULL)""",
            )
            val db = fixture.cleaned()
            val dao = db.cardioDao()
            fun archived() = db.openHelper.readableDatabase.compileStatement(
                """SELECT hex(payload) FROM legacy_unreadable l JOIN cardio_entry c ON l.cardio_id=c.id
                   WHERE l.source='cardio_entries' AND c.entry_key='partial' AND l.resolved_at IS NULL""",
            ).use { it.simpleQueryForString() }
            val bytes = archived()
            val original = db.openCardioEdit("partial")
            assertTrue(original.entry.detailsIncomplete)
            // Blank incline is valid input. Moving the activity alone must not make
            // the original damaged incline eligible for scores or the chart.
            db.saveCardioEdit(original, original.entry.copy(localDate = LocalDate.of(2023, 3, 20)))
            val edit = db.openCardioEdit("partial")
            assertTrue(edit.entry.detailsIncomplete)
            assertFalse(edit.entry.canChart(CardioKind.TREADMILL))
            val token = db.saveCardioEdit(edit, edit.entry.copy(inclineThousandths = 0))
            val corrected = dao.entries().single()
            assertTrue(corrected.canChart(CardioKind.TREADMILL))
            assertEquals(bytes, archived())
            db.undoCardio(token)
            assertEquals(edit.entry.copy(revision = edit.entry.revision + 2), dao.entries().single())
            assertFalse(dao.entries().single().canChart(CardioKind.TREADMILL))
            assertEquals(bytes, archived())
        }
    }

    @Test
    fun aReviewResetEditOrUndoMakesEveryOlderOperationStale() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            fixture.run("r")
            val db = fixture.cleaned()
            val reviews = ReviewStore(db)
            val stale = db.openCardioEdit("r")
            reviews.updateRun("r", RunReview(confirmed = true))
            assertThrows(WorkoutRevisionConflict::class.java) {
                runBlocking { db.saveCardioEdit(stale, stale.entry.copy(durationSeconds = 1499)) }
            }
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { db.deleteCardio(stale) } }
            assertEquals(0L, db.count("change_log"))
            val edit = db.openCardioEdit("r")
            val undo = db.saveCardioEdit(edit, edit.entry.copy(durationSeconds = 1488))
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { db.deleteCardio(edit) } }
            // Reset after correction is still a deliberate write when the flags are already clear.
            reviews.updateRun("r", RunReview())
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { db.undoCardio(undo) } }
            val current = db.openCardioEdit("r")
            db.undoCardio(db.deleteCardio(current))
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { db.deleteCardio(current) } }
            assertEquals(1488L, db.cardioDao().entries().single().durationSeconds)
            assertTrue(reviews.read().runs.isEmpty())
        }
    }

    @Test
    fun recoveryIsRecheckedInsideEveryChangeEvenAfterOpeningTheEditor() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            fixture.run("r")
            val upgrading = fixture.open()
            assertThrows(IllegalStateException::class.java) { runBlocking { upgrading.openCardioEdit("r") } }
            val db = fixture.cleaned()
            val sql = db.openHelper.writableDatabase
            val original = db.openCardioEdit("r")
            val undo = db.saveCardioEdit(original, original.entry.copy(durationSeconds = 1488))
            val edit = db.openCardioEdit("r")
            sql.execSQL("UPDATE recovery_state SET phase='files',pending_files='{}'")
            assertThrows(IllegalStateException::class.java) {
                runBlocking { db.saveCardioEdit(edit, edit.entry.copy(durationSeconds = 1499)) }
            }
            assertThrows(IllegalStateException::class.java) { runBlocking { db.deleteCardio(edit) } }
            assertThrows(IllegalStateException::class.java) { runBlocking { db.undoCardio(undo) } }
            assertEquals(edit.entry, db.cardioDao().entries().single())
            assertEquals(1L, db.count("change_log WHERE deleted_at IS NULL"))
            assertTrue(db.cleanupRecovery(fixture.source))
            db.undoCardio(undo)
            assertEquals(original.entry.copy(revision = 2), db.cardioDao().entries().single())
        }
    }

    @Test
    fun badInputAndDamagedOrMisdirectedUndoNeverChangeHistory() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            fixture.run("r")
            val db = fixture.cleaned()
            val edit = db.openCardioEdit("r")
            val old = edit.entry
            val invalid = listOf(
                old.copy(hasTime = false), old.copy(id = "other"), old.copy(recordedAt = 1), old.copy(kind = "OUTDOOR_WALK"),
                old.copy(durationSeconds = 0), old.copy(distanceUnit = "BAD"), old.copy(distanceThousandths = -1),
                old.copy(localDate = LocalDate.of(9999, 1, 1)), old.copy(floorThousandths = 1000),
            )
            for (entry in invalid) {
                assertThrows(IllegalArgumentException::class.java) { runBlocking { db.saveCardioEdit(edit, entry) } }
            }
            assertEquals(old, db.cardioDao().entries().single())
            assertEquals(0L, db.count("change_log"))
            val undo = db.saveCardioEdit(edit, old.copy(durationSeconds = 1440))
            val sql = db.openHelper.writableDatabase
            sql.execSQL("UPDATE change_log SET entity='workout'")
            assertThrows(WorkoutRevisionConflict::class.java) { runBlocking { db.undoCardio(undo) } }
            // An otherwise valid snapshot with the same byte count must also fail.
            sql.execSQL("UPDATE change_log SET entity='cardio',before_json=replace(before_json,'1500','1550')")
            assertThrows(IllegalStateException::class.java) { runBlocking { db.undoCardio(undo) } }
            assertEquals(old.copy(durationSeconds = 1440, revision = 1), db.cardioDao().entries().single())
            assertEquals(1L, db.count("change_log WHERE deleted_at IS NULL"))
        }
    }

    @Test
    fun anExhaustedRevisionCannotCommitAChangeThatWouldPreventUndo() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            fixture.run("r")
            val db = fixture.cleaned()
            db.openHelper.writableDatabase.execSQL("UPDATE cardio_entry SET revision=9223372036854775806")
            val edit = db.openCardioEdit("r")
            assertThrows(IllegalStateException::class.java) { runBlocking { db.deleteCardio(edit) } }
            assertEquals(edit.entry, db.cardioDao().entries().single())
            assertEquals(0L, db.count("change_log"))
        }
    }

    @Test
    fun interruptedEditDeleteAndUndoRollBackActivityAndLogTogether() = runBlocking<Unit> {
        ReviewFixture().use { fixture ->
            fixture.run("r")
            val db = fixture.cleaned()
            val edit = db.openCardioEdit("r")
            val next = edit.entry.copy(durationSeconds = 1440)
            val sql = db.openHelper.writableDatabase
            sql.execSQL("""CREATE TRIGGER fail_change BEFORE UPDATE ON cardio_entry
                BEGIN SELECT RAISE(ABORT,'interrupt'); END""")
            assertThrows(Exception::class.java) { runBlocking { db.saveCardioEdit(edit, next) } }
            assertThrows(Exception::class.java) { runBlocking { db.deleteCardio(edit) } }
            assertEquals(edit.entry, db.cardioDao().entries().single())
            assertEquals(0L, db.count("change_log"))
            sql.execSQL("DROP TRIGGER fail_change")
            val undo = db.saveCardioEdit(edit, next)
            sql.execSQL("""CREATE TRIGGER fail_undo BEFORE UPDATE ON change_log
                BEGIN SELECT RAISE(ABORT,'interrupt'); END""")
            assertThrows(Exception::class.java) { runBlocking { db.undoCardio(undo) } }
            assertEquals(next.copy(revision = 1), db.cardioDao().entries().single())
            assertEquals(1L, db.count("change_log WHERE deleted_at IS NULL"))
            sql.execSQL("DROP TRIGGER fail_undo")
            db.undoCardio(undo)
            assertEquals(edit.entry.copy(revision = 2), db.cardioDao().entries().single())
        }
    }
}
