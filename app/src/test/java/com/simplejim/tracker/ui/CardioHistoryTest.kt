package com.simplejim.tracker.ui

import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardioHistoryTest {
    private val run = CardioEntryEntity("a", 10, "OUTDOOR_RUN", 1692, 4200, "KILOMETER")
    private val stairs = CardioEntryEntity("b", 11, "STAIRS", 930, floorThousandths = 70500)

    @Test
    fun zeroDistanceDoesNotBreakPaceForOtherRows() {
        assertNull(cardioDetails(run.copy(distanceThousandths = 0), CardioKind.OUTDOOR_RUN))
        assertEquals("4.2 km · 6:43/km average", cardioDetails(run, CardioKind.OUTDOOR_RUN))
    }

    @Test
    fun unknownOrOverflowingValuesHaveNoDerivedMetrics() {
        assertNull(cardioDetails(run, null))
        assertNull(cardioDetails(run.copy(distanceUnit = "unknown"), CardioKind.OUTDOOR_RUN))
        assertNull(cardioDetails(run.copy(durationSeconds = Long.MAX_VALUE, distanceThousandths = 1), CardioKind.OUTDOOR_RUN))
        assertNull(cardioDetails(stairs.copy(floorThousandths = -1), CardioKind.STAIRS))
    }

    @Test
    fun zeroDurationDoesNotBreakFloorsPerMinuteForOtherRows() {
        assertNull(cardioDetails(stairs.copy(durationSeconds = 0), CardioKind.STAIRS))
        assertEquals("70.5 floors · 4.5 floors/min average", cardioDetails(stairs, CardioKind.STAIRS))
    }
}
