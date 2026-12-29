package com.simplejim.tracker.data

import com.simplejim.tracker.cardio.CardioEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class CardioMappingTest {
    @Test
    fun measurementsAndMissingValuesSurviveBothDirections() {
        val treadmill = CardioEntry("t", 101, "TREADMILL", 1575, 2500, "MILE", -1000)
        val stairs = CardioEntry("s", 102, "STAIRS", 930, floorThousandths = 70500, levelThousandths = 7000)
        val treadmillRow = CardioEntryEntity(
            "t", 101, "TREADMILL", 1575, distanceThousandths = 2500, distanceUnit = "MILE", inclineThousandths = -1000,
        )
        val stairsRow = CardioEntryEntity(
            "s", 102, "STAIRS", 930, floorThousandths = 70500, levelThousandths = 7000,
        )
        assertEquals(treadmillRow, treadmill.toEntity())
        assertEquals(treadmill, treadmillRow.toDomainModel())
        assertEquals(stairsRow, stairs.toEntity())
        assertEquals(stairs, stairsRow.toDomainModel())
    }
}
