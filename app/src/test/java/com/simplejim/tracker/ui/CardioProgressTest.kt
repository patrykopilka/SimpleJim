package com.simplejim.tracker.ui

import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioProgressTest {
    private val mile = CardioEntryEntity("a", 10, "OUTDOOR_RUN", 480, 1000, "MILE")
    private val km = CardioEntryEntity("b", 20, "OUTDOOR_RUN", 900, 3000, "KILOMETER")
    private val stairs = CardioEntryEntity("c", 15, "STAIRS", 930, floorThousandths = 70500, levelThousandths = 7000)

    @Test fun distanceAndPaceUseLatestSavedUnitAndKeepTheUnroundedObservations() {
        val (distance, pace, duration) = cardioProgressMetrics(
            listOf(km, mile.copy(kind = "TREADMILL"), stairs, mile, km.copy(kind = "OUTDOOR_WALK")),
            CardioKind.OUTDOOR_RUN,
        )
        assertEquals("km", distance.unit)
        assertEquals(1, distance.recordIndex)
        assertEquals(listOf(10L, 20L), distance.points.map { it.timestamp })
        assertEquals(listOf(1.609344, 3.0), distance.points.map { it.value })
        assertEquals("/km", pace.unit)
        assertTrue(pace.lowerIsBetter)
        assertEquals(0, pace.recordIndex)
        assertEquals(480 / 1.609344, pace.points.first().value!!, 1e-8)
        assertEquals("4:58", pace.format(pace.points.first().value!!))
        assertEquals("1 mi · 8:00", pace.points.first().detail)
        assertEquals("15:00", duration.format(duration.points.last().value!!))
        assertFalse(duration.lowerIsBetter)
    }

    @Test fun halfSecondPaceRoundsUpAsInCardioHistory() {
        val entry = km.copy(durationSeconds = 1470, distanceThousandths = 1120)
        val pace = cardioProgressMetrics(listOf(entry), CardioKind.OUTDOOR_RUN)[1]
        assertEquals("21:53/km", pace.display(pace.points.single().value!!))
    }

    @Test fun tiedDatesAreSortedByIdAndWalksAndTreadmillsStaySeparate() {
        val treadmill = mile.copy(id = "z", kind = "TREADMILL", inclineThousandths = -1500)
        val walk = mile.copy(kind = "OUTDOOR_WALK")
        val entries = listOf(treadmill, km.copy(recordedAt = 10, kind = walk.kind), walk.copy(id = "c"))
        val (distance, pace, duration) = cardioProgressMetrics(entries, CardioKind.OUTDOOR_WALK)
        for (metric in listOf(distance, pace, duration)) {
            assertEquals(listOf(ChartWorkout.Cardio("b", 10), ChartWorkout.Cardio("c", 10)), metric.points.map { it.workout })
        }
        assertEquals("mi", distance.unit)
        assertEquals(3.0 / 1.609344, distance.points.first().value!!, 1e-8)
        assertEquals("/mi", pace.unit)
        assertEquals("8:00", pace.format(pace.points.last().value!!))
        val treadmillPace = cardioProgressMetrics(entries, CardioKind.TREADMILL)[1]
        assertEquals("1 mi · 8:00 · -1.5% incline", treadmillPace.points.single().detail)
    }

    @Test fun stairsUseFloorsAndClimbRateWithoutComparingMachineLevels() {
        val (floors, speed, duration) = cardioProgressMetrics(listOf(km, stairs, mile), CardioKind.STAIRS)
        assertEquals(70.5, floors.points.single().value!!, 0.0)
        assertEquals(70.5 * 60 / 930, speed.points.single().value!!, 1e-8)
        assertFalse(speed.lowerIsBetter)
        assertEquals("70.5 floors · Level 7", duration.points.single().detail)
    }

    @Test fun malformedEntriesCanNeitherWinRecordsNorChangeTheUnits() {
        val invalid = listOf(
            km.copy(distanceUnit = "unknown"), km.copy(distanceThousandths = 0),
            km.copy(recordedAt = 0), km.copy(id = ""), km.copy(durationSeconds = 0),
            km.copy(durationSeconds = Long.MAX_VALUE, distanceThousandths = 1),
            stairs.copy(floorThousandths = null), stairs.copy(floorThousandths = -1),
        )
        assertTrue(cardioProgressMetrics(invalid, CardioKind.STAIRS).isEmpty())
        val distance = cardioProgressMetrics(invalid + mile, CardioKind.OUTDOOR_RUN).first()
        assertEquals("mi", distance.unit)
        assertEquals(10L, distance.points.single().timestamp)
    }
}
