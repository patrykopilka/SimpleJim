package com.simplejim.tracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.canChart
import com.simplejim.tracker.scoring.RunningHistory
import com.simplejim.tracker.ui.cardioDetails
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DamagedCardioMigrationTest {
    @Test fun historyWarningsChartAndRunningEligibilityAreSeparate() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            fun row(id: String, fields: String) = f.sql(
                "INSERT INTO cardio_entries VALUES(?,1700000000000,$fields,NULL)", id,
            )
            row("downhill", "'TREADMILL',1500,5000,'KILOMETER',-1000,NULL")
            row("level", "'TREADMILL',1500,5000,'KILOMETER',NULL,NULL")
            row("long", "'OUTDOOR_WALK',3600000000,5000,'KILOMETER',NULL,NULL")
            row("stairs", "'STAIRS',900,NULL,NULL,NULL,100000")
            row("missing", "'STAIRS',900,NULL,NULL,NULL,NULL")
            row("duration", "'OUTDOOR_RUN',0,5000,'KILOMETER',NULL,NULL")
            row("unit", "'OUTDOOR_RUN',1500,5000,'INVALID',NULL,NULL")
            row("unknown", "'HOVER',1500,5000,'KILOMETER',NULL,NULL")
            row("overflow", "'OUTDOOR_RUN',9223372036854775807,1,'KILOMETER',NULL,NULL")
            row("grade", "'TREADMILL',1500,5000,'KILOMETER','broken',NULL")
            val db = f.open()
            val entries = db.cardioDao().entries().associateBy { it.id }
            assertEquals(10, entries.size)
            val damaged = setOf("missing", "duration", "unit", "unknown", "overflow", "grade")
            assertEquals(damaged, entries.filterValues { it.detailsIncomplete }.keys)
            for ((id, entry) in entries) {
                val kind = CardioKind.entries.firstOrNull { it.name == entry.kind }
                val display = cardioDetails(entry, kind)
                if (id in damaged) {
                    assertNull(display)
                    assertFalse(CardioKind.entries.any { entry.canChart(it) })
                } else {
                    assertNotNull(display)
                }
            }
            assertEquals(-1000L, entries.getValue("downhill").inclineThousandths)
            assertTrue(entries.getValue("downhill").canChart(CardioKind.TREADMILL))
            assertFalse(entries.getValue("long").canChart(CardioKind.OUTDOOR_WALK))
            val history = RunningHistory(entries.values.toList(), null, Instant.ofEpochMilli(1700000010000), ZoneId.of("UTC"))
            assertEquals(listOf("level"), history.runs.map { it.entry.id })
            assertTrue(ReviewStore(db).read().historyWarning)
            db.openHelper.readableDatabase.query(
                "SELECT count(DISTINCT cardio_id) FROM legacy_unreadable WHERE source='cardio_entries'",
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals(6, it.getInt(0))
            }
            assertEquals(entries, f.open().cardioDao().entries().associateBy { it.id })
        }
    }

    @Test fun oversizedIdentifierAndBadTimestampNeverBecomeRuns() = runBlocking<Unit> {
        ReviewFixture().use { f ->
            val large = "x🚲".repeat(500_000)
            val insert = "INSERT INTO cardio_entries VALUES(?,?,'OUTDOOR_RUN',1500,5000,'MILE',NULL,NULL,NULL)"
            f.sql(insert, large, 1700000000000L)
            f.sql(insert, "invalid timestamp", "unknown")
            f.run("valid")
            val db = f.open()
            assertEquals("valid", db.cardioDao().entries().single().id)
            assertTrue(ReviewStore(db).read().historyWarning)
            val bytes = ByteArrayOutputStream()
            db.openHelper.readableDatabase.query(
                """SELECT part, payload, cardio_id FROM legacy_unreadable
                   WHERE source='cardio_entries' AND original_key='rowid:1' ORDER BY part""",
            ).use { rows ->
                var part = 0
                while (rows.moveToNext()) {
                    assertEquals(part++, rows.getInt(0))
                    val data = rows.getBlob(1)
                    assertTrue(data.size <= 512 * 1024)
                    assertNull(rows.getString(2))
                    bytes.write(data)
                }
                assertTrue(part > 1)
            }
            val archive = bytes.toString("UTF-8")
            assertTrue(archive.startsWith("id:text:2500000,recorded_at:integer:13,"))
            assertTrue(archive.substringAfter('\n') == large + "1700000000000OUTDOOR_RUN15005000MILE")
        }
    }
}
