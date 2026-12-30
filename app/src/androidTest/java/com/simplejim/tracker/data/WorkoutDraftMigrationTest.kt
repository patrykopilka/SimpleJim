package com.simplejim.tracker.data

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.DraftValidation
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.editSet
import com.simplejim.tracker.isBackdatedWorkout
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.validateForSave
import com.simplejim.tracker.withRepsInput
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A migration fixture must not inspect the installed application's preference files. */
internal fun isolatedMigration(context: Context, name: String) =
    WorkoutDatabase.MIGRATION_3_4(object : ContextWrapper(context) {
        override fun getDataDir() = File(context.cacheDir, name)
    })

@RunWith(AndroidJUnit4::class)
class WorkoutDraftMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun migrationChainPreservesV1HistoryAndStoresIncompleteDraftAcrossOpen() = runBlocking<Unit> {
        val name = "room-draft-migration-" + UUID.randomUUID()
        try {
            context.openOrCreateDatabase(name, 0, null).use { database ->
                database.createHistoryTable()
                database.execSQL("INSERT INTO workout_sessions VALUES (1, 123, 'old notes', '[]')")
                database.version = 1
            }
            val draft = WorkoutDraft(
                notes = "warm up",
                exercises = listOf(DraftExercise(19, "Squat", listOf(DraftSet("102.", "")))),
            )
            open(name).useDb { database ->
                val repository = WorkoutRepository(database)
                val history = repository.loadWorkouts().single()
                assertEquals(WorkoutSession(1, 123, "old notes", emptyList()), history.copy(localDate = null, zoneId = null))
                assertNotNull(history.localDate)
                assertNotNull(history.zoneId)
                val stored = repository.readDraft()
                assertEquals(0L, stored.revision)
                assertEquals(1L, repository.writeDraft(stored.token, draft).revision)
            }
            open(name).useDb { database ->
                val repository = WorkoutRepository(database)
                assertEquals(draft, repository.readDraft().draft)
                assertEquals(1, repository.loadWorkouts().size)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun restoredArabicIndicRepsCanBeEditedAndCommittedAcrossReopens() = runBlocking<Unit> {
        val name = "room-unicode-reps-" + UUID.randomUUID()
        val legacy = """
            {"version":1,"notes":"","exercises":[{"id":1,"name":"Squat","sets":[{"weight":"95","reps":"١٢"}]}]}
        """.trimIndent()
        try {
            seedDraft(name, legacy)
            open(name).useDb { database ->
                val repository = WorkoutRepository(database)
                val stored = repository.readDraft()
                val draft = requireNotNull(stored.draft)
                val exercise = draft.exercises.single()
                assertEquals("١٢", exercise.sets.single().reps)
                val edited = exercise.editSet(exercise.sets.single().id) { it.withRepsInput("٨") }
                repository.writeDraft(stored.token, draft.copy(exercises = listOf(edited)))
            }
            open(name).useDb { database ->
                val repository = WorkoutRepository(database)
                val stored = repository.readDraft()
                val draft = requireNotNull(stored.draft)
                assertEquals("٨", draft.exercises.single().sets.single().reps)
                repository.commitWorkout(draft.sessionAt(123), stored.token, draft)
            }
            open(name).useDb { database ->
                val repository = WorkoutRepository(database)
                assertNull(repository.readDraft().draft)
                val set = repository.loadWorkouts().single().exercises.single().sets.single()
                assertEquals(WorkoutSet(95.0, 8), set.copy(setId = null))
                assertNotNull(set.setId)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun saveAndResetNeverLetAStaleWriteRestoreClearedDraft() = runBlocking<Unit> {
        memory().useDb { database ->
            val repository = WorkoutRepository(database)
            val first = repository.readDraft()
            val draft = entered("saved")
            val persisted = repository.writeDraft(first.token, draft)
            val committed = repository.commitWorkout(draft.sessionAt(1), persisted, draft)
            assertNull(repository.readDraft().draft)
            assertTrue(runCatching { repository.writeDraft(persisted, draft) }.exceptionOrNull() is DraftRevisionConflict)
            assertTrue(runCatching {
                repository.commitWorkout(draft.sessionAt(2), persisted, draft)
            }.exceptionOrNull() is DraftRevisionConflict)
            assertEquals(listOf(1L), repository.loadWorkouts().map { it.id })

            val revised = repository.writeDraft(committed.token, entered("new draft"))
            val reset = repository.writeDraft(revised, null)
            assertEquals(reset, repository.readDraft().token)
            assertNull(repository.readDraft().draft)
            assertTrue(runCatching { repository.writeDraft(revised, draft) }.exceptionOrNull() is DraftRevisionConflict)
            assertEquals(1, repository.loadWorkouts().size)
        }
    }

    @Test
    fun failedSessionInsertDoesNotClearDraftOrModifyExistingWorkout() = runBlocking<Unit> {
        memory().useDb { database ->
            val repository = WorkoutRepository(database)
            val original = entered("first workout")
            val saved = repository.commitWorkout(original.sessionAt(1), repository.readDraft().token, original)
            val next = entered("keep this draft")
            val token = repository.writeDraft(saved.token, next)
            // Same-millisecond saves are now legal. Fail after promotion to exercise real rollback.
            database.openHelper.writableDatabase.execSQL(
                "CREATE TEMP TRIGGER fail_new_slot BEFORE INSERT ON workout WHEN NEW.draft_slot = 1 " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated failure'); END",
            )
            val pendingSave = next.sessionAt(1)
            assertTrue(runCatching { repository.commitWorkout(pendingSave, token, next) }.isFailure)
            assertEquals(next, repository.readDraft().draft)
            assertEquals(token, repository.readDraft().token)
            assertEquals(saved.workout, repository.loadWorkouts().single())
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_new_slot")
            val retried = repository.commitWorkout(pendingSave, token, next)
            assertEquals(1L, retried.workout.savedAt)
            assertEquals(1L, retried.workout.performedAt)
            assertFalse(isBackdatedWorkout(retried.workout.savedAt, retried.workout.performedAt))
            assertEquals(listOf(retried.workout, saved.workout), repository.loadWorkouts())
        }
    }

    @Test
    fun blockedDraftKeepsItsBytesAndRevisionUntilExplicitReset() = runBlocking<Unit> {
        val name = "blocked-draft-" + UUID.randomUUID()
        try {
            seedDraft(name, "{broken")
            open(name).useDb { database ->
                val repository = WorkoutRepository(database)
                val blocked = repository.readDraft()
                assertEquals(17L, blocked.revision)
                assertTrue(blocked.blocked)
                assertNotNull(blocked.recoveryId)
                assertEquals(blocked, repository.readDraft(retryBlocked = true))
                val draft = entered("late")
                assertTrue(runCatching { repository.writeDraft(blocked.token, draft) }.isFailure)
                val fresh = repository.writeDraft(blocked.token, null)
                assertNotEquals(blocked.token.id, fresh.id)
                assertEquals(18L, fresh.revision)
                assertNull(repository.readDraft().draft)
                assertTrue(runCatching { repository.writeDraft(blocked.token, draft) }.isFailure)
                assertTrue(runCatching { repository.writeDraft(fresh.copy(revision = 0), draft) }.isFailure)
                assertEquals(19L, repository.writeDraft(fresh, draft).revision)
                val db = database.openHelper.readableDatabase
                db.query(
                    "SELECT w.status, w.draft_slot, u.payload, u.resolved_at FROM legacy_unreadable u " +
                        "JOIN workout w ON w.id = u.workout_id WHERE u.source = 'workout_draft'",
                ).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("retired_draft", it.getString(0))
                    assertTrue(it.isNull(1))
                    assertEquals("{broken", it.getBlob(2).decodeToString())
                    assertFalse(it.isNull(3))
                }
                db.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
                assertTrue(repository.loadWorkouts().isEmpty())
            }
            open(name).useDb {
                val restored = WorkoutRepository(it).readDraft()
                assertEquals("late", restored.draft?.notes)
                assertEquals(19L, restored.revision)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun slotAndSetIdsSurviveEditsAndPromotionWithoutBlankRows() = runBlocking<Unit> {
        val name = "stable-ids-" + UUID.randomUUID()
        try {
            seedDraft(name, null)
            val draft = WorkoutDraft(
                "before",
                listOf(
                    DraftExercise(18, " Squat ", listOf(DraftSet("100", "5", "a"), DraftSet(), DraftSet("110", "5", "b"))),
                    DraftExercise(19, "squat", listOf(DraftSet("120", "5", "a"))),
                    DraftExercise(20),
                ),
            )
            val initialIds = open(name).useDb { database ->
                val repository = WorkoutRepository(database)
                val empty = repository.readDraft()
                assertEquals(17L, empty.revision)
                assertNull(empty.draft)
                assertTrue(runCatching {
                    repository.writeDraft(empty.token.copy(revision = 16), draft)
                }.exceptionOrNull() is DraftRevisionConflict)
                val token = repository.writeDraft(empty.token, draft)
                assertEquals(18L, token.revision)
                assertEquals(draft, repository.readDraft().draft)
                val ids = database.enteredIds()
                assertEquals(3, ids.toSet().size)
                repository.writeDraft(token, draft.copy(notes = "after"))
                assertEquals(ids, database.enteredIds())
                ids
            }
            open(name).useDb { database ->
                val repository = WorkoutRepository(database)
                val stored = repository.readDraft()
                val input = requireNotNull(stored.draft)
                val saved = repository.commitWorkout(input.sessionAt(200), stored.token, input)
                val exercises = saved.workout.exercises
                assertEquals(initialIds, exercises.flatMap { e -> e.sets.map { it.setId } })
                assertEquals(listOf(2, 1), exercises.map { it.sets.size })
                val db = database.openHelper.readableDatabase
                db.query("SELECT count(*) FROM exercise").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(1, it.getInt(0))
                }
                assertEquals(saved.workout, repository.loadWorkouts().single())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun sameMillisecondAndReversedClockKeepActualTapTimeAndIdempotentRetries() = runBlocking<Unit> {
        memory().useDb { database ->
            val repository = WorkoutRepository(database)
            val tap = Instant.parse("2026-12-31T23:59:59.999Z").toEpochMilli()
            val keys = mutableListOf<Long>()
            for ((index, time) in listOf(tap, tap, tap - 3_600_000).withIndex()) {
                val draft = entered("attempt $index").copy(
                    performedDate = if (index == 1) Instant.ofEpochMilli(time).atZone(ZoneId.of("UTC")).toLocalDate() else null,
                )
                val workout = draft.sessionAt(time)
                val slot = repository.writeDraft(repository.readDraft().token, draft)
                val saved = repository.commitWorkout(workout, slot, draft)
                assertEquals(saved, repository.commitWorkout(workout, slot, draft))
                assertEquals(time, saved.workout.savedAt)
                assertEquals(time, saved.workout.performedAt)
                assertFalse(isBackdatedWorkout(saved.workout.savedAt, saved.workout.performedAt))
                keys += saved.workout.id
            }
            assertEquals(listOf(tap, tap + 1, tap + 2), keys)
            assertEquals(listOf(tap + 1, tap, tap + 2), repository.loadWorkouts().map { it.id })
        }
    }

    @Test
    fun sessionKeyOverflowEvenOnDeletedHistoryDoesNotChangeTheEditor() = runBlocking<Unit> {
        memory().useDb { database ->
            val repository = WorkoutRepository(database)
            val first = entered("first")
            val saved = repository.commitWorkout(first.sessionAt(1), repository.readDraft().token, first)
            database.openHelper.writableDatabase.execSQL(
                "UPDATE workout SET session_key=9223372036854775807, deleted_at=2 WHERE status='done'",
            )
            val draft = entered("second")
            val token = repository.writeDraft(saved.token, draft)
            val result = runCatching { repository.commitWorkout(draft.sessionAt(3), token, draft) }
            assertTrue(result.exceptionOrNull() is ArithmeticException)
            assertEquals(StoredDraft(token, draft), repository.readDraft())
            assertTrue(repository.loadWorkouts().isEmpty())
        }
    }

    @Test
    fun exhaustedRevisionFailsEveryTransitionWithoutLosingTheDraft() = runBlocking<Unit> {
        memory().useDb { database ->
            val repository = WorkoutRepository(database)
            val draft = entered("keep")
            repository.writeDraft(repository.readDraft().token, draft)
            val db = database.openHelper.writableDatabase
            db.execSQL("UPDATE workout SET revision=9223372036854775807 WHERE draft_slot=1")
            val before = repository.readDraft()
            assertEquals(Long.MAX_VALUE, before.revision)
            assertTrue(runCatching { repository.writeDraft(before.token, entered("edit")) }.isFailure)
            assertTrue(runCatching { repository.writeDraft(before.token, null) }.isFailure)
            assertTrue(runCatching { repository.commitWorkout(draft.sessionAt(1), before.token, draft) }.isFailure)
            assertEquals(before, repository.readDraft())
            assertTrue(repository.loadWorkouts().isEmpty())
        }
    }

    @Test
    fun missingSlotIsAnIntegrityFailureAndCannotRestartTheRevision() = runBlocking<Unit> {
        memory().useDb { database ->
            val repository = WorkoutRepository(database)
            val token = repository.readDraft().token
            val db = database.openHelper.writableDatabase
            db.execSQL("DELETE FROM workout WHERE draft_slot=1")
            assertTrue(runCatching { repository.readDraft() }.isFailure)
            assertTrue(runCatching { repository.writeDraft(token, entered("lost slot")) }.isFailure)
            db.query("SELECT id FROM workout").use { assertEquals(0, it.count) }
        }
    }

    @Test
    fun editAboveTheRestoreBudgetKeepsThePreviouslyReadableDraft() = runBlocking<Unit> {
        memory().useDb { database ->
            val repository = WorkoutRepository(database)
            val original = entered("last readable draft")
            val token = repository.writeDraft(repository.readDraft().token, original)
            val oversized = original.copy(notes = "測".repeat(1_400_000))
            assertTrue(runCatching { repository.writeDraft(token, oversized) }.isFailure)
            assertEquals(StoredDraft(token, original), repository.readDraft())
        }
    }

    @Test
    fun trailingContentBlocksBothUpgradeRestoreAndRetryWithoutDiscardingBytes() = runBlocking<Unit> {
        val original = entered("A\u0000B")
        val payload = WorkoutDraftJson.encode(original)
        for (suffix in listOf(" \t\r\n", "{}", "\u0000")) {
            val name = "draft-boundary-" + UUID.randomUUID()
            try {
                seedDraft(name, payload + suffix)
                open(name).useDb { database ->
                    val repository = WorkoutRepository(database)
                    val stored = repository.readDraft()
                    if (suffix.isBlank()) {
                        assertEquals(original, stored.draft)
                    } else {
                        assertTrue(stored.blocked)
                        assertEquals(stored, repository.readDraft(retryBlocked = true))
                        database.openHelper.readableDatabase.query(
                            "SELECT payload FROM legacy_unreadable WHERE source='workout_draft' AND part=0",
                        ).use {
                            assertTrue(it.moveToFirst())
                            assertEquals(payload + suffix, it.getBlob(0).decodeToString())
                        }
                    }
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }

    private fun WorkoutDatabase.enteredIds(): List<String> = openHelper.readableDatabase.query(
        "SELECT s.id FROM workout_exercise e JOIN set_entry s ON s.workout_exercise_id = e.id " +
            "WHERE s.raw_load <> '' ORDER BY e.position, s.position",
    ).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0)) } }

    private fun entered(notes: String) = WorkoutDraft(
        notes, listOf(DraftExercise(1, "Squat", listOf(DraftSet("95", "8")))),
    )

    private fun WorkoutDraft.sessionAt(tap: Long) = WorkoutSession(
        tap, tap, notes, (validateForSave() as DraftValidation.Ready).exercises,
        localDate = Instant.ofEpochMilli(tap).atZone(ZoneId.of("UTC")).toLocalDate(), zoneId = "UTC",
    )

    private fun seedDraft(name: String, payload: String?) {
        context.openOrCreateDatabase(name, 0, null).use { db ->
            db.createHistoryTable()
            db.execSQL(
                "CREATE TABLE workout_draft (id INTEGER NOT NULL PRIMARY KEY, revision INTEGER NOT NULL, payload_json TEXT)",
            )
            db.execSQL("INSERT INTO workout_draft VALUES (1, 17, ?)", arrayOf(payload))
            db.version = 2
        }
    }

    private fun SQLiteDatabase.createHistoryTable() {
        execSQL(
            "CREATE TABLE workout_sessions (id INTEGER NOT NULL PRIMARY KEY, " +
                "performed_at INTEGER NOT NULL, notes TEXT NOT NULL, exercises_json TEXT NOT NULL)",
        )
    }

    private inline fun <T> WorkoutDatabase.useDb(block: (WorkoutDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }

    private fun memory() = Room.inMemoryDatabaseBuilder(context, WorkoutDatabase::class.java)
        .addCallback(WorkoutDatabase.INITIALIZE)
        .build()

    private fun open(name: String) = Room.databaseBuilder(context, WorkoutDatabase::class.java, name)
        .addCallback(WorkoutDatabase.INITIALIZE)
        .addMigrations(WorkoutDatabase.MIGRATION_4_5, WorkoutDatabase.MIGRATION_1_2, WorkoutDatabase.MIGRATION_2_3, isolatedMigration(context, name))
        .build()
}
