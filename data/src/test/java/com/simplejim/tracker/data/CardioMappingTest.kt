package com.simplejim.tracker.data

import com.simplejim.tracker.cardio.CardioEntry
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class CardioMappingTest {
    @Test
    fun measurementsAndMissingValuesSurviveBothDirections() {
        val treadmill = CardioEntry("t", 101, "TREADMILL", 1575, 2500, "MILE", -1000)
        val stairs = CardioEntry("s", 102, "STAIRS", 930, floorThousandths = 70500, levelThousandths = 7000)
        for (entry in listOf(treadmill, stairs)) {
            val stamped = entry.copy(localDate = LocalDate.of(1970, 1, 1), zoneId = "UTC")
            val row = stamped.toEntity()
            assertEquals(stamped.id, row.entryKey)
            assertEquals(stamped.recordedAt, row.recordedAt)
            assertEquals(stamped.kind, row.kind)
            assertEquals(stamped.durationSeconds, row.durationSeconds)
            assertEquals(stamped.distanceThousandths, row.distanceThousandths)
            assertEquals(stamped.distanceUnit, row.distanceUnit)
            assertEquals(stamped.inclineThousandths, row.inclineThousandths)
            assertEquals(stamped.floorThousandths, row.floorThousandths)
            assertEquals(stamped.levelThousandths, row.levelThousandths)
            assertEquals(stamped, row.toDomainModel())
        }
    }

    @Test
    fun canonicalThousandsAndExceptionsHaveIdenticalBits() {
        for (weight in listOf(0.0, -0.0, 0.009, 0.029, 1.005, 102.0625, 102.3333, 1e16, Double.MAX_VALUE)) {
            val (scaled, exact) = loadFields(weight)
            assertEquals(weight.toBits(), storedLoad(scaled, exact).toBits())
        }
        assertEquals(1005L, loadFields(1.005).first)
        assertEquals("102.0625", loadFields(102.0625).second)
    }
}
