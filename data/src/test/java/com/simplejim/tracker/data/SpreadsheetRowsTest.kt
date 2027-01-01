package com.simplejim.tracker.data

import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpreadsheetRowsTest {
    @get:Rule val temporary = TemporaryFolder()
    private val at = Instant.parse("2026-11-10T03:59:58Z").toEpochMilli()
    private val day = LocalDate.of(2026, 11, 9)
    private val zone = "America/Toronto"

    private fun files(rows: SpreadsheetRows) = runBlocking {
        val result = rows.write(temporary.newFolder())
        assertEquals(listOf("sets.csv", "cardio.csv", "bodyweight.csv"), result.map { it.name })
        result.associate { file ->
            val content = file.readText()
            assertTrue(content.startsWith("\uFEFF"))
            assertTrue(content.endsWith("\r\n"))
            file.name to content.substringAfter("\r\n").removeSuffix("\r\n")
        }
    }

    @Test fun emptySnapshotHasOnlyHeaders() {
        val data = SpreadsheetRows(emptyList(), emptyList(), null, null)
        assertEquals(SpreadsheetResult("test", 0, 0, 0, 0, 0, false), data.result("test"))
        assertTrue(files(data).values.all { it.isEmpty() })
    }

    @Test fun recordedExerciseNamesExactWeightsAndBackdatesSurvive() {
        val name = "Żuraw, \"left\"\r\n右"
        val press = WorkoutExercise(name, listOf(WorkoutSet(102.0625, 3), WorkoutSet(0.0, 8)))
        val workout = WorkoutSession(7, at, "private", listOf(press, press), savedAt = at,
            localDate = day, zoneId = zone, hasUnreadableDetails = true)
        val older = workout.copy(id = 8, savedAt = at + 86400000, exercises = listOf(
            WorkoutExercise("Squat", listOf(WorkoutSet(1e-5, 9), WorkoutSet(-0.0, 2))),
        ), hasUnreadableDetails = false)
        val data = SpreadsheetRows(listOf(workout, older), emptyList(), null, null)
        val csv = files(data).getValue("sets.csv")
        assertEquals(SpreadsheetResult("x", 6, 0, 0, 1, 0, false), data.result("x"))
        assertTrue(csv.startsWith("w7,2026-11-09,22:59:58,America/Toronto,1,\"Żuraw, \"\"left\"\"\r\n右\",1,102.0625,lb,3,true"))
        assertTrue(csv.contains(",2,\"Żuraw, \"\"left\"\"\r\n右\",2,0,lb,8,true"))
        assertTrue(csv.contains("w8,2026-11-09,,America/Toronto,1,Squat,1,0.00001,lb,9,false"))
        assertTrue(csv.endsWith(",2,-0.0,lb,2,false"))
        assertFalse(csv.contains("private"))
    }

    @Test fun preserveAllActivityTypesAndDistinguishMissingValuesFromZero() {
        val run = CardioEntry("r", at, "OUTDOOR_RUN", 1411, 5000, "KILOMETER", localDate = day, zoneId = zone)
        val data = SpreadsheetRows(emptyList(), listOf(
            run, run.copy(kind = "OUTDOOR_WALK", distanceUnit = "MILE", distanceThousandths = 1002, hasTime = false),
            run.copy(kind = "TREADMILL", inclineThousandths = -1001),
            run.copy(kind = "STAIRS", distanceThousandths = null, distanceUnit = null,
                floorThousandths = 81234, levelThousandths = 0),
            run.copy(detailsIncomplete = true, distanceThousandths = 20),
        ), null, null)
        val csv = files(data).getValue("cardio.csv").split("\r\n")
        assertEquals(SpreadsheetResult("x", 0, 5, 0, 0, 1, false), data.result("x"))
        assertTrue(csv.all { it.split(',').size == 13 })
        assertEquals("2026-11-09,22:59:58,America/Toronto,Outdoor run,1411,s,5,km,,,,,false", csv[0])
        assertEquals("2026-11-09,,America/Toronto,Outdoor walk,1411,s,1.002,mi,,,,,false", csv[1])
        assertTrue(csv[2].endsWith(",Treadmill,1411,s,5,km,-1.001,%,,,false"))
        assertTrue(csv[3].endsWith(",Stair machine,1411,s,,,,,81.234,0,false"))
        assertTrue(csv[4].endsWith(",Outdoor run,,,,,,,,,true"))
    }

    @Test fun profileUsesExplicitUnitWithoutInventingAMeasurementDate() {
        for (unit in listOf("kg", "lb")) {
            val rows = SpreadsheetRows(emptyList(), emptyList(), "73,500", unit)
            assertEquals("current_profile,,73.500,$unit", files(rows)["bodyweight.csv"])
            assertFalse(rows.result("x").invalidWeight)
        }
        for ((weight, unit) in listOf("100" to null, "100" to "oz", null to "lb", "bad" to "kg")) {
            val rows = SpreadsheetRows(emptyList(), emptyList(), weight, unit)
            assertEquals("", files(rows)["bodyweight.csv"])
            assertTrue(rows.result("x").invalidWeight)
        }
    }

    @Test fun formulaLikeTextStaysLiteralEvenAfterWhitespaceAndControlCharacters() {
        for (name in listOf("=1+1", "+5", "-1", " @test", "\uFEFF＋9", "\u0001-2")) {
            assertEquals("'$name", csvText(name))
        }
        assertEquals("\"'\r\n=SUM(1,2)\"", csvText("\r\n=SUM(1,2)"))
        assertEquals("\"A,\"\"B\"\"\"", csvText("A,\"B\""))
        assertEquals("\"'\t=SUM(A1)\"", csvText("\t=SUM(A1)"))
        assertEquals("\"Row;=1+1\"", csvText("Row;=1+1"))
        assertEquals("\"Row\t@name\"", csvText("Row\t@name"))
        assertEquals("Pull Ups", csvText("Pull Ups"))
    }
}
