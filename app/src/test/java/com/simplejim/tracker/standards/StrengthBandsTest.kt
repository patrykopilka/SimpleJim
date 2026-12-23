package com.simplejim.tracker.standards

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StrengthBandsTest {
    private val thresholds = listOf(10.0, 22.5, 30.0, 45.0, 60.0)

    @Test
    fun boundariesUseTheHighestThresholdReachedWithoutRoundingInput() {
        assertNull(highestBand(comparisonValue("9.99", "lb"), thresholds))
        assertEquals("Beginner", highestBand(comparisonValue("22.4999999999999999", "lb"), thresholds))
        assertEquals("Novice", highestBand(comparisonValue("22,5", "kg"), thresholds))
        assertEquals("Intermediate", highestBand(comparisonValue("30", "reps"), thresholds))
        assertEquals("Advanced", highestBand(comparisonValue("59.9", "sec"), thresholds))
        assertEquals("Elite", highestBand(comparisonValue("60", "lb"), thresholds))
        assertEquals("Elite", highestBand(comparisonValue("120", "lb"), thresholds))
    }

    @Test
    fun invalidInputNeverReceivesABandEvenWhenAThresholdIsZero() {
        val tied = listOf(0.0, 1.0, 1.0, 5.0, 10.0)
        for (bad in listOf("", "  ", "0", "-1", "NaN", "Infinity", "1e2", "1:30", "3.1.4", "5 lb")) {
            assertNull(comparisonValue(bad, "lb"))
        }
        assertNull(comparisonValue("1".repeat(100_000), "kg"))
        assertNull(comparisonValue("2.5", "reps"))
        assertNull(comparisonValue("1", "unknown"))
        assertNull(highestBand(null, tied))
        assertNull(highestBand(BigDecimal.ZERO, tied))
        assertNull(highestBand(BigDecimal("-1"), tied))
        assertEquals("Intermediate", highestBand(comparisonValue("1", "reps"), tied))
    }

    @Test
    fun incompleteOrDisorderedTablesNeverAssignABand() {
        val value = BigDecimal("100")
        assertNull(highestBand(value, thresholds.dropLast(1)))
        assertNull(highestBand(value, thresholds.reversed()))
        assertNull(highestBand(value, thresholds.dropLast(1) + Double.NaN))
    }

    @Test
    fun formattingShowsPublishedPrecisionWithoutPaddingOrScientificNotation() {
        assertEquals("25", standardNumber(25.0))
        assertEquals("20.125", standardNumber(20.125))
        assertEquals("0.0001", standardNumber(0.0001))
    }
}
