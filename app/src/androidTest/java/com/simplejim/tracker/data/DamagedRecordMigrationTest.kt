package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.WorkoutDraft
import com.simplejim.tracker.WorkoutDraftJson
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.SetKey
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DamagedRecordMigrationTest {
    private val at = 1700000000000L
    private val squat = """{"name":"Squat","sets":[{"weight":102.0625,"reps":5}]}"""
    private val draft = WorkoutDraft("unfinished", listOf(DraftExercise(2, "Row", listOf(DraftSet("102.", "", "a")))))

    @Test fun flippedCardioIdUsesTheRowEvenWhenThePrimaryKeyIndexDisagrees() = flippedCardioId(collision = false)

    @Test fun flippedCardioIdMatchingAnotherRowKeepsBothOutsideHistory() = flippedCardioId(collision = true)

    private fun flippedCardioId(collision: Boolean) {
        val extra = if (collision) """<set name="sun-2"><string>excluded</string></set>""" else ""
        val reviews = """<map><set name="good"><string>confirmed</string></set>
            <set name="run-2"><string>all_out</string></set>$extra</map>"""
        checkUpgrade(
            runWarning = true,
            historyWarning = collision,
            insert = {
                sql("INSERT INTO cardio_entries VALUES('run-2',?,'OUTDOOR_RUN',600,1000,'MILE',NULL,NULL,NULL)", at)
                if (collision) run("sun-2")
                prefs.resolve("run_reviews.xml").writeText(reviews)
                flipRowBit("cardio_entries", "run-2", 1)
                // A normal SQL update would also change the index and hide the bug.
                assertEquals("sun-2", v3Value("SELECT id FROM cardio_entries NOT INDEXED WHERE rowid=2"))
                val index = "sqlite_autoindex_cardio_entries_1"
                assertEquals("run-2", v3Value("SELECT id FROM cardio_entries INDEXED BY $index WHERE id='run-2'"))
            },
        ) { db ->
            checkRecovery(db, "prefs_run_reviews", reviews.encodeToByteArray())
            assertNull(db.cardioDao().entry("run-2"))
            if (collision) {
                assertEquals("good", db.cardioDao().entries().single().id)
                db.openHelper.readableDatabase.query(
                    """SELECT original_key, payload FROM legacy_unreadable
                       WHERE source='cardio_entries' AND cardio_id IS NULL AND resolved_at IS NULL
                       ORDER BY original_key""",
                ).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("rowid:2", it.getString(0))
                    assertEquals("sun-2${at}OUTDOOR_RUN6001000MILE", it.getBlob(1).decodeToString().substringAfter('\n'))
                    assertTrue(it.moveToNext())
                    assertEquals("rowid:3", it.getString(0))
                    assertEquals("sun-2${at}OUTDOOR_RUN15005000KILOMETER", it.getBlob(1).decodeToString().substringAfter('\n'))
                    assertFalse(it.moveToNext())
                }
            } else {
                val run = CardioEntry("sun-2", at, "OUTDOOR_RUN", 600, 1000, "MILE")
                val zone = ZoneId.systemDefault()
                assertEquals(run.copy(localDate = run.day(zone), zoneId = zone.id), db.cardioDao().entry("sun-2"))
                assertEquals(2, db.cardioDao().entries().size)
            }
        }
    }

    @Test fun flippedExerciseByteKeepsTheRestOfHistoryReadable() {
        val json = "[$squat]".replace("Squat", "Lunge")
        checkUpgrade(
            insert = {
                session(2, json)
                flipRowBit("workout_sessions", "Lunge", 0x80)
            },
        ) { db ->
            val damaged = WorkoutRepository(db).loadWorkouts().single { it.id == 2L }
            assertTrue(damaged.hasUnreadableDetails)
            checkRecovery(db, "workout_sessions", flippedBytes(json, "Lunge"))
        }
    }

    @Test fun flippedDraftByteProtectsTheDraftAndLeavesHistoryReadable() {
        checkUpgrade(
            blockedDraft = true,
            historyWarning = false,
            insert = { flipRowBit("workout_draft", "unfinished", 0x80) },
        ) { db ->
            checkRecovery(db, "workout_draft", flippedBytes(WorkoutDraftJson.encode(draft), "unfinished"))
        }
    }

    private fun flippedBytes(json: String, marker: String) = json.encodeToByteArray().apply {
        val index = json.indexOf(marker)
        this[index] = (this[index].toInt() xor 0x80).toByte()
    }

    private fun checkRecovery(db: WorkoutDatabase, source: String, expected: ByteArray) {
        db.openHelper.readableDatabase.query(
            "SELECT payload FROM legacy_unreadable WHERE source=? AND resolved_at IS NULL",
            arrayOf(source),
        ).use {
            assertTrue(it.moveToFirst())
            assertArrayEquals(expected, it.getBlob(0))
            assertFalse(it.moveToNext())
        }
    }

    @Test fun invalidCardioIdKeepsTheOriginalOutsideHistory() = damagedCardio("id")
    @Test fun invalidCardioKindKeepsTheOriginalOutsideHistory() = damagedCardio("kind")
    @Test fun invalidDistanceUnitKeepsTheReadableHeader() = damagedCardio("distance_unit")

    private fun damagedCardio(column: String) {
        fun bytes(field: String, value: String) = value.encodeToByteArray().also {
            if (field == column) it[1] = 0xff.toByte()
        }
        val id = bytes("id", "bad")
        val kind = bytes("kind", "OUTDOOR_RUN")
        val unit = bytes("distance_unit", "MILE")
        val header = "id:text:3,recorded_at:integer:13,kind:text:11,duration_seconds:integer:3," +
            "distance_thousandths:integer:4,distance_unit:text:4,incline_thousandths:null:0," +
            "floor_thousandths:null:0,level_thousandths:null:0\n"
        val expected = header.encodeToByteArray() + id + at.toString().encodeToByteArray() +
            kind + "6001000".encodeToByteArray() + unit
        checkUpgrade(
            insert = {
                sql(
                    """INSERT INTO cardio_entries VALUES(
                       CAST(? AS TEXT),?,CAST(? AS TEXT),600,1000,CAST(? AS TEXT),NULL,NULL,NULL)""",
                    id, at, kind, unit,
                )
            },
        ) { db ->
            val entries = db.cardioDao().entries()
            if (column == "distance_unit") {
                val bad = entries.single { it.id == "bad" }
                assertTrue(bad.detailsIncomplete)
                assertNull(bad.distanceUnit)
                assertEquals("OUTDOOR_RUN", bad.kind)
                assertEquals(600L, bad.durationSeconds)
                assertEquals(1000L, bad.distanceThousandths)
            }
            assertEquals(if (column == "distance_unit") 2 else 1, entries.size)
            db.openHelper.readableDatabase.query(
                """SELECT u.payload, c.entry_key FROM legacy_unreadable u LEFT JOIN cardio_entry c ON c.id=u.cardio_id
                   WHERE u.source='cardio_entries' AND u.original_key='rowid:2' AND u.resolved_at IS NULL""",
            ).use {
                assertTrue(it.moveToFirst())
                assertArrayEquals(expected, it.getBlob(0))
                assertEquals(if (column == "distance_unit") "bad" else null, it.getString(1))
                assertFalse(it.moveToNext())
            }
        }
    }

    @Test fun blankNormalizedNamePreservesOtherExercisesInTheSameWorkout() {
        val bad = squat.replace("Squat", "\u0085")
        damagedWorkout("[$bad,$squat]".encodeToByteArray(), readableSibling = true)
    }

    @Test fun blobInsteadOfExerciseTextIsPreservedEvenWhenBytesLookLikeJson() {
        damagedWorkout("[$squat]".encodeToByteArray(), blob = true)
    }

    @Test fun invalidUtf8InsideExerciseJsonCannotInventAnExerciseName() {
        val raw = "[$squat]".encodeToByteArray()
        raw[raw.indexOf('S'.code.toByte())] = 0xff.toByte()
        damagedWorkout(raw)
    }

    @Test fun malformedAndBinaryNotesNeverHideGoodSetsOrReplaceValidUnicode() {
        val invalid = byteArrayOf(0x4E, 0xFF.toByte())
        val binary = "notes".encodeToByteArray()
        val valid = "Valid \uFFFD and 🏋"
        checkUpgrade(
            insert = {
                sql("INSERT INTO workout_sessions VALUES(2,?,CAST(? AS TEXT),?)", at, invalid, "[$squat]")
                sql("INSERT INTO workout_sessions VALUES(3,?,?,?)", at, binary, "[$squat]")
                sql("INSERT INTO workout_sessions VALUES(4,?,?,?)", at, valid, "[$squat]")
            },
        ) { db ->
            val saved = WorkoutRepository(db).loadWorkouts()
            assertEquals(listOf(valid, "", "", ""), saved.map { it.notes })
            assertTrue(saved.all { !it.hasUnreadableDetails && it.exercises.single().name == "Squat" })
            db.openHelper.readableDatabase.query(
                "SELECT payload FROM legacy_unreadable WHERE source='workout_notes' ORDER BY original_key",
            ).use {
                assertTrue(it.moveToNext())
                assertArrayEquals(invalid, it.getBlob(0))
                assertTrue(it.moveToNext())
                assertArrayEquals(binary, it.getBlob(0))
                assertFalse(it.moveToNext())
            }
        }
    }

    @Test fun damagedDraftBytesRemainBlockedAndUnchangedOnRetry() = runBlocking<Unit> {
        val original = WorkoutDraftJson.encode(draft).encodeToByteArray()
        val malformed = original.copyOf().apply { this[indexOf('u'.code.toByte())] = 0xff.toByte() }
        for ((value, bytes) in listOf("?" to original, "CAST(? AS TEXT)" to malformed)) {
            ReviewFixture().use { f ->
                f.session(1, "[$squat]")
                f.sql("INSERT INTO workout_draft VALUES(1,17,$value)", bytes)
                repeat(2) {
                    val db = f.open()
                    val repo = WorkoutRepository(db)
                    assertEquals(1L, repo.loadWorkouts().single().id)
                    val blocked = repo.readDraft()
                    assertTrue(blocked.blocked)
                    assertEquals(17L, blocked.revision)
                    assertEquals(blocked, repo.readDraft(retryBlocked = true))
                    db.openHelper.readableDatabase.query(
                        "SELECT payload FROM legacy_unreadable WHERE source='workout_draft' AND resolved_at IS NULL",
                    ).use {
                        assertTrue(it.moveToFirst())
                        assertArrayEquals(bytes, it.getBlob(0))
                    }
                }
            }
        }
    }

    private fun damagedWorkout(raw: ByteArray, blob: Boolean = false, readableSibling: Boolean = false) {
        val value = if (blob) "?" else "CAST(? AS TEXT)"
        checkUpgrade(
            insert = { sql("INSERT INTO workout_sessions VALUES(2,?,'kept note',$value)", at, raw) },
        ) { db ->
            val history = WorkoutRepository(db).loadWorkouts()
            assertEquals(2, history.size)
            val bad = history.single { it.id == 2L }
            assertEquals("kept note", bad.notes)
            assertTrue(bad.hasUnreadableDetails)
            assertEquals(if (readableSibling) listOf("Squat") else emptyList(), bad.exercises.map { it.name })
            db.openHelper.readableDatabase.query(
                """SELECT u.payload FROM legacy_unreadable u JOIN workout w ON w.id=u.workout_id
                   WHERE u.source='workout_sessions' AND u.original_key='2' AND u.resolved_at IS NULL
                   AND w.session_key=2""",
            ).use {
                assertTrue(it.moveToFirst())
                assertArrayEquals(raw, it.getBlob(0))
                assertFalse(it.moveToNext())
            }
        }
    }

    private fun checkUpgrade(
        historyWarning: Boolean = true,
        runWarning: Boolean = false,
        blockedDraft: Boolean = false,
        expectedRevision: Long = 17L,
        insert: ReviewFixture.() -> Unit,
        checkDamage: suspend (WorkoutDatabase) -> Unit,
    ) = runBlocking<Unit> {
        ReviewFixture().use { f ->
            f.session(1, "[$squat]")
            f.run("good")
            f.sql("INSERT INTO workout_draft VALUES(1,17,?)", WorkoutDraftJson.encode(draft))
            f.preference("set_reviews") { putString("1/0/0/$at/${102.0625.toBits()}/5/Squat", "tested") }
            f.preference("run_reviews") { putStringSet("good", setOf("confirmed")) }
            f.insert()
            repeat(2) {
                val db = f.open()
                val repo = WorkoutRepository(db)
                val history = repo.loadWorkouts()
                val good = history.single { it.id == 1L }
                assertFalse(good.hasUnreadableDetails)
                assertEquals(at, good.performedAt)
                val lift = good.exercises.single()
                assertEquals("Squat", lift.name)
                assertEquals(WorkoutSet(102.0625, 5), lift.sets.single().copy(setId = null))
                val run = CardioEntry("good", at, "OUTDOOR_RUN", 1500, 5000, "KILOMETER")
                val zone = ZoneId.systemDefault()
                assertEquals(run.copy(localDate = run.day(zone), zoneId = zone.id), db.cardioDao().entry("good"))
                val reviews = ReviewStore(db).read()
                assertEquals(historyWarning, reviews.historyWarning)
                assertEquals(runWarning, reviews.runWarning)
                assertFalse(reviews.setWarning)
                assertEquals(mapOf(SetKey(1, 0, 0) to Confirmation(true, true)), reviews.confirmations(history))
                assertEquals(mapOf("good" to RunReview(confirmed = true)), reviews.runs)
                val restored = repo.readDraft()
                assertEquals(expectedRevision, restored.revision)
                assertEquals(blockedDraft, restored.blocked)
                if (blockedDraft) {
                    assertNull(restored.draft)
                    assertEquals(restored, repo.readDraft(retryBlocked = true))
                } else {
                    assertEquals(draft, restored.draft)
                }
                checkDamage(db)
                db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            }
        }
    }

    @Test fun negativeRevisionKeepsTheDraftEditable() = damagedRevision(-1L)
    @Test fun exhaustedLegacyRevisionKeepsTheDraftEditable() = damagedRevision(Long.MAX_VALUE)
    @Test fun binaryRevisionKeepsTheDraftEditable() = damagedRevision(byteArrayOf(0, 0xFF.toByte(), 17))

    private fun damagedRevision(value: Any) {
        val original = if (value is ByteArray) value else value.toString().encodeToByteArray()
        var previous: DraftToken? = null
        checkUpgrade(
            expectedRevision = 0L,
            insert = { sql("UPDATE workout_draft SET revision=? WHERE id=1", value) },
        ) { db ->
            val repo = WorkoutRepository(db)
            val token = repo.readDraft().token
            if (previous != null) {
                assertEquals(previous, token)
                val edited = draft.copy(notes = "continued")
                assertEquals(1L, repo.writeDraft(token, edited).revision)
                assertEquals(edited, repo.readDraft().draft)
            }
            previous = token
            db.openHelper.readableDatabase.query(
                """SELECT payload FROM legacy_unreadable WHERE source='workout_draft_revision'
                   AND original_key='1' AND resolved_at IS NULL""",
            ).use {
                assertTrue(it.moveToFirst())
                assertArrayEquals(original, it.getBlob(0))
                assertFalse(it.moveToNext())
            }
        }
    }

    @Test fun unpairedSurrogateEscapesInExerciseNamesKeepReadableSiblings() {
        for (escape in listOf("\\ud83d", "\\ude00")) {
            val bad = squat.replace("Squat", "$escape press")
            damagedWorkout("[$bad,$squat]".encodeToByteArray(), readableSibling = true)
        }
    }

    @Test fun pairedSurrogateEscapesKeepTheFullExerciseName() {
        val valid = squat.replace("Squat", "\\ud83d\\ude00 press")
        checkUpgrade(historyWarning = false, insert = { session(2, "[$valid]") }) { db ->
            val saved = WorkoutRepository(db).loadWorkouts().single { it.id == 2L }
            assertFalse(saved.hasUnreadableDetails)
            assertEquals("😀 press", saved.exercises.single().name)
        }
    }

    @Test fun unpairedSurrogateEscapesInDraftNotesStayBlockedAndUnchangedOnRetry() {
        for (escape in listOf("\\ud83d", "\\ude00")) {
            val raw = WorkoutDraftJson.encode(draft).replace("unfinished", "$escape notes")
            checkUpgrade(
                blockedDraft = true,
                historyWarning = false,
                insert = { sql("UPDATE workout_draft SET payload_json=? WHERE id=1", raw) },
            ) { db ->
                db.openHelper.readableDatabase.query(
                    """SELECT payload FROM legacy_unreadable WHERE source='workout_draft'
                       AND original_key='1' AND resolved_at IS NULL""",
                ).use {
                    assertTrue(it.moveToFirst())
                    assertArrayEquals(raw.encodeToByteArray(), it.getBlob(0))
                    assertFalse(it.moveToNext())
                }
            }
        }
    }

    @Test fun fractionalCountersAndTimesCannotSilentlyBecomeIntegers() {
        val fraction = 1.0000000000000002
        checkUpgrade(
            expectedRevision = 0L,
            insert = {
                sql("UPDATE workout_draft SET revision=? WHERE id=1", fraction)
                sql("INSERT INTO workout_sessions VALUES(2,?,'note',?)", fraction, "[$squat]")
            },
        ) { db ->
            assertEquals(1L, WorkoutRepository(db).loadWorkouts().single().id)
            val original = fraction.toString().encodeToByteArray()
            checkRecovery(db, "workout_draft_revision", original)
            checkRecovery(db, "workout_performed_at", original)
        }
    }

    @Test fun blobTimeKeepsAllOriginalFieldsOutsideHistory() {
        val time = byteArrayOf(0, 0xFF.toByte(), 42)
        val notes = "original note"
        val exercises = "[$squat]"
        checkUpgrade(
            insert = { sql("INSERT INTO workout_sessions VALUES(2,?,?,?)", time, notes, exercises) },
        ) { db ->
            assertEquals(1L, WorkoutRepository(db).loadWorkouts().single().id)
            val expected = mutableMapOf(
                "workout_performed_at" to time,
                "workout_notes" to notes.encodeToByteArray(),
                "workout_sessions" to exercises.encodeToByteArray(),
            )
            db.openHelper.readableDatabase.query(
                """SELECT source,payload FROM legacy_unreadable WHERE original_key='2'
                   AND workout_id IS NULL AND resolved_at IS NULL""",
            ).use {
                while (it.moveToNext()) {
                    val bytes = checkNotNull(expected.remove(it.getString(0)))
                    assertArrayEquals(bytes, it.getBlob(1))
                }
            }
            assertTrue(expected.isEmpty())
        }
    }
}
